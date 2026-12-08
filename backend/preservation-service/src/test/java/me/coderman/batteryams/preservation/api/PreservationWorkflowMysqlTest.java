package me.coderman.batteryams.preservation.api;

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
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="AMS_TEST_PRESERVATION_MYSQL_URL",matches=".+")
class PreservationWorkflowMysqlTest {
  static final long T=987657L;
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  HttpServer server;
  PreservationWorkflow workflow;
  AtomicBoolean freezeFailure,releaseFailure;
  AtomicInteger warehouseFreeze,assetFreeze,warehouseRelease,assetRelease;
  @BeforeAll static void db(){
    var ds=new DriverManagerDataSource(System.getenv("AMS_TEST_PRESERVATION_MYSQL_URL"),"root",System.getenv("AMS_TEST_MYSQL_PASSWORD"));
    Flyway.configure().dataSource(ds).load().migrate();
    jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  }
  @BeforeEach void setup() throws Exception {
    jdbc.update("DELETE FROM asset_freeze_record WHERE tenant_id=?",T);
    jdbc.update("DELETE FROM risk_event WHERE tenant_id=?",T);
    freezeFailure=new AtomicBoolean();releaseFailure=new AtomicBoolean();
    warehouseFreeze=new AtomicInteger();assetFreeze=new AtomicInteger();warehouseRelease=new AtomicInteger();assetRelease=new AtomicInteger();
    server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",exchange->{
      String path=exchange.getRequestURI().getPath();int code=200;
      String data="{\"holdStatus\":\"ACTIVE\"}";
      if(path.equals("/api/v1/assets/1001")||path.equals("/api/v1/assets/by-code"))data="{\"id\":1001,\"tenantId\":"+T+",\"batteryCode\":\"IT-A\",\"status\":\"AVAILABLE\"}";
      else if(path.equals("/api/v1/warehouses/risk-holds"))warehouseFreeze.incrementAndGet();
      else if(path.equals("/api/v1/assets/1001/risk-holds")){assetFreeze.incrementAndGet();if(freezeFailure.get())code=503;}
      else if(path.equals("/api/v1/assets/1001/risk-holds/release")){assetRelease.incrementAndGet();data="{\"holdStatus\":\"RELEASED\"}";}
      else if(path.equals("/api/v1/warehouses/risk-holds/release")){warehouseRelease.incrementAndGet();data="{\"holdStatus\":\"RELEASED\"}";if(releaseFailure.get())code=503;}
      else code=404;
      byte[] bytes=("{\"data\":"+data+"}").getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type","application/json");
      exchange.sendResponseHeaders(code,bytes.length);
      try(var stream=exchange.getResponseBody()){stream.write(bytes);}
    });
    server.start();String url="http://127.0.0.1:"+server.getAddress().getPort();
    workflow=new PreservationWorkflow(jdbc,tx,url,url);
  }
  @AfterEach void stop(){if(server!=null)server.stop(0);}
  long risk(String no,Long battery,String code){
    jdbc.update("INSERT INTO risk_event(tenant_id,risk_no,battery_id,battery_code,risk_type,severity,source,description,reported_by) VALUES(?,?,?,?,'TEST','HIGH','MANUAL','test',1)",T,no,battery,code);
    return jdbc.queryForObject("SELECT id FROM risk_event WHERE tenant_id=? AND risk_no=?",Long.class,T,no);
  }
  PreservationController.FreezeRequest freeze(){return new PreservationController.FreezeRequest(T,"test reason",1L);}
  PreservationController.ResolveRequest resolve(){return new PreservationController.ResolveRequest(T,1L);}
  String status(long id){return (String)workflow.detail(T,id).get("status");}
  String record(long id){return jdbc.queryForObject("SELECT status FROM asset_freeze_record WHERE tenant_id=? AND risk_event_id=?",String.class,T,id);}
  @Test void freezeAndResolveAreIdempotent(){
    long id=risk("IT-1",1001L,null);
    assertEquals("FROZEN",workflow.freeze(id,freeze()).get("status"));
    assertEquals("ACTIVE",record(id));
    assertEquals("IT-A",workflow.detail(T,id).get("batteryCode"));
    workflow.freeze(id,freeze());
    assertEquals(1,warehouseFreeze.get());assertEquals(1,assetFreeze.get());
    assertThrows(ResponseStatusException.class,()->workflow.freeze(id,new PreservationController.FreezeRequest(T,"different",1L)));
    assertEquals("RESOLVED",workflow.resolve(id,resolve()).get("status"));
    workflow.resolve(id,resolve());workflow.freeze(id,freeze());
    assertEquals("RELEASED",record(id));
    assertEquals(1,warehouseRelease.get());assertEquals(1,assetRelease.get());
    assertEquals("RESOLVED",status(id));
  }
  @Test void partialFailuresPersistAndResumeWithoutFalseCompletion(){
    long id=risk("IT-2",1001L,"IT-A");freezeFailure.set(true);
    assertEquals("FREEZING",workflow.freeze(id,freeze()).get("status"));
    assertEquals("PENDING",record(id));assertNotNull(workflow.detail(T,id).get("lastError"));
    assertThrows(ResponseStatusException.class,()->workflow.resolve(id,resolve()));
    freezeFailure.set(false);workflow.resumePending();
    assertEquals("FROZEN",status(id));assertEquals("ACTIVE",record(id));
    releaseFailure.set(true);
    assertEquals("RESOLVING",workflow.resolve(id,resolve()).get("status"));
    assertEquals("RELEASING",record(id));assertNotNull(workflow.detail(T,id).get("lastError"));
    releaseFailure.set(false);workflow.resumePending();
    assertEquals("RESOLVED",status(id));assertEquals("RELEASED",record(id));
    assertNull(workflow.detail(T,id).get("lastError"));
    assertEquals(2,warehouseFreeze.get());assertEquals(2,assetRelease.get());
  }
  @Test void invalidIdentityAndOpenResolutionHaveNoRemoteEffects(){
    long id=risk("IT-3",1001L,"WRONG");
    assertThrows(ResponseStatusException.class,()->workflow.freeze(id,freeze()));
    assertEquals("OPEN",status(id));assertEquals(0,warehouseFreeze.get());
    assertThrows(ResponseStatusException.class,()->workflow.detail(T+1,id));
    long unlinked=risk("IT-4",null,null);
    assertThrows(ResponseStatusException.class,()->workflow.freeze(unlinked,freeze()));
    assertEquals("RESOLVED",workflow.resolve(unlinked,resolve()).get("status"));
    assertEquals(0,assetRelease.get());assertEquals(0,warehouseRelease.get());
  }

  @Test void telemetryRiskIsIdempotentAndCriticalFreezeIsConfirmed(){
    var link=new TelemetryRiskController(jdbc,workflow,"http://127.0.0.1:"+server.getAddress().getPort());
    var high=new TelemetryRiskController.Link(T,"AL-H","IT-A","LOW_SOH","HIGH","high");
    var first=link.link(high);
    assertEquals(first,link.link(high));
    assertEquals(0,assetFreeze.get());
    assertThrows(ResponseStatusException.class,()->link.link(new TelemetryRiskController.Link(T,"AL-H","IT-A","LOW_SOH","CRITICAL","high")));
    var critical=new TelemetryRiskController.Link(T,"AL-C","IT-A","HIGH_TEMPERATURE","CRITICAL","critical");
    freezeFailure.set(true);
    var pending=(java.util.Map<?,?>)link.link(critical).get("data");
    assertEquals("FREEZING",pending.get("riskStatus"));
    freezeFailure.set(false);
    var confirmed=(java.util.Map<?,?>)link.link(critical).get("data");
    assertEquals(pending.get("riskId"),confirmed.get("riskId"));
    assertEquals("FROZEN",confirmed.get("riskStatus"));
    assertEquals(confirmed,link.link(critical).get("data"));
    assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM risk_event WHERE tenant_id=?",Long.class,T));
    assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM asset_freeze_record WHERE tenant_id=?",Long.class,T));
    workflow.resolve(((Number)confirmed.get("riskId")).longValue(),resolve());
    assertEquals("RESOLVED",((java.util.Map<?,?>)link.link(critical).get("data")).get("riskStatus"));
    assertThrows(ResponseStatusException.class,()->link.link(new TelemetryRiskController.Link(T,"AL-M","UNKNOWN","LOW_SOH","HIGH","missing")));
    assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM risk_event WHERE tenant_id=?",Long.class,T));
  }

  @Test void workOrderHoldCannotBeResolvedThroughPublicRiskEndpoint(){
    var owned=new WorkOrderRiskController(jdbc,workflow);
    var start=new WorkOrderRiskController.Command(T,"WO-IT",1001L,"IT-A",1L);
    var held=(java.util.Map<?,?>)owned.hold(start).get("data");
    assertEquals("FROZEN",held.get("riskStatus"));
    assertEquals(held,owned.hold(start).get("data"));
    long risk=((Number)held.get("riskId")).longValue();
    var publicApi=new PreservationController(jdbc,workflow);
    assertThrows(ResponseStatusException.class,()->publicApi.resolve(risk,resolve()));
    assertThrows(ResponseStatusException.class,()->publicApi.freeze(risk,freeze()));
    assertThrows(ResponseStatusException.class,()->owned.release(new WorkOrderRiskController.Command(T,"WO-IT",1002L,"IT-B",2L)));
    var release=new WorkOrderRiskController.Command(T,"WO-IT",1001L,"IT-A",2L);
    releaseFailure.set(true);
    assertEquals("RESOLVING",((java.util.Map<?,?>)owned.release(release).get("data")).get("riskStatus"));
    releaseFailure.set(false);
    var done=(java.util.Map<?,?>)owned.release(release).get("data");
    assertEquals("RESOLVED",done.get("riskStatus"));
    assertEquals(done,owned.release(release).get("data"));
    assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM risk_event WHERE tenant_id=? AND source_ref='WO:WO-IT'",Long.class,T));
    assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM asset_freeze_record WHERE tenant_id=? AND risk_event_id=?",Long.class,T,risk));
  }
}
