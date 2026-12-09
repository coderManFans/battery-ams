package me.coderman.batteryams.billing.api;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@EnabledIfEnvironmentVariable(named="AMS_TEST_BILLING_MYSQL_URL",matches=".+")
class BillingMysqlTest {
  static final long T=987660L;
  static final String REF="IT-BILL";
  static final LocalDate START=LocalDate.of(2026,12,1);
  static JdbcTemplate jdbc;
  static TransactionTemplate tx;
  RentalBillingSource source;
  BillingService billing;
  @BeforeAll static void db(){
    var ds=new DriverManagerDataSource(System.getenv("AMS_TEST_BILLING_MYSQL_URL"),"root",System.getenv("AMS_TEST_MYSQL_PASSWORD"));
    Flyway.configure().dataSource(ds).load().migrate();
    jdbc=new JdbcTemplate(ds);tx=new TransactionTemplate(new DataSourceTransactionManager(ds));
  }
  @BeforeEach void setup(){
    for(String table:List.of("billing_refund_allocation","billing_refund_request","billing_channel_record","billing_allocation","billing_credit","billing_payment","billing_refund","billing_bill","billing_account","billing_sync_error","billing_job_run","billing_tariff"))
      jdbc.update("DELETE FROM "+table+" WHERE tenant_id IN (?,?)",T,T+1);
    source=mock(RentalBillingSource.class);billing=new BillingService(jdbc,tx,source);
  }
  RentalBillingSource.Snapshot snap(String status,long rev,int initial,List<RentalBillingSource.Renewal> renewals,LocalDate asOf,LocalDate term){
    var end=START.plusDays(initial+renewals.stream().mapToInt(RentalBillingSource.Renewal::days).sum());
    return new RentalBillingSource.Snapshot(T,REF,1,"LFP-52",status,START,end,initial,rev,term,asOf,renewals);
  }
  void set(RentalBillingSource.Snapshot s){when(source.snapshot(T,REF)).thenReturn(s);}
  void active(){set(snap("ACTIVE",1,3,List.of(),START,null));}
  Map<String,Object> sync(){return billing.sync(T,REF,"MANUAL_SYNC");}
  Map<String,Object> row(){return billing.statement(T,REF);}
  long n(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
  @SuppressWarnings("unchecked") List<Map<String,Object>> list(Map<String,Object> row,String key){return (List<Map<String,Object>>)row.get(key);}
  Map<String,Object> bill(Map<String,Object> row,String subtype){return list(row,"bills").stream().filter(b->subtype.equals(b.get("feeSubtype"))).findFirst().orElseThrow();}
  long count(String table){return jdbc.queryForObject("SELECT COUNT(*) FROM "+table+" WHERE tenant_id=?",Long.class,T);}
  BillingController.Payment pay(String ref,long amount,String status){return new BillingController.Payment(T,ref,amount,status,1L);}
  BillingController.Fee fee(String key,String type,long amount){return new BillingController.Fee(T,key,type,amount,"Evidence",1L);}
  BillingController.Credit credit(String key,long bill,long amount){return new BillingController.Credit(T,key,bill,"DISCOUNT",amount,"Approved discount",2L);}
  BillingController.Settle settle(String ref){return new BillingController.Settle(T,ref,3L);}
  @Test void initialRenewalAndTariffSnapshotAreExactAndIdempotent(){
    set(snap("ACTIVATING",0,3,List.of(),START,null));
    assertEquals("NOT_BILLABLE",sync().get("status"));assertEquals(0,count("billing_account"));
    active();var first=sync();assertEquals(24000,n(first,"totalChargeFen"));
    assertEquals(4000,n(first,"revenueChargeFen"));assertEquals(20000,n(first,"depositChargeFen"));
    assertEquals(3,list(first,"bills").size());assertEquals(3,list(sync(),"bills").size());
    // A later inserted synthetic tariff must never change existing contract pricing.
    jdbc.update("INSERT INTO billing_tariff(tenant_id,model_code,effective_date,daily_fen,overdue_daily_fen,deposit_fen,activation_fen,operator_id) VALUES(?, 'LFP-52', ?, 1200,1800,25000,1200,1)",T,START.minusDays(1));
    var re=new RentalBillingSource.Renewal("renew",2,START.plusDays(3),START.plusDays(5));
    set(snap("ACTIVE",2,3,List.of(re),START.plusDays(1),null));
    var extended=sync();assertEquals(26000,n(extended,"totalChargeFen"));
    assertEquals(2000,n(bill(extended,"RENEWAL_RENT"),"amountFen"));assertEquals(4,count("billing_bill"));
    sync();assertEquals(4,count("billing_bill"));
    set(snap("ACTIVE",1,3,List.of(),START,null));
    assertThrows(ResponseStatusException.class,()->sync());assertEquals(4,count("billing_bill"));
  }
  @Test void configuredTariffSelectsEffectiveVersionAndRejectsBackdating(){
    var future=LocalDate.now(ZoneOffset.UTC).plusDays(2);
    var tariff=new BillingController.Tariff(T,"LFP-52",future,1200L,1800L,25000L,500L,1L);
    assertNotNull(billing.tariff(tariff).get("id"));
    assertThrows(ResponseStatusException.class,()->billing.tariff(tariff));
    assertThrows(ResponseStatusException.class,()->billing.tariff(new BillingController.Tariff(T,"LFP-52",future.minusDays(3),1L,1L,0L,0L,1L)));
    set(new RentalBillingSource.Snapshot(T,REF,1,"LFP-52","ACTIVE",future,future.plusDays(3),3,1,null,future,List.of()));
    var row=sync();assertEquals(29100,n(row,"totalChargeFen"));assertEquals(3600,n(bill(row,"INITIAL_RENT"),"amountFen"));
    assertNotNull(row.get("tariffId"));
  }
  @Test void scheduledOverdueUsesCompletedUtcDaysAndStopsAtReturn(){
    set(snap("ACTIVE",1,3,List.of(),START.plusDays(5),null));
    when(source.scan(0)).thenReturn(List.of(new RentalBillingSource.Scan(1,T,REF)));
    billing.scan();var a=row();
    assertEquals(27000,n(a,"totalChargeFen"));
    assertEquals(2,list(a,"bills").stream().filter(x->"OVERDUE_RENT".equals(x.get("feeSubtype"))&&"SCHEDULED".equals(x.get("origin"))).count());
    billing.scan();assertEquals(5,count("billing_bill"));
    set(snap("RETURNING",2,3,List.of(),START.plusDays(6),null));sync();assertEquals(28500,n(row(),"totalChargeFen"));
    set(snap("TERMINATED",3,3,List.of(),START.plusDays(9),START.plusDays(6)));sync();
    assertEquals(28500,n(row(),"totalChargeFen"));
    set(snap("TERMINATED",3,3,List.of(),START.plusDays(20),START.plusDays(6)));sync();
    assertEquals(6,count("billing_bill"));
  }
  @Test void manualFeesAndCreditsHaveStrictReplayAndLimits(){
    active();var first=sync();long deposit=n(bill(first,"SECURITY_DEPOSIT"),"id");
    for(var subtype:List.of("TRANSPORT","MAINTENANCE","INSPECTION","DAMAGE","LOSS","DELIVERY","PICKUP","CHARGING","BATTERY_SWAP","REPAIR"))billing.manualFee(REF,fee(subtype,subtype,500));
    billing.manualFee(REF,fee("DAMAGE","DAMAGE",500));assertEquals(13,count("billing_bill"));
    assertThrows(ResponseStatusException.class,()->billing.manualFee(REF,fee("DAMAGE","DAMAGE",501)));
    assertThrows(ResponseStatusException.class,()->billing.manualFee(REF,fee("bad","INITIAL_RENT",100)));
    long damage=n(bill(row(),"DAMAGE"),"id");
    billing.credit(REF,credit("DISC",damage,200));billing.credit(REF,credit("DISC",damage,200));
    assertEquals(1,count("billing_credit"));assertEquals(200,n(row(),"creditFen"));
    assertThrows(ResponseStatusException.class,()->billing.credit(REF,credit("OVER",damage,301)));
    assertThrows(ResponseStatusException.class,()->billing.credit(REF,credit("DEPOSIT",deposit,100)));
    assertEquals(28800,n(row(),"outstandingFen"));
    assertThrows(ResponseStatusException.class,()->billing.statement(T+1,REF));
  }
  @Test void orderPaymentAutoBillsAndAllocatesAndFailedPaymentHasNoCash(){
    active();var failed=billing.orderPayment(REF,pay("FAILED",24000,"FAILED"));
    assertEquals(24000,n(failed,"outstandingFen"));assertEquals(0,n(failed,"paidFen"));assertEquals(0,count("billing_allocation"));
    assertEquals("ORDER_PAYMENT",bill(failed,"INITIAL_RENT").get("origin"));
    var p=billing.orderPayment(REF,pay("P1",4000,"SUCCESS"));
    assertEquals(4000,n(p,"paidFen"));assertEquals(20000,n(p,"outstandingFen"));assertEquals(2,count("billing_allocation"));
    billing.orderPayment(REF,pay("P1",4000,"SUCCESS"));assertEquals(2,count("billing_payment"));
    assertThrows(ResponseStatusException.class,()->billing.orderPayment(REF,pay("P1",4001,"SUCCESS")));
    assertThrows(ResponseStatusException.class,()->billing.orderPayment(REF,pay("OVER",20001,"SUCCESS")));
    long activation=n(bill(p,"ACTIVATION"),"id");
    billing.payment(REF,activation,"MANUAL_RECEIPT",pay("MAN",1000,"SUCCESS"));
    var finalPay=billing.orderPayment(REF,pay("P2",19000,"SUCCESS"));
    assertEquals(0,n(finalPay,"outstandingFen"));assertEquals(20000,n(finalPay,"depositLiabilityFen"));
    assertEquals(24000,n(finalPay,"paidFen"));
    assertEquals(4,count("billing_allocation"));
  }
  @Test void settlementRequiresReturnAndAllDuesAndRefundsDepositOnce(){
    active();sync();assertThrows(ResponseStatusException.class,()->billing.settle(REF,settle("S")));
    set(snap("TERMINATED",3,3,List.of(),START.plusDays(1),START.plusDays(1)));
    assertThrows(ResponseStatusException.class,()->billing.settle(REF,settle("S")));
    billing.manualFee(REF,fee("damage","DAMAGE",2000));
    billing.orderPayment(REF,pay("all",26000,"SUCCESS"));
    var done=billing.settle(REF,settle("S"));
    assertEquals("SETTLED",done.get("status"));assertEquals(20000,n(done,"refundedFen"));assertEquals(0,n(done,"depositLiabilityFen"));
    assertEquals(6000,n(done,"netReceivedFen"));assertEquals(0,n(done,"outstandingFen"));
    billing.settle(REF,settle("S"));assertEquals(1,count("billing_refund"));
    assertThrows(ResponseStatusException.class,()->billing.settle(REF,settle("other")));
    assertThrows(ResponseStatusException.class,()->billing.manualFee(REF,fee("new","LOSS",1)));
    billing.manualFee(REF,fee("damage","DAMAGE",2000));
    billing.orderPayment(REF,pay("all",26000,"SUCCESS"));
    assertEquals(1,count("billing_payment"));
  }
  @Test void concurrentSyncAndPaymentsCannotDoubleChargeOrOvercollect() throws Exception{
    active();
    try(var pool=Executors.newFixedThreadPool(2)){
      var a=pool.submit(()->sync());var b=pool.submit(()->sync());
      assertEquals(24000,n(a.get(15,TimeUnit.SECONDS),"totalChargeFen"));assertEquals(24000,n(b.get(15,TimeUnit.SECONDS),"totalChargeFen"));
      assertEquals(3,count("billing_bill"));
      var p=pool.submit(()->billing.orderPayment(REF,pay("SAME",12000,"SUCCESS")));
      var q=pool.submit(()->billing.orderPayment(REF,pay("SAME",12000,"SUCCESS")));
      p.get(15,TimeUnit.SECONDS);q.get(15,TimeUnit.SECONDS);
      assertEquals(1,count("billing_payment"));assertEquals(12000,n(row(),"paidFen"));
      var x=pool.submit(()->{try{billing.orderPayment(REF,pay("X",12000,"SUCCESS"));return true;}catch(ResponseStatusException e){return false;}});
      var z=pool.submit(()->{try{billing.orderPayment(REF,pay("Z",12000,"SUCCESS"));return true;}catch(ResponseStatusException e){return false;}});
      assertNotEquals(x.get(15,TimeUnit.SECONDS),z.get(15,TimeUnit.SECONDS));
      assertEquals(24000,n(row(),"paidFen"));assertEquals(0,n(row(),"outstandingFen"));
    }
  }
  @Test void schedulerRecordsFailureAndResumesAndCatchupIsBounded(){
    when(source.scan(0)).thenReturn(List.of(new RentalBillingSource.Scan(1,T,REF)));
    when(source.snapshot(T,REF)).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"temporary"));
    billing.scan();assertEquals(1,count("billing_sync_error"));
    doReturn(snap("TERMINATED",3,1,List.of(),START.plusDays(400),START.plusDays(400))).when(source).snapshot(T,REF);
    billing.scan();assertEquals(0,count("billing_sync_error"));
    assertEquals(369,count("billing_bill"));assertEquals(true,row().get("catchupPending"));
    sync();assertEquals(402,count("billing_bill"));assertEquals(false,row().get("catchupPending"));
    assertEquals(1000+21000+399*1500L,n(row(),"totalChargeFen"));
  }

  @Test void manualBatchAuditIsTenantScopedAndFailedRunsAreVisible(){
    active();
    when(source.scan(0,T,10)).thenReturn(List.of(new RentalBillingSource.Scan(1,T,REF)));
    var run=billing.manualBatch(new BillingController.Batch(T,0L,10,1L));
    assertEquals("SUCCESS",run.get("status"));assertEquals(1,n(run,"succeeded"));
    assertEquals("MANUAL_BATCH",bill(row(),"INITIAL_RENT").get("origin"));
    assertEquals(1,billing.jobRuns(T).size());assertTrue(billing.jobRuns(T+1).isEmpty());
    when(source.scan(1,T,10)).thenThrow(new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE));
    var failed=billing.manualBatch(new BillingController.Batch(T,1L,10,1L));
    assertEquals("FAILED",failed.get("status"));assertNotNull(failed.get("lastError"));
    when(source.scan(0,T,10)).thenReturn(List.of(new RentalBillingSource.Scan(2,T+1,"OTHER")));
    assertEquals("FAILED",billing.manualBatch(new BillingController.Batch(T,0L,10,1L)).get("status"));
    assertEquals(3,count("billing_bill"));
    when(source.scan(0)).thenReturn(List.of(new RentalBillingSource.Scan(1,T,REF)));
    billing.scan();assertEquals("SCHEDULED",billing.jobRuns(T).get(0).get("triggerType"));
    assertEquals(3,count("billing_bill"));
  }
  @Test void fullyWaivedBillIsClearedNotPaidAndAccountingReconciles(){
    active();sync();billing.manualFee(REF,fee("repair","REPAIR",500));
    long id=n(bill(row(),"REPAIR"),"id");
    billing.credit(REF,new BillingController.Credit(T,"waive",id,"WAIVER",500L,"Approved",2L));
    var a=row();assertEquals("CLEARED",bill(a,"REPAIR").get("status"));
    assertEquals(0,n(bill(a,"REPAIR"),"paidFen"));
    assertEquals(n(a,"totalChargeFen"),n(a,"paidFen")+n(a,"creditFen")+n(a,"outstandingFen"));
    assertEquals(4000,n(a,"netRevenueReceivableFen"));assertEquals(4000,n(a,"revenueOutstandingFen"));
    assertEquals(17,BillingService.feeTypes().size());
  }

  @Test void refundReservationReviewExecutionAndReopenedBalance(){
    active();var a=sync();long id=n(bill(a,"INITIAL_RENT"),"id");
    billing.payment(REF,id,"MANUAL_RECEIPT",pay("REFUND-PAY",3000,"SUCCESS"));
    var finance=new FinanceCommandController(jdbc,tx);
    var request=new FinanceCommandController.Refund(T,REF,"REFUND-PAY","R1",2000L,"Correction",1L);
    finance.refund(request);finance.refund(request);
    assertEquals(1,count("billing_refund_request"));
    assertThrows(ResponseStatusException.class,()->finance.refund(new FinanceCommandController.Refund(T,REF,"REFUND-PAY","R2",1500L,"Correction",1L)));
    assertThrows(ResponseStatusException.class,()->finance.review("R1",new FinanceCommandController.Review(T,1L,true)));
    finance.review("R1",new FinanceCommandController.Review(T,2L,true));
    finance.execute("R1",new FinanceCommandController.Execute(T,3L));
    finance.execute("R1",new FinanceCommandController.Execute(T,3L));
    assertEquals(2000,n(row(),"generalRefundedFen"));
    assertEquals(2000,n(bill(row(),"INITIAL_RENT"),"outstandingFen"));
    assertEquals(1000,n(row(),"netReceivedFen"));
    billing.payment(REF,id,"MANUAL_RECEIPT",pay("REPAY",2000,"SUCCESS"));
    assertEquals(0,n(bill(row(),"INITIAL_RENT"),"outstandingFen"));
    assertThrows(ResponseStatusException.class,()->finance.execute("R1",new FinanceCommandController.Execute(T+1,3L)));
  }
  @Test void reconciliationClassifiesAndArrearsReflectRepayment(){
    active();var a=sync();long id=n(bill(a,"INITIAL_RENT"),"id");
    var finance=new FinanceCommandController(jdbc,tx);
    var queries=new FinanceQueryController(jdbc);
    var day=LocalDate.now(ZoneOffset.UTC);
    billing.payment(REF,id,"MANUAL_RECEIPT",pay("P-REC",1000,"SUCCESS"));
    var channel=new FinanceCommandController.Channel(T,"DEMO","EXT","P-REC","RECEIPT",900L,day,1L);
    finance.channel(channel);finance.channel(channel);
    assertEquals(1,count("billing_channel_record"));
    assertEquals("AMOUNT_MISMATCH",list(queries.reconcile(T,day,1,20),"data").get(0).get("status"));
    jdbc.update("UPDATE billing_bill SET created_at=UTC_TIMESTAMP()-INTERVAL 9 DAY WHERE tenant_id=? AND id=?",T,id);
    assertEquals(2000,n(list(queries.arrears(T,1,20),"data").get(0),"outstandingFen"));
    billing.payment(REF,id,"MANUAL_RECEIPT",pay("P-FINAL",2000,"SUCCESS"));
    assertEquals(0,n(queries.arrears(T,1,20),"total"));
  }
}
