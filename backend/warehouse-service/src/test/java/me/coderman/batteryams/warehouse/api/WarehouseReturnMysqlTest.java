package me.coderman.batteryams.warehouse.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpServer;
import me.coderman.batteryams.warehouse.messaging.OutboxService;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.server.ResponseStatusException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@EnabledIfEnvironmentVariable(named="AMS_TEST_WAREHOUSE_MYSQL_URL",matches=".+")
class WarehouseReturnMysqlTest {
  static final long T=987655L,W1=987650L,W2=987651L,L1=987660L,L2=987661L;
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  static final ObjectMapper mapper=new ObjectMapper();
  HttpServer server;
  WarehouseController controller;
  OutboxService outbox;
  int responseStatus;
  String assetStatus;
  String assetRentalRef;

  @BeforeAll static void setup() {
    var ds=new DriverManagerDataSource(System.getenv("AMS_TEST_WAREHOUSE_MYSQL_URL"),"root",System.getenv("AMS_TEST_MYSQL_PASSWORD"));
    Flyway.configure().dataSource(ds).load().migrate();
    jdbc=new JdbcTemplate(ds);
    tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  }

  @BeforeEach void seed() throws Exception {
    for(String table:List.of("warehouse_risk_hold","warehouse_asset_gate","warehouse_rental_claim","outbox_event","warehouse_movement_revision","inventory_transaction","inventory_item","inbound_order","warehouse_location","warehouse"))
      jdbc.update("DELETE FROM "+table+" WHERE tenant_id=?",T);
    jdbc.update("INSERT INTO warehouse(id,tenant_id,warehouse_code,name,status) VALUES(?,?,?,'IT old','ACTIVE'),(?,?,?,'IT new','ACTIVE')",W1,T,"IT-W1",W2,T,"IT-W2");
    jdbc.update("INSERT INTO warehouse_location(id,tenant_id,warehouse_id,location_code,name,status) VALUES(?,?,?,'IT','IT','ACTIVE'),(?,?,?,'IT','IT','ACTIVE')",L1,T,W1,L2,T,W2);
    jdbc.update("INSERT INTO inventory_item(tenant_id,battery_id,battery_code,model_code,warehouse_id,location_id,status) VALUES(?,1001,'IT-A','MODEL',?,?,'DISPATCHED'),(?,1002,'IT-B','MODEL',?,?,'DISPATCHED')",T,W1,L1,T,W1,L1);
    responseStatus=200;
    assetStatus="AVAILABLE";
    assetRentalRef=null;
    server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/v1/assets/",exchange->{
      String path=exchange.getRequestURI().getPath();
      long id=Long.parseLong(path.substring(path.lastIndexOf('/')+1));
      int status=responseStatus;
      String body="{\"data\":{\"id\":"+id+",\"tenantId\":"+T+",\"batteryCode\":\""+(id==1001?"IT-A":"IT-B")+"\",\"modelCode\":\"MODEL\",\"status\":\""+assetStatus+"\",\"locationId\":null,\"locationType\":null}}";
      if(assetRentalRef!=null)body=body.replace("\"locationId\":null","\"rentalRef\":\""+assetRentalRef+"\",\"locationId\":null");
      byte[] bytes=body.getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type","application/json");
      exchange.sendResponseHeaders(status,bytes.length);
      try(var stream=exchange.getResponseBody()) { stream.write(bytes); }
    });
    server.start();
    outbox=spy(new OutboxService(jdbc,mapper));
    controller=new WarehouseController(jdbc,outbox);
    ReflectionTestUtils.setField(controller,"assetBaseUrl","http://127.0.0.1:"+server.getAddress().getPort());
  }

  @AfterEach void stopServer() { if(server!=null) server.stop(0); }

  WarehouseController.InboundRequest request(long location,WarehouseController.BatteryLine... lines) {
    return new WarehouseController.InboundRequest(T,W2,location,1L,List.of(lines));
  }

  WarehouseController.BatteryLine line(long id,String code) {
    return new WarehouseController.BatteryLine(id,code,"MODEL");
  }

  Map<String,Object> apply(WarehouseController.InboundRequest r) {
    return tx.execute(status->controller.returnBatteries(r));
  }

  long count(String table) { return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE tenant_id=?",Long.class,T); }
  Map<String,Object> inventory(long id) { return jdbc.queryForMap("SELECT id,status,warehouse_id,location_id FROM inventory_item WHERE tenant_id=? AND battery_id=?",T,id); }
  void assertNoReturn() {
    assertEquals("DISPATCHED",inventory(1001).get("status"));
    assertEquals("DISPATCHED",inventory(1002).get("status"));
    assertEquals(W1,((Number)inventory(1001).get("warehouse_id")).longValue());
    for(String table:List.of("inbound_order","inventory_transaction","outbox_event","warehouse_movement_revision")) assertEquals(0,count(table),table);
  }

  @Test void returnReusesInventoryAndWritesAtomicOutbox() throws Exception {
    Object identity=inventory(1001).get("id");
    var r=request(L2,line(1001,"IT-A"));
    apply(r);
    var row=inventory(1001);
    assertEquals(identity,row.get("id"));
    assertEquals("AVAILABLE",row.get("status"));
    assertEquals(W2,((Number)row.get("warehouse_id")).longValue());
    assertEquals(L2,((Number)row.get("location_id")).longValue());
    assertEquals(2,count("inventory_item"));
    assertEquals(1,count("inbound_order"));
    assertEquals(1,count("inventory_transaction"));
    assertEquals("RETURN",jdbc.queryForObject("SELECT transaction_type FROM inventory_transaction WHERE tenant_id=?",String.class,T));
    assertEquals(1,count("outbox_event"));
    var event=mapper.readTree(jdbc.queryForObject("SELECT payload FROM outbox_event WHERE tenant_id=?",String.class,T));
    assertEquals("warehouse.inbound.completed",event.path("eventType").asText());
    assertEquals("RETURN",event.path("data").path("operation").asText());
    assertEquals(1,event.path("data").path("movementRevisions").path("IT-A").asLong());
    assertEquals(409,assertThrows(ResponseStatusException.class,()->apply(r)).getStatusCode().value());
    assertEquals(1,count("outbox_event"));
  }

  @Test void invalidDestinationIdentityOrBatchRejectsWithoutWrites() {
    assertEquals(400,assertThrows(ResponseStatusException.class,()->apply(request(L1,line(1001,"IT-A")))).getStatusCode().value());
    assertEquals(409,assertThrows(ResponseStatusException.class,()->apply(request(L2,line(1001,"IT-A"),line(1002,"WRONG")))).getStatusCode().value());
    assertEquals(400,assertThrows(ResponseStatusException.class,()->apply(request(L2,line(1001,"IT-A"),line(1001,"IT-A")))).getStatusCode().value());
    assertNoReturn();
  }

  @Test void unavailableOrIneligibleAssetFailsClosed() {
    responseStatus=503;
    assertEquals(503,assertThrows(ResponseStatusException.class,()->apply(request(L2,line(1001,"IT-A")))).getStatusCode().value());
    responseStatus=200;
    assetStatus="FROZEN";
    assertEquals(409,assertThrows(ResponseStatusException.class,()->apply(request(L2,line(1001,"IT-A")))).getStatusCode().value());
    assertNoReturn();
  }

  @Test void lateOutboxFailureRollsBackWholeBatch() {
    doAnswer(inv->{inv.callRealMethod();throw new IllegalStateException("injected after real outbox write");})
      .when(outbox).append(eq(T),anyString(),anyString(),anyString(),anyString(),anyString(),anyMap());
    assertThrows(IllegalStateException.class,()->apply(request(L2,line(1001,"IT-A"),line(1002,"IT-B"))));
    assertNoReturn();
  }

  @Test void rentalClaimBlocksOrdinaryReturnAndRentalReturnReplays() throws Exception {
    var claim=new WarehouseController.RentalClaimRequest(T,"IT-rental",line(1001,"IT-A"));
    tx.executeWithoutResult(s->controller.claimRental(claim));
    tx.executeWithoutResult(s->controller.claimRental(claim));
    assertEquals(1,count("warehouse_rental_claim"));
    assertThrows(ResponseStatusException.class,()->tx.executeWithoutResult(s->controller.claimRental(new WarehouseController.RentalClaimRequest(T,"OTHER",line(1001,"IT-A")))));
    assertEquals(409,assertThrows(ResponseStatusException.class,()->apply(request(L2,line(1001,"IT-A")))).getStatusCode().value());
    assetRentalRef="IT-rental";
    var cmd=new WarehouseController.RentalReturnRequest(T,"IT-rental",W2,L2,1L,line(1001,"IT-A"));
    var first=tx.execute(s->controller.returnRental(cmd));
    var replay=tx.execute(s->controller.returnRental(cmd));
    assertEquals(first,replay);
    assertEquals(1,count("outbox_event"));
    assertEquals("AVAILABLE",inventory(1001).get("status"));
    assertEquals("RETURNED",jdbc.queryForObject("SELECT status FROM warehouse_rental_claim WHERE tenant_id=? AND rental_ref='IT-rental'",String.class,T));
    var event=mapper.readTree(jdbc.queryForObject("SELECT payload FROM outbox_event WHERE tenant_id=?",String.class,T));
    assertEquals("IT-rental",event.path("data").path("rentalRef").asText());
    assertThrows(ResponseStatusException.class,()->tx.executeWithoutResult(s->controller.returnRental(new WarehouseController.RentalReturnRequest(T,"IT-rental",W1,L1,1L,line(1001,"IT-A")))));
  }

  @Test void multipleRiskHoldsBlockReturnAndRentalClaimUntilLastRelease() {
    var risk=new WarehouseRiskController(jdbc);
    var h1=new WarehouseRiskController.Hold(T,101L,1001L,"IT-A");
    var h2=new WarehouseRiskController.Hold(T,102L,1001L,"IT-A");
    tx.executeWithoutResult(s->risk.freeze(h1));
    tx.executeWithoutResult(s->risk.freeze(h1));
    tx.executeWithoutResult(s->risk.freeze(h2));
    assertEquals(2,jdbc.queryForObject("SELECT hold_count FROM warehouse_asset_gate WHERE tenant_id=? AND battery_id=1001",Integer.class,T));
    assertThrows(ResponseStatusException.class,()->apply(request(L2,line(1001,"IT-A"))));
    assertThrows(ResponseStatusException.class,()->tx.executeWithoutResult(s->controller.claimRental(new WarehouseController.RentalClaimRequest(T,"blocked",line(1001,"IT-A")))));
    tx.executeWithoutResult(s->risk.release(h1));
    tx.executeWithoutResult(s->risk.release(h1));
    assertThrows(ResponseStatusException.class,()->apply(request(L2,line(1001,"IT-A"))));
    assertNoReturn();
    tx.executeWithoutResult(s->risk.release(h2));
    tx.executeWithoutResult(s->risk.freeze(h1));
    apply(request(L2,line(1001,"IT-A")));
    assertEquals("AVAILABLE",inventory(1001).get("status"));
    assertEquals(0,jdbc.queryForObject("SELECT hold_count FROM warehouse_asset_gate WHERE tenant_id=? AND battery_id=1001",Integer.class,T));
    assertEquals(1,count("outbox_event"));
  }

  @Test void concurrentFirstInboundWaitsForRiskGateAndRollsBack() throws Exception {
    var risk=new WarehouseRiskController(jdbc);
    var h=new WarehouseRiskController.Hold(T,103L,1003L,"IT-C");
    var inbound=request(L2,line(1003,"IT-C"));
    var locked=new java.util.concurrent.CountDownLatch(1);
    var finish=new java.util.concurrent.CountDownLatch(1);
    var entered=new java.util.concurrent.CountDownLatch(1);
    try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
      var hold=pool.submit(()->tx.executeWithoutResult(s->{
        risk.freeze(h);locked.countDown();
        try{if(!finish.await(10,java.util.concurrent.TimeUnit.SECONDS))throw new IllegalStateException("Test gate timeout");}
        catch(InterruptedException e){Thread.currentThread().interrupt();throw new IllegalStateException(e);}
      }));
      assertTrue(locked.await(10,java.util.concurrent.TimeUnit.SECONDS));
      var move=pool.submit(()->{
        entered.countDown();
        return assertThrows(ResponseStatusException.class,()->tx.execute(s->controller.inbound(inbound))).getStatusCode().value();
      });
      try{
        assertTrue(entered.await(10,java.util.concurrent.TimeUnit.SECONDS));
        assertThrows(java.util.concurrent.TimeoutException.class,()->move.get(200,java.util.concurrent.TimeUnit.MILLISECONDS));
      }finally{finish.countDown();}
      hold.get(10,java.util.concurrent.TimeUnit.SECONDS);
      assertEquals(409,move.get(10,java.util.concurrent.TimeUnit.SECONDS));
    }
    assertEquals(0,count("inbound_order"));
    assertEquals(0,count("outbox_event"));
    assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM inventory_item WHERE tenant_id=? AND battery_id=1003",Long.class,T));
    tx.executeWithoutResult(s->risk.release(h));
    tx.execute(s->controller.inbound(inbound));
    assertEquals("AVAILABLE",inventory(1003).get("status"));
    assertEquals(1,count("outbox_event"));
  }
}
