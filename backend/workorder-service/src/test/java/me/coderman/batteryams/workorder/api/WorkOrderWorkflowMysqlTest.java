package me.coderman.batteryams.workorder.api;

import com.sun.net.httpserver.HttpServer;
import me.coderman.batteryams.workorder.mapper.WorkOrderQueryMapper;
import me.coderman.batteryams.workorder.service.WorkOrderQueryService;
import org.mybatis.spring.SqlSessionFactoryBean;
import org.mybatis.spring.SqlSessionTemplate;
import org.springframework.core.io.ClassPathResource;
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
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="AMS_TEST_WORKORDER_MYSQL_URL",matches=".+")
class WorkOrderWorkflowMysqlTest {
  static final long T=987659L;
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  static WorkOrderQueryService queryService;
  HttpServer server;
  WorkOrderWorkflow flow;
  WorkOrderController api;
  AtomicBoolean startFailure,releaseFailure;
  AtomicInteger holds,releases;
  @BeforeAll static void db() throws Exception {
    var ds=new DriverManagerDataSource(System.getenv("AMS_TEST_WORKORDER_MYSQL_URL"),"root",System.getenv("AMS_TEST_MYSQL_PASSWORD"));
    Flyway.configure().dataSource(ds).load().migrate();
    jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    var factory = new SqlSessionFactoryBean();
    factory.setDataSource(ds);
    factory.setMapperLocations(new ClassPathResource("mapper/WorkOrderQueryMapper.xml"));
    var session = new SqlSessionTemplate(Objects.requireNonNull(factory.getObject()));
    queryService = new WorkOrderQueryService(session.getMapper(WorkOrderQueryMapper.class));
  }
  @BeforeEach void setup() throws Exception{
    for(String table:List.of("work_order_result","work_order_log","work_order"))jdbc.update("DELETE FROM "+table+" WHERE tenant_id=?",T);
    startFailure=new AtomicBoolean();releaseFailure=new AtomicBoolean();holds=new AtomicInteger();releases=new AtomicInteger();
    server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/",exchange->{
      String path=exchange.getRequestURI().getPath();int status=200;String data="{}";
      if(path.equals("/api/v1/assets/1001"))data="{\"id\":1001,\"tenantId\":"+T+",\"batteryCode\":\"IT-A\"}";
      else if(path.equals("/api/v1/risk-events/50"))data="{\"riskEventId\":50,\"batteryId\":1001,\"batteryCode\":\"IT-A\"}";
      else if(path.equals("/api/v1/risk-events/51"))data="{\"riskEventId\":51,\"batteryId\":1002,\"batteryCode\":\"IT-B\"}";
      else if(path.equals("/api/v1/risk-events/workorder-hold")){
        holds.incrementAndGet();if(startFailure.get())status=503;
        data="{\"riskId\":500,\"riskStatus\":\"FROZEN\"}";
      }else if(path.equals("/api/v1/risk-events/workorder-hold/release")){
        releases.incrementAndGet();if(releaseFailure.get())status=503;
        data="{\"riskId\":500,\"riskStatus\":\"RESOLVED\"}";
      }else status=404;
      byte[] bytes=("{\"data\":"+data+"}").getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(status,bytes.length);
      try(var stream=exchange.getResponseBody()){stream.write(bytes);}
    });
    server.start();String url="http://127.0.0.1:"+server.getAddress().getPort();
    flow=new WorkOrderWorkflow(jdbc,tx,url,url);api=new WorkOrderController(jdbc,flow,queryService);
  }
  @AfterEach void stop(){if(server!=null)server.stop(0);}
  WorkOrderController.CreateRequest create(String type,String key,String code,Long risk){return new WorkOrderController.CreateRequest(T,type,1001L,code,"Title","Description","NORMAL",1L,null,key,risk);}
  long id(Map<String,Object> row){return ((Number)row.get("id")).longValue();}
  String status(long id){return (String)flow.detail(T,id).get("status");}
  long count(String table){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE tenant_id=?",Long.class,T);}
  Map<String,Object> go(long id,String to,long actor,Long result){return flow.transition(id,new WorkOrderController.TransitionRequest(T,to,actor,"review or action",result));}
  long assigned(String type,String key){
    long id=id(flow.create(create(type,key,"IT-A",50L)));
    flow.assign(id,new WorkOrderController.AssignRequest(T,2L,1L,"assign"));
    go(id,"ACCEPTED",2,null);return id;
  }
  WorkOrderController.ResultRequest result(String key,String result){return new WorkOrderController.ResultRequest(T,key,result,"findings","work done",2L);}
  long submit(long id,WorkOrderController.ResultRequest result){return ((Number)flow.submit(id,result).get("resultId")).longValue();}
  @Test void listUsesRealMapperAndTenantFilter(){
    long id = id(flow.create(create("REPAIR","LIST","IT-A",50L)));
    var page = api.list(T,null,"REPAIR",1,1);
    assertEquals(1L,page.total());
    assertEquals(1,page.data().size());
    assertEquals(id,page.data().get(0).id());
    assertTrue(api.list(T,null,"REPAIR",2,1).data().isEmpty());
    assertTrue(api.list(T+1,null,"REPAIR",1,1).data().isEmpty());
  }
  @Test void createValidatesAssetRiskAndReplay(){
    var req=create("REPAIR","REQ","IT-A",50L);
    long id=id(flow.create(req));assertEquals(id,id(flow.create(req)));
    assertEquals(1,count("work_order"));assertEquals(1,count("work_order_log"));
    assertThrows(ResponseStatusException.class,()->flow.create(create("REPAIR","REQ","IT-A",null)));
    assertThrows(ResponseStatusException.class,()->flow.create(create("INSPECTION","WRONG","IT-B",50L)));
    assertThrows(ResponseStatusException.class,()->flow.create(create("MAINTENANCE","RISK","IT-A",51L)));
    assertThrows(ResponseStatusException.class,()->flow.create(create("MAINTENANCE",null,"IT-A",null)));
    assertThrows(ResponseStatusException.class,()->flow.detail(T+1,id));
    assertEquals(1,count("work_order"));
  }
  @Test void structuredResultsReworkAndIndependentReview(){
    long id=assigned("INSPECTION","I");
    assertThrows(ResponseStatusException.class,()->go(id,"IN_PROGRESS",3,null));
    assertEquals("IN_PROGRESS",go(id,"IN_PROGRESS",2,null).get("status"));
    assertEquals("IN_PROGRESS",go(id,"IN_PROGRESS",2,null).get("status"));assertEquals(1,holds.get());
    assertThrows(ResponseStatusException.class,()->go(id,"CANCELLED",2,null));
    assertThrows(ResponseStatusException.class,()->go(id,"WAITING_REVIEW",2,null));
    long failed=submit(id,result("R1","FAIL"));assertEquals(failed,submit(id,result("R1","FAIL")));
    assertThrows(ResponseStatusException.class,()->submit(id,result("R1","PASS")));
    assertThrows(ResponseStatusException.class,()->go(id,"COMPLETED",3,failed));
    assertThrows(ResponseStatusException.class,()->go(id,"IN_PROGRESS",2,failed));
    assertEquals("IN_PROGRESS",go(id,"IN_PROGRESS",3,failed).get("status"));
    long pass=submit(id,result("R2","PASS"));
    assertThrows(ResponseStatusException.class,()->go(id,"COMPLETED",2,pass));
    assertThrows(ResponseStatusException.class,()->go(id,"COMPLETED",3,failed));
    assertEquals("COMPLETED",go(id,"COMPLETED",3,pass).get("status"));
    assertEquals("COMPLETED",go(id,"COMPLETED",3,pass).get("status"));
    assertEquals(1,releases.get());assertEquals(2,count("work_order_result"));
    var rows=jdbc.queryForList("SELECT review_status FROM work_order_result WHERE tenant_id=? ORDER BY id",T);
    assertEquals("REJECTED",rows.get(0).get("review_status"));assertEquals("APPROVED",rows.get(1).get("review_status"));
    assertEquals(2,((List<?>)api.detail(id,T).get("results")).size());
  }
  @Test void pendingStartAndCompletionRecoverWithoutFalseSuccess(){
    long id=assigned("REPAIR","R");startFailure.set(true);
    assertEquals("STARTING",go(id,"IN_PROGRESS",2,null).get("status"));assertNotNull(flow.detail(T,id).get("lastError"));
    assertThrows(ResponseStatusException.class,()->submit(id,result("EARLY","PASS")));
    startFailure.set(false);flow.resumePending();assertEquals("IN_PROGRESS",status(id));
    long result=submit(id,result("PASS","PASS"));releaseFailure.set(true);
    assertEquals("COMPLETING",go(id,"COMPLETED",3,result).get("status"));assertNotNull(flow.detail(T,id).get("lastError"));
    releaseFailure.set(false);flow.resumePending();assertEquals("COMPLETED",status(id));
    assertNull(flow.detail(T,id).get("lastError"));assertEquals(500L,flow.detail(T,id).get("holdRiskId"));
    assertEquals(2,holds.get());assertEquals(2,releases.get());
  }
  @Test void cancellationBeforeStartAndGenericExceptionRemainSupported(){
    long id=assigned("MAINTENANCE","M");assertEquals("CANCELLED",go(id,"CANCELLED",1,null).get("status"));
    assertThrows(ResponseStatusException.class,()->go(id,"IN_PROGRESS",2,null));assertEquals(0,holds.get());
    var generic=new WorkOrderController.CreateRequest(T,"EXCEPTION",null,null,"generic",null,"LOW",1L,null,null,null);
    long ex=id(flow.create(generic));flow.assign(ex,new WorkOrderController.AssignRequest(T,2L,1L,null));
    go(ex,"ACCEPTED",2,null);go(ex,"IN_PROGRESS",2,null);go(ex,"WAITING_REVIEW",2,null);go(ex,"COMPLETED",2,null);
    assertEquals("COMPLETED",status(ex));assertEquals(0,holds.get());assertEquals(0,releases.get());
  }
  @Test void concurrentIdenticalCreateHasOneOrderAndLog() throws Exception{
    var request=create("MAINTENANCE","SAME","IT-A",null);
    try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
      var a=pool.submit(()->id(flow.create(request)));var b=pool.submit(()->id(flow.create(request)));
      assertEquals(a.get(15,java.util.concurrent.TimeUnit.SECONDS),b.get(15,java.util.concurrent.TimeUnit.SECONDS));
    }
    assertEquals(1,count("work_order"));assertEquals(1,count("work_order_log"));
  }
}
