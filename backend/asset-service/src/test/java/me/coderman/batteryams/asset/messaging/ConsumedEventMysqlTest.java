package me.coderman.batteryams.asset.messaging;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.flywaydb.core.Flyway;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="AMS_TEST_MYSQL_URL",matches=".+")
class ConsumedEventMysqlTest {
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  static ConsumedEventService service;
  static final ObjectMapper mapper=new ObjectMapper();

  @BeforeAll static void setup() {
    var ds=new DriverManagerDataSource(System.getenv("AMS_TEST_MYSQL_URL"),"root",System.getenv("AMS_TEST_MYSQL_PASSWORD"));
    Flyway.configure().dataSource(ds).load().migrate();
    jdbc=new JdbcTemplate(ds);
    tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
    service=new ConsumedEventService(jdbc);
  }

  @BeforeEach void seed() {
    jdbc.update("DELETE FROM asset_risk_hold WHERE tenant_id=987654");
    jdbc.update("DELETE FROM asset_rental_receipt WHERE tenant_id=987654");
    jdbc.update("DELETE FROM battery_status_history WHERE battery_id IN (SELECT id FROM battery_asset WHERE tenant_id=987654)");
    jdbc.update("DELETE FROM consumed_event WHERE tenant_id=987654");
    jdbc.update("DELETE FROM battery_asset WHERE tenant_id=987654");
    jdbc.update("DELETE FROM battery_model WHERE tenant_id=987654");
    jdbc.update("INSERT INTO battery_model(tenant_id,model_code,model_name,manufacturer,chemistry,nominal_voltage,nominal_capacity_ah,rated_energy_wh,cycle_life,enabled) VALUES(987654,\'MODEL\',\'Integration model\',\'Test\',\'LFP\',48,52,2496,1800,1)");
    jdbc.update("INSERT INTO battery_asset(tenant_id,battery_code,serial_no,model_code,owner_org_id,lifecycle_status,health_status,current_location_type,current_location_id,version) VALUES(987654,'IT-A','IT-A','MODEL',1,'AVAILABLE','NORMAL','WAREHOUSE',12,0)");
  }

  void consume(String id,String codes,String revisions) throws Exception {
    var event=mapper.readTree("""
      {"eventId":"%s","tenantId":987654,"eventType":"warehouse.outbound.completed","aggregateType":"OUTBOUND_ORDER","aggregateId":"IT-OUT","data":{"warehouseId":12,"batteryCodes":%s,"movementRevisions":%s}}
      """.formatted(id,codes,revisions));
    tx.executeWithoutResult(status->service.record(event,event.toString()));
  }

  long revision() {
    return jdbc.queryForObject("SELECT warehouse_movement_revision FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class);
  }

  @Test void duplicateDeliveryCommitsOnlyOnce() throws Exception {
    consume("IT-dup","[\"IT-A\"]","{\"IT-A\":1}");
    consume("IT-dup","[\"IT-A\"]","{\"IT-A\":1}");
    assertEquals(1,revision());
    assertEquals(1L,jdbc.queryForObject("SELECT version FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class));
    assertNull(jdbc.queryForObject("SELECT current_location_id FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class));
    assertEquals("AVAILABLE",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",String.class));
  }

  @Test void batchFailureRollsBackInboxAndEarlierMutation() {
    assertThrows(IllegalStateException.class,()->consume("IT-rollback","[\"IT-A\",\"IT-MISSING\"]","{\"IT-A\":1,\"IT-MISSING\":1}"));
    assertEquals(0,revision());
    assertEquals(12L,jdbc.queryForObject("SELECT current_location_id FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class));
    assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM consumed_event WHERE event_id='IT-rollback'",Long.class));
  }

  @Test void concurrentDuplicateCommitsOnlyOnce() throws Exception {
    try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)) {
      var first=pool.submit(()->{consume("IT-concurrent","[\"IT-A\"]","{\"IT-A\":1}");return null;});
      var second=pool.submit(()->{consume("IT-concurrent","[\"IT-A\"]","{\"IT-A\":1}");return null;});
      first.get(30,java.util.concurrent.TimeUnit.SECONDS);
      second.get(30,java.util.concurrent.TimeUnit.SECONDS);
    }
    assertEquals(1,revision());
    assertEquals(1L,jdbc.queryForObject("SELECT COUNT(*) FROM consumed_event WHERE event_id='IT-concurrent'",Long.class));
  }

  void returnEvent(String id,long revision,boolean versioned) throws Exception {
    var event=mapper.readTree("""
      {"eventId":"%s","tenantId":987654,"eventType":"warehouse.inbound.completed","aggregateType":"INBOUND_ORDER","aggregateId":"IT-RETURN","data":{"warehouseId":13,"batteryCodes":["IT-A"],"operation":"RETURN"%s}}
      """.formatted(id,versioned?",\"movementRevisions\":{\"IT-A\":"+revision+"}":""));
    tx.executeWithoutResult(status->service.record(event,event.toString()));
  }

  @Test void returnEventRestoresLocationAndRetainsLifecycle() throws Exception {
    consume("IT-dispatch","[\"IT-A\"]","{\"IT-A\":1}");
    returnEvent("IT-return",2,true);
    returnEvent("IT-return",2,true);
    assertEquals(2,revision());
    assertEquals(13L,jdbc.queryForObject("SELECT current_location_id FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class));
    assertEquals("WAREHOUSE",jdbc.queryForObject("SELECT current_location_type FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",String.class));
    assertEquals("AVAILABLE",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",String.class));
  }

  @Test void returnEventRejectsAssignedOrIneligibleAsset() throws Exception {
    assertThrows(IllegalStateException.class,()->returnEvent("IT-assigned",1,true));
    assertEquals(0,revision());
    consume("IT-dispatch","[\"IT-A\"]","{\"IT-A\":1}");
    jdbc.update("UPDATE battery_asset SET lifecycle_status='FROZEN' WHERE tenant_id=987654 AND battery_code='IT-A'");
    assertThrows(IllegalStateException.class,()->returnEvent("IT-frozen",2,true));
    assertEquals(1,revision());
    assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM consumed_event WHERE event_id IN ('IT-assigned','IT-frozen')",Long.class));
  }

  @Test void unversionedReturnIsRejectedAndInboxRolledBack() throws Exception {
    consume("IT-dispatch","[\"IT-A\"]","{\"IT-A\":1}");
    assertThrows(IllegalArgumentException.class,()->returnEvent("IT-unversioned",2,false));
    assertEquals(1,revision());
    assertEquals(0L,jdbc.queryForObject("SELECT COUNT(*) FROM consumed_event WHERE event_id='IT-unversioned'",Long.class));
  }

  @Test void rentalOwnershipAndReturnReceiptAreAtomicAndReplaySafe() throws Exception {
    consume("IT-rental-dispatch","[\"IT-A\"]","{\"IT-A\":1}");
    long id=jdbc.queryForObject("SELECT id FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class);
    var controller=new me.coderman.batteryams.asset.api.AssetRentalController(jdbc);
    var cmd=new me.coderman.batteryams.asset.api.AssetRentalController.Command(987654L,"IT-rental",1L);
    tx.executeWithoutResult(s->controller.activate(id,cmd));
    tx.executeWithoutResult(s->controller.activate(id,cmd));
    assertEquals("IN_SERVICE",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE id=?",String.class,id));
    assertEquals(2L,jdbc.queryForObject("SELECT version FROM battery_asset WHERE id=?",Long.class,id));
    var other=new me.coderman.batteryams.asset.api.AssetRentalController.Command(987654L,"IT-other",1L);
    assertThrows(org.springframework.web.server.ResponseStatusException.class,()->tx.executeWithoutResult(s->controller.release(id,other)));
    tx.executeWithoutResult(s->controller.release(id,cmd));
    tx.executeWithoutResult(s->controller.release(id,cmd));
    assertThrows(IllegalStateException.class,()->returnEvent("IT-bypass",2,true));
    var event=mapper.readTree("""
      {"eventId":"IT-rental-return","tenantId":987654,"eventType":"warehouse.inbound.completed","aggregateType":"INBOUND_ORDER","aggregateId":"IT-RETURN","data":{"warehouseId":13,"batteryCodes":["IT-A"],"operation":"RETURN","rentalRef":"IT-rental","movementRevisions":{"IT-A":2}}}
      """);
    tx.executeWithoutResult(s->service.record(event,event.toString()));
    tx.executeWithoutResult(s->service.record(event,event.toString()));
    tx.executeWithoutResult(s->controller.release(id,cmd));
    assertEquals(2,revision());
    assertEquals(4L,jdbc.queryForObject("SELECT version FROM battery_asset WHERE id=?",Long.class,id));
    assertNull(jdbc.queryForObject("SELECT rental_ref FROM battery_asset WHERE id=?",String.class,id));
    assertEquals(13L,jdbc.queryForObject("SELECT current_location_id FROM battery_asset WHERE id=?",Long.class,id));
    assertEquals(java.util.Map.of("data",java.util.Map.of("returned",true)),controller.returned(id,987654L,"IT-rental"));
    assertEquals(2L,jdbc.queryForObject("SELECT COUNT(*) FROM battery_status_history WHERE battery_id=?",Long.class,id));
  }

  @Test void multipleRiskHoldsRestoreOriginalRentalLifecycleOnce() throws Exception {
    consume("IT-risk-dispatch","[\"IT-A\"]","{\"IT-A\":1}");
    long id=jdbc.queryForObject("SELECT id FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class);
    var rental=new me.coderman.batteryams.asset.api.AssetRentalController(jdbc);
    var rent=new me.coderman.batteryams.asset.api.AssetRentalController.Command(987654L,"IT-risk-rental",1L);
    tx.executeWithoutResult(s->rental.activate(id,rent));
    var risk=new me.coderman.batteryams.asset.api.AssetRiskController(jdbc);
    var h1=new me.coderman.batteryams.asset.api.AssetRiskController.Freeze(987654L,10L,"IT-A","first",1L);
    var h2=new me.coderman.batteryams.asset.api.AssetRiskController.Freeze(987654L,11L,"IT-A","second",1L);
    tx.executeWithoutResult(s->risk.freeze(id,h1));
    tx.executeWithoutResult(s->risk.freeze(id,h1));
    tx.executeWithoutResult(s->risk.freeze(id,h2));
    assertEquals("FROZEN",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE id=?",String.class,id));
    assertEquals("IN_SERVICE",jdbc.queryForObject("SELECT pre_freeze_status FROM battery_asset WHERE id=?",String.class,id));
    assertThrows(org.springframework.web.server.ResponseStatusException.class,()->tx.executeWithoutResult(s->rental.release(id,rent)));
    var release1=new me.coderman.batteryams.asset.api.AssetRiskController.Release(987654L,10L,"IT-A",1L);
    var release2=new me.coderman.batteryams.asset.api.AssetRiskController.Release(987654L,11L,"IT-A",1L);
    tx.executeWithoutResult(s->risk.release(id,release1));
    tx.executeWithoutResult(s->risk.release(id,release1));
    assertEquals("FROZEN",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE id=?",String.class,id));
    tx.executeWithoutResult(s->risk.release(id,release2));
    tx.executeWithoutResult(s->risk.release(id,release2));
    tx.executeWithoutResult(s->risk.freeze(id,h1));
    assertEquals("IN_SERVICE",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE id=?",String.class,id));
    assertEquals("IT-risk-rental",jdbc.queryForObject("SELECT rental_ref FROM battery_asset WHERE id=?",String.class,id));
    assertNull(jdbc.queryForObject("SELECT pre_freeze_status FROM battery_asset WHERE id=?",String.class,id));
    assertEquals(4L,jdbc.queryForObject("SELECT version FROM battery_asset WHERE id=?",Long.class,id));
    assertEquals(3L,jdbc.queryForObject("SELECT COUNT(*) FROM battery_status_history WHERE battery_id=?",Long.class,id));
  }

  @Test void alreadyCommittedReturnProjectsWithoutThawingManagedFreeze() throws Exception {
    consume("IT-risk-out","[\"IT-A\"]","{\"IT-A\":1}");
    long id=jdbc.queryForObject("SELECT id FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class);
    var risk=new me.coderman.batteryams.asset.api.AssetRiskController(jdbc);
    tx.executeWithoutResult(s->risk.freeze(id,new me.coderman.batteryams.asset.api.AssetRiskController.Freeze(987654L,20L,"IT-A","race",1L)));
    returnEvent("IT-return-in-flight",2,true);
    returnEvent("IT-return-in-flight",2,true);
    assertEquals("FROZEN",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE id=?",String.class,id));
    assertEquals(13L,jdbc.queryForObject("SELECT current_location_id FROM battery_asset WHERE id=?",Long.class,id));
    assertEquals(2,revision());
    tx.executeWithoutResult(s->risk.release(id,new me.coderman.batteryams.asset.api.AssetRiskController.Release(987654L,20L,"IT-A",1L)));
    assertEquals("AVAILABLE",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE id=?",String.class,id));
  }

  @Test void committedRentalReturnPreservesFreezeAndClearsRentalReference() throws Exception {
    consume("IT-risk-rental-out","[\"IT-A\"]","{\"IT-A\":1}");
    long id=jdbc.queryForObject("SELECT id FROM battery_asset WHERE tenant_id=987654 AND battery_code='IT-A'",Long.class);
    var rental=new me.coderman.batteryams.asset.api.AssetRentalController(jdbc);
    var rent=new me.coderman.batteryams.asset.api.AssetRentalController.Command(987654L,"IT-return-risk",1L);
    tx.executeWithoutResult(s->rental.activate(id,rent));
    tx.executeWithoutResult(s->rental.release(id,rent));
    var risk=new me.coderman.batteryams.asset.api.AssetRiskController(jdbc);
    tx.executeWithoutResult(s->risk.freeze(id,new me.coderman.batteryams.asset.api.AssetRiskController.Freeze(987654L,30L,"IT-A","in-flight return",1L)));
    var event=mapper.readTree("""
      {"eventId":"IT-risk-rental-return","tenantId":987654,"eventType":"warehouse.inbound.completed","aggregateType":"INBOUND_ORDER","aggregateId":"IT-RETURN","data":{"warehouseId":13,"batteryCodes":["IT-A"],"operation":"RETURN","rentalRef":"IT-return-risk","movementRevisions":{"IT-A":2}}}
      """);
    tx.executeWithoutResult(s->service.record(event,event.toString()));
    tx.executeWithoutResult(s->service.record(event,event.toString()));
    assertEquals("FROZEN",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE id=?",String.class,id));
    assertEquals("AVAILABLE",jdbc.queryForObject("SELECT pre_freeze_status FROM battery_asset WHERE id=?",String.class,id));
    assertNull(jdbc.queryForObject("SELECT rental_ref FROM battery_asset WHERE id=?",String.class,id));
    assertEquals(13L,jdbc.queryForObject("SELECT current_location_id FROM battery_asset WHERE id=?",Long.class,id));
    assertEquals(java.util.Map.of("data",java.util.Map.of("returned",true)),rental.returned(id,987654L,"IT-return-risk"));
    tx.executeWithoutResult(s->risk.release(id,new me.coderman.batteryams.asset.api.AssetRiskController.Release(987654L,30L,"IT-A",1L)));
    assertEquals("AVAILABLE",jdbc.queryForObject("SELECT lifecycle_status FROM battery_asset WHERE id=?",String.class,id));
  }
}
