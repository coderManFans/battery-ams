package me.coderman.batteryams.rental.api;
import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.time.LocalDate;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="AMS_TEST_RENTAL_MYSQL_URL",matches=".+")
class RentalWorkflowMysqlTest {
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  static final long T=987656L;
  HttpServer server;
  RentalWorkflow workflow;
  AtomicBoolean activateFailure,projectionReady;
  @BeforeAll static void db(){
    var ds=new DriverManagerDataSource(System.getenv("AMS_TEST_RENTAL_MYSQL_URL"),"root",System.getenv("AMS_TEST_MYSQL_PASSWORD"));
    Flyway.configure().dataSource(ds).load().migrate();
    jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  }
  @BeforeEach void setup() throws Exception {
    jdbc.update("DELETE FROM rental_renewal WHERE tenant_id=?",T);
    jdbc.update("DELETE FROM rental_order WHERE tenant_id=?",T);
    activateFailure=new AtomicBoolean();projectionReady=new AtomicBoolean();
    server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",exchange->{
      String path=exchange.getRequestURI().getPath();int code=200;String data="{}";
      if(path.endsWith("/rental-eligibility"))data="{\"batteryCode\":\"IT-A\",\"modelCode\":\"MODEL\",\"status\":\"DISPATCHED\",\"rentalRef\":null}";
      else if(path.endsWith("/rental-destination"))data="{\"eligible\":true}";
      else if(path.endsWith("/rental-activate")){if(activateFailure.get())code=503;data="{\"applied\":true}";}
      else if(path.endsWith("/rental-release"))data="{\"applied\":true}";
      else if(path.endsWith("/rental-return-receipt"))data="{\"returned\":"+projectionReady.get()+"}";
      else if(path.endsWith("/rental-claims"))data="{\"claimed\":true}";
      else if(path.endsWith("/rental-returns"))data="{\"orderNo\":\"RT-TEST\",\"status\":\"COMPLETED\"}";
      else if(path.startsWith("/api/v1/assets/"))data="{\"batteryCode\":\"IT-A\",\"modelCode\":\"MODEL\",\"status\":\"AVAILABLE\",\"locationId\":null,\"locationType\":null,\"rentalRef\":null}";
      else code=404;
      byte[] bytes=("{\"data\":"+data+"}").getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type","application/json");
      exchange.sendResponseHeaders(code,bytes.length);
      try(var stream=exchange.getResponseBody()){stream.write(bytes);}
    });
    server.start();String url="http://127.0.0.1:"+server.getAddress().getPort();
    workflow=new RentalWorkflow(jdbc,tx,url,url);
  }
  @AfterEach void stop(){if(server!=null)server.stop(0);}
  RentalController.Create create(String key,long battery,int days){return new RentalController.Create(T,key,battery,1L,days,1L);}
  String ref(Map<String,Object> row){return (String)row.get("rentalRef");}
  @Test void createIsIdempotentAndExclusive(){
    var row=workflow.create(create("create",1001,30));
    assertEquals("ACTIVE",row.get("status"));
    assertEquals(ref(row),ref(workflow.create(create("create",1001,30))));
    assertThrows(ResponseStatusException.class,()->workflow.create(create("create",1001,31)));
    assertThrows(ResponseStatusException.class,()->workflow.create(create("other",1001,30)));
    assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM rental_order WHERE tenant_id=?",Long.class,T));
    assertThrows(ResponseStatusException.class,()->workflow.detail(T+1,ref(row)));
  }
  @Test void activationFailurePersistsAndRetryResumes(){
    activateFailure.set(true);
    var row=workflow.create(create("activate",1001,30));
    assertEquals("ACTIVATING",row.get("status"));
    assertNotNull(row.get("lastError"));
    activateFailure.set(false);
    workflow.resumePending();
    assertEquals("ACTIVE",workflow.detail(T,ref(row)).get("status"));
  }
  @Test void renewalExtendsExactlyOnce(){
    var row=workflow.create(create("renew",1001,30));String ref=ref(row);
    LocalDate old=LocalDate.parse(row.get("endDate").toString());
    var cmd=new RentalController.Renew(T,"extend",7,1L);
    var renewed=workflow.renew(ref,cmd);
    assertEquals(old.plusDays(7).toString(),renewed.get("endDate").toString());
    assertEquals(renewed.get("endDate"),workflow.renew(ref,cmd).get("endDate"));
    assertThrows(ResponseStatusException.class,()->workflow.renew(ref,new RentalController.Renew(T,"extend",8,1L)));
    assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM rental_renewal WHERE tenant_id=?",Long.class,T));
  }
  @Test void terminationWaitsForProjectionAndReleasesUniqueSlot(){
    String ref=ref(workflow.create(create("terminate",1001,30)));
    var cmd=new RentalController.Terminate(T,"end",10L,20L,1L);
    var pending=workflow.terminate(ref,cmd);
    assertEquals("RETURNING",pending.get("status"));
    assertThrows(ResponseStatusException.class,()->workflow.renew(ref,new RentalController.Renew(T,"late",2,1L)));
    assertThrows(ResponseStatusException.class,()->workflow.terminate(ref,new RentalController.Terminate(T,"end",10L,21L,1L)));
    assertThrows(ResponseStatusException.class,()->workflow.create(create("other",1001,30)));
    projectionReady.set(true);
    assertEquals("TERMINATED",workflow.advance(T,ref).get("status"));
    assertEquals("RT-TEST",workflow.terminate(ref,cmd).get("returnOrderNo"));
    assertEquals("ACTIVE",workflow.create(create("other",1001,30)).get("status"));
    assertEquals(2,((java.util.List<?>)workflow.list(T,1,20).get("data")).size());
  }

  @Test void billingSnapshotTracksRenewalAndConfirmedTermination(){
    String ref=ref(workflow.create(create("bill",1001,30)));
    var initial=workflow.billingSnapshot(T,ref);
    assertEquals(1L,((Number)initial.get("revision")).longValue());
    assertEquals(30,((Number)initial.get("initialDays")).intValue());
    assertNull(initial.get("terminatedDate"));
    workflow.renew(ref,new RentalController.Renew(T,"renew-bill",7,1L));
    var renewed=workflow.billingSnapshot(T,ref);
    assertEquals(2L,((Number)renewed.get("revision")).longValue());
    assertEquals(1,((java.util.List<?>)renewed.get("renewals")).size());
    workflow.terminate(ref,new RentalController.Terminate(T,"end-bill",10L,20L,1L));
    assertNull(workflow.billingSnapshot(T,ref).get("terminatedDate"));
    projectionReady.set(true);workflow.advance(T,ref);
    var closed=workflow.billingSnapshot(T,ref);
    assertEquals(4L,((Number)closed.get("revision")).longValue());
    assertEquals(LocalDate.now(java.time.ZoneOffset.UTC).toString(),closed.get("terminatedDate").toString());
    assertTrue(workflow.billingScan(0,200).stream().anyMatch(x->ref.equals(x.get("rentalRef"))));
    assertThrows(ResponseStatusException.class,()->workflow.billingSnapshot(T+1,ref));
  }
  @Test void lateRenewalRejectedButReplayOfOriginalRenewalAllowed(){
    String ref=ref(workflow.create(create("late",1001,1)));
    var renew=new RentalController.Renew(T,"first",1,1L);
    workflow.renew(ref,renew);
    jdbc.update("UPDATE rental_order SET end_date=UTC_DATE()-INTERVAL 1 DAY WHERE tenant_id=? AND rental_ref=?",T,ref);
    assertThrows(ResponseStatusException.class,()->workflow.renew(ref,new RentalController.Renew(T,"too-late",1,1L)));
    workflow.renew(ref,renew);
    assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM rental_renewal WHERE tenant_id=? AND rental_ref=?",Long.class,T,ref));
  }
}
