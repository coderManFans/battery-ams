package me.coderman.batteryams.telemetry.api;

import com.sun.net.httpserver.HttpServer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;

@EnabledIfEnvironmentVariable(named="AMS_TEST_TELEMETRY_MYSQL_URL",matches=".+")
class TelemetryRiskMysqlTest {
  static final long T=987658L;
  static final LocalDateTime AT=LocalDateTime.of(2026,12,8,0,0);
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  HttpServer server;
  AlarmRiskLinker linker;
  TelemetryController controller;
  AtomicInteger httpStatus,calls;
  AtomicReference<String> riskStatus;
  @BeforeAll static void db(){
    var ds=new DriverManagerDataSource(System.getenv("AMS_TEST_TELEMETRY_MYSQL_URL"),"root",System.getenv("AMS_TEST_MYSQL_PASSWORD"));
    Flyway.configure().dataSource(ds).load().migrate();
    jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  }
  @BeforeEach void setup() throws Exception {
    for(String table:List.of("telemetry_alarm","telemetry_reading","telemetry_battery_watermark"))jdbc.update("DELETE FROM "+table+" WHERE tenant_id IN (?,?)",T,T+1);
    httpStatus=new AtomicInteger(200);calls=new AtomicInteger();riskStatus=new AtomicReference<>("OPEN");
    server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
    server.createContext("/api/v1/risk-events/telemetry-link",exchange->{
      calls.incrementAndGet();byte[] bytes=("{\"data\":{\"riskId\":123,\"riskStatus\":\""+riskStatus.get()+"\"}}").getBytes(StandardCharsets.UTF_8);
      exchange.getResponseHeaders().set("Content-Type","application/json");
      exchange.sendResponseHeaders(httpStatus.get(),bytes.length);
      try(var stream=exchange.getResponseBody()){stream.write(bytes);}
    });
    server.start();
    linker=new AlarmRiskLinker(jdbc,tx,"http://127.0.0.1:"+server.getAddress().getPort());
    controller=new TelemetryController(jdbc,linker);
  }
  @AfterEach void stop(){if(server!=null)server.stop(0);}
  BigDecimal d(String s){return new BigDecimal(s);}
  void reading(long tenant,int minute,String temp,String soc,String soh,String voltage){
    var r=new TelemetryController.ReadingRequest(tenant,"IT-A",AT.plusMinutes(minute),d(soc),d(soh),d(voltage),null,d(temp),null,"SIMULATOR");
    tx.execute(s->controller.ingest(r));
  }
  void normal(int minute){reading(T,minute,"30","80","95","48");}
  long count(long tenant,String table){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE tenant_id=?",Long.class,tenant);}
  long id(String type){return jdbc.queryForObject("SELECT id FROM telemetry_alarm WHERE tenant_id=? AND alarm_type=? AND active_slot=1",Long.class,T,type);}
  @Test void thresholdsAndChronologicalEpisodeDeduplication(){
    reading(T,1,"55","5","70","40");
    assertEquals(2,count(T,"telemetry_alarm"));
    long hot=id("HIGH_TEMPERATURE");
    assertEquals("PENDING",linker.detail(T,hot).get("riskLinkStatus"));
    assertEquals("NONE",linker.detail(T,id("LOW_SOC")).get("riskLinkStatus"));
    reading(T,2,"56","4","69","39");
    assertEquals(4,count(T,"telemetry_alarm"));
    reading(T,2,"56","4","69","39");reading(T,0,"90","0","0","0");
    assertEquals(4,count(T,"telemetry_alarm"));
    assertEquals(4,count(T,"telemetry_reading"));
    assertEquals(0,calls.get());
    var action=new TelemetryController.AlarmAction(T,1L);
    assertThrows(ResponseStatusException.class,()->tx.execute(s->controller.resolve(hot,action)));
    tx.execute(s->controller.acknowledge(hot,action));
    tx.execute(s->controller.resolve(hot,action));
    reading(T,1,"70","80","95","48");
    assertEquals(4,count(T,"telemetry_alarm"));
    reading(T,3,"55","80","95","48");
    assertEquals(5,count(T,"telemetry_alarm"));
    assertNotEquals(hot,id("HIGH_TEMPERATURE"));
    assertEquals("PENDING",linker.detail(T,hot).get("riskLinkStatus"));
  }
  @Test void latestQueriesAgreeAndTenantEpisodesAreSeparate(){
    normal(5);reading(T,1,"90","0","0","0");
    assertEquals(0,count(T,"telemetry_alarm"));
    var single=(List<?>)controller.latest(T,"IT-A").get("data");
    var all=(List<?>)controller.latest(T,null).get("data");
    assertEquals(single,all);
    reading(T+1,1,"55","80","95","48");
    assertEquals(1,count(T+1,"telemetry_alarm"));assertEquals(0,count(T,"telemetry_alarm"));
    long other=jdbc.queryForObject("SELECT id FROM telemetry_alarm WHERE tenant_id=?",Long.class,T+1);
    assertThrows(ResponseStatusException.class,()->linker.detail(T,other));
  }
  @Test void concurrentReadingsOnlyOpenOneEpisode() throws Exception {
    try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
      var a=pool.submit(()->reading(T,1,"55","80","95","48"));
      var b=pool.submit(()->reading(T,2,"56","80","95","48"));
      a.get(15,java.util.concurrent.TimeUnit.SECONDS);b.get(15,java.util.concurrent.TimeUnit.SECONDS);
    }
    assertEquals(2,count(T,"telemetry_reading"));assertEquals(1,count(T,"telemetry_alarm"));
  }
  @Test void pendingRiskRetriesAndCriticalAwaitsFreeze(){
    reading(T,1,"55","80","69","48");
    long hot=id("HIGH_TEMPERATURE"),high=id("LOW_SOH");
    httpStatus.set(503);
    assertEquals("PENDING",linker.advance(T,hot).get("riskLinkStatus"));
    assertNotNull(linker.detail(T,hot).get("riskLinkError"));
    httpStatus.set(200);
    riskStatus.set("OPEN");
    assertEquals("LINKED",linker.advance(T,high).get("riskLinkStatus"));
    riskStatus.set("FREEZING");
    var pending=linker.advance(T,hot);
    assertEquals("PENDING",pending.get("riskLinkStatus"));assertEquals(123L,pending.get("riskId"));
    riskStatus.set("FROZEN");
    linker.resumePending();
    assertEquals("LINKED",linker.detail(T,hot).get("riskLinkStatus"));
    int prior=calls.get();linker.advance(T,hot);assertEquals(prior,calls.get());
    var action=new TelemetryController.AlarmAction(T,1L);
    tx.execute(s->controller.acknowledge(hot,action));tx.execute(s->controller.resolve(hot,action));
    normal(2);
    assertEquals(prior,calls.get());assertEquals("LINKED",linker.detail(T,hot).get("riskLinkStatus"));
  }

  @Test void batchRollsBackReadingsAlarmsAndWatermarkOnLaterFailure(){
    var first=new TelemetryController.ReadingRequest(T,"IT-A",AT,d("80"),d("95"),d("48"),null,d("55"),null,"SIMULATOR");
    var invalid=new TelemetryController.ReadingRequest(T,"IT-B",AT,d("80"),d("95"),d("48"),null,d("55"),null,"X".repeat(100));
    assertThrows(org.springframework.dao.DataAccessException.class,()->tx.execute(s->controller.batch(new TelemetryController.BatchRequest(T,List.of(first,invalid)))));
    assertEquals(0,count(T,"telemetry_reading"));
    assertEquals(0,count(T,"telemetry_alarm"));
    assertEquals(0,count(T,"telemetry_battery_watermark"));
  }
}
