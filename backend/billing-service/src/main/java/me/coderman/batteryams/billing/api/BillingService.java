package me.coderman.batteryams.billing.api;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.scheduling.annotation.Scheduled;
import java.time.*;
import java.util.*;

@Service
public class BillingService {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final RentalBillingSource source;
  private long cursor=0;
  public BillingService(JdbcTemplate jdbc,TransactionTemplate tx,RentalBillingSource source){this.jdbc=jdbc;this.tx=tx;this.source=source;}
  private static final Map<String,String> MANUAL=Map.of("TRANSPORT","SERVICE","DELIVERY","SERVICE","PICKUP","SERVICE","MAINTENANCE","SERVICE","INSPECTION","SERVICE","REPAIR","SERVICE","CHARGING","SERVICE","BATTERY_SWAP","SERVICE","DAMAGE","COMPENSATION","LOSS","COMPENSATION");
  private static final Map<String,String> NAMES=Map.ofEntries(Map.entry("INITIAL_RENT","首租租金"),Map.entry("RENEWAL_RENT","续租租金"),Map.entry("OVERDUE_RENT","逾期占用费"),Map.entry("SECURITY_DEPOSIT","履约押金"),Map.entry("ACTIVATION","开通服务费"),Map.entry("TRANSPORT","运输费"),Map.entry("DELIVERY","配送费"),Map.entry("PICKUP","取回费"),Map.entry("MAINTENANCE","维护费"),Map.entry("INSPECTION","巡检费"),Map.entry("REPAIR","维修费"),Map.entry("CHARGING","充电服务费"),Map.entry("BATTERY_SWAP","换电服务费"),Map.entry("DAMAGE","损坏赔偿"),Map.entry("LOSS","丢失赔偿"),Map.entry("DISCOUNT","优惠"),Map.entry("WAIVER","减免"));
  private static Map<String,Object> item(String type,String subtype,String direction,String entry,String unit){
    return Map.of("feeItemCode",subtype,"feeItemName",NAMES.get(subtype),"feeType",type,"feeSubtype",subtype,"direction",direction,"entry",entry,"unit",unit);
  }
  static List<Map<String,Object>> feeTypes(){
    var result=new ArrayList<Map<String,Object>>();
    for(String s:List.of("INITIAL_RENT","RENEWAL_RENT","OVERDUE_RENT"))result.add(item("RENTAL",s,"CHARGE","AUTO","DAY"));
    result.add(item("DEPOSIT","SECURITY_DEPOSIT","CHARGE","AUTO","ORDER"));
    result.add(item("SERVICE","ACTIVATION","CHARGE","AUTO","ORDER"));
    MANUAL.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e->result.add(item(e.getValue(),e.getKey(),"CHARGE","MANUAL","AMOUNT")));
    for(String s:List.of("DISCOUNT","WAIVER"))result.add(item("ADJUSTMENT",s,"CREDIT","MANUAL","AMOUNT"));
    return result;
  }
  private ResponseStatusException bad(String s){return new ResponseStatusException(HttpStatus.BAD_REQUEST,s);}
  private ResponseStatusException conflict(String s){return new ResponseStatusException(HttpStatus.CONFLICT,s);}
  private Map<String,Object> one(List<Map<String,Object>> rows){if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Billing record not found");return rows.get(0);}
  private long n(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
  private boolean same(Map<String,Object> row,String key,Long v){return v==null?row.get(key)==null:row.get(key) instanceof Number num&&num.longValue()==v;}
  private LocalDate date(Map<String,Object> row,String key){var d=row.get(key);return d==null?null:LocalDate.parse(d.toString());}
  private Map<String,Object> lock(long tenant,String ref){return one(jdbc.queryForList("SELECT * FROM billing_account WHERE tenant_id=? AND rental_ref=? FOR UPDATE",tenant,ref));}
  private boolean pending(Map<String,Object> a){Object v=a.get("catchup_pending");return Boolean.TRUE.equals(v)||v instanceof Number n&&n.intValue()!=0;}
  private void open(Map<String,Object> a){if(!"OPEN".equals(a.get("status")))throw conflict("Account settled");}
  private long sum(String sql,Object... args){return jdbc.queryForObject(sql,java.math.BigDecimal.class,args).longValueExact();}
  public List<Map<String,Object>> tariffs(long tenant){return jdbc.queryForList("SELECT id,model_code AS modelCode,effective_date AS effectiveDate,daily_fen AS dailyFen,overdue_daily_fen AS overdueDailyFen,deposit_fen AS depositFen,activation_fen AS activationFen,operator_id AS operatorId FROM billing_tariff WHERE tenant_id=? ORDER BY model_code,effective_date DESC",tenant);}
  public Map<String,Object> tariff(BillingController.Tariff c){
    if(!c.effectiveDate().isAfter(LocalDate.now(ZoneOffset.UTC)))throw bad("Tariff must be effective in future UTC date");
    try{
      if(jdbc.update("INSERT INTO billing_tariff(tenant_id,model_code,effective_date,daily_fen,overdue_daily_fen,deposit_fen,activation_fen,operator_id) SELECT ?,?,?,?,?,?,?,? WHERE ?>UTC_DATE()",c.tenantId(),c.modelCode(),c.effectiveDate(),c.dailyFen(),c.overdueDailyFen(),c.depositFen(),c.activationFen(),c.operatorId(),c.effectiveDate())!=1)throw bad("Tariff effective date passed");
    }catch(DuplicateKeyException e){throw conflict("Tariff version already exists");}
    return one(jdbc.queryForList("SELECT id,model_code AS modelCode,effective_date AS effectiveDate,daily_fen AS dailyFen,overdue_daily_fen AS overdueDailyFen,deposit_fen AS depositFen,activation_fen AS activationFen FROM billing_tariff WHERE tenant_id=? AND model_code=? AND effective_date=?",c.tenantId(),c.modelCode(),c.effectiveDate()));
  }
  private void validate(RentalBillingSource.Snapshot s){
    if(s.tenantId()<=0||s.rentalRef().isBlank()||s.customerId()<=0||s.modelCode().isBlank()||s.initialDays()<1||s.initialDays()>3650||s.revision()<0||s.startDate().isAfter(s.asOfDate())||!Set.of("ACTIVATING","ACTIVE","RETURNING","TERMINATED").contains(s.status()))throw conflict("Invalid source snapshot");
    if("TERMINATED".equals(s.status())!=(s.terminatedDate()!=null)||s.terminatedDate()!=null&&(s.terminatedDate().isBefore(s.startDate())||s.terminatedDate().isAfter(s.asOfDate())))throw conflict("Invalid confirmed termination date");
    LocalDate end=s.startDate().plusDays(s.initialDays());Set<String> keys=new HashSet<>();
    for(var re:s.renewals()){
      if(re.requestId().isBlank()||re.requestId().length()>64||!keys.add(re.requestId())||re.days()<1||re.days()>3650||!end.equals(re.previousEndDate())||!end.plusDays(re.days()).equals(re.newEndDate()))throw conflict("Invalid renewal chain");
      end=re.newEndDate();
    }
    if(!end.equals(s.endDate()))throw conflict("Invalid contract end date");
  }
  private void bill(long tenant,long account,String key,String type,String subtype,String origin,int quantity,long unit,LocalDate start,LocalDate end,String reason,long actor){
    if(unit==0)return;
    long amount=Math.multiplyExact(quantity,unit);
    var prior=jdbc.queryForList("SELECT * FROM billing_bill WHERE tenant_id=? AND account_id=? AND source_key=?",tenant,account,key);
    if(!prior.isEmpty()){
      var b=prior.get(0);
      if(!type.equals(b.get("fee_type"))||!subtype.equals(b.get("fee_subtype"))||!same(b,"quantity",(long)quantity)||!same(b,"unit_fen",unit)||!Objects.equals(start,date(b,"period_start"))||!Objects.equals(end,date(b,"period_end"))||!reason.equals(b.get("reason"))||!same(b,"operator_id",actor))throw conflict("Fee source replay differs");
      return;
    }
    jdbc.update("INSERT INTO billing_bill(tenant_id,account_id,source_key,fee_type,fee_subtype,origin,quantity,unit_fen,amount_fen,period_start,period_end,reason,operator_id) VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?)",tenant,account,key,type,subtype,origin,quantity,unit,amount,start,end,reason,actor);
  }
  private Map<String,Object> apply(RentalBillingSource.Snapshot s,String origin){
    validate(s);
    if("ACTIVATING".equals(s.status()))return Map.of("rentalRef",s.rentalRef(),"rentalStatus","ACTIVATING","status","NOT_BILLABLE");
    return tx.execute(st->{
      long tenant=s.tenantId();String ref=s.rentalRef();
      var plans=jdbc.queryForList("SELECT * FROM billing_tariff WHERE tenant_id=? AND model_code=? AND effective_date<=? ORDER BY effective_date DESC LIMIT 1 FOR SHARE",tenant,s.modelCode(),s.startDate());
      var rate=plans.isEmpty()?Map.<String,Object>of("daily_fen",1000L,"overdue_daily_fen",1500L,"deposit_fen",20000L,"activation_fen",1000L):plans.get(0);
      jdbc.update("INSERT INTO billing_account(tenant_id,rental_ref,customer_id,model_code,tariff_id,daily_fen,overdue_daily_fen,deposit_fen,activation_fen,start_date,end_date,source_revision,as_of_date,rental_status,terminated_date,next_overdue_date) VALUES(?,?,?,?,?,?,?,?,?,?,?,-1,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",tenant,ref,s.customerId(),s.modelCode(),rate.get("id"),n(rate,"daily_fen"),n(rate,"overdue_daily_fen"),n(rate,"deposit_fen"),n(rate,"activation_fen"),s.startDate(),s.endDate(),s.asOfDate(),s.status(),s.terminatedDate(),s.endDate());
      var a=lock(tenant,ref);long id=n(a,"id");
      if(!same(a,"customer_id",s.customerId())||!s.modelCode().equals(a.get("model_code"))||!s.startDate().equals(date(a,"start_date")))throw conflict("Rental identity changed");
      if(s.revision()<n(a,"source_revision")||s.asOfDate().isBefore(date(a,"as_of_date")))throw conflict("Stale rental snapshot");
      if(s.revision()==n(a,"source_revision")&&(!s.endDate().equals(date(a,"end_date"))||!s.status().equals(a.get("rental_status"))||!Objects.equals(s.terminatedDate(),date(a,"terminated_date"))))throw conflict("Snapshot revision inconsistent");
      if("TERMINATED".equals(a.get("rental_status"))&&(!"TERMINATED".equals(s.status())||!Objects.equals(s.terminatedDate(),date(a,"terminated_date"))))throw conflict("Termination is immutable");
      if("SETTLED".equals(a.get("status"))){
        if(s.revision()!=n(a,"source_revision")||!"TERMINATED".equals(s.status()))throw conflict("Settled contract changed");
        return statementLocked(a);
      }
      LocalDate oldEnd=date(a,"end_date"),next=date(a,"next_overdue_date");
      if(s.endDate().isBefore(oldEnd)||s.endDate().isAfter(oldEnd)&&next.isAfter(oldEnd))throw conflict("Renewal overlaps previously billed overdue days");
      if(s.endDate().isAfter(next))next=s.endDate();
      bill(tenant,id,"INITIAL","RENTAL","INITIAL_RENT",origin,s.initialDays(),n(a,"daily_fen"),s.startDate(),s.startDate().plusDays(s.initialDays()),"Initial contract",0);
      bill(tenant,id,"DEPOSIT","DEPOSIT","SECURITY_DEPOSIT",origin,1,n(a,"deposit_fen"),null,null,"Refundable security deposit",0);
      bill(tenant,id,"ACTIVATION","SERVICE","ACTIVATION",origin,1,n(a,"activation_fen"),null,null,"Activation service",0);
      for(var re:s.renewals())bill(tenant,id,"RENEW:"+re.requestId(),"RENTAL","RENEWAL_RENT",origin,re.days(),n(a,"daily_fen"),re.previousEndDate(),re.newEndDate(),"Contract renewal",0);
      LocalDate cutoff=s.terminatedDate()==null?s.asOfDate():s.terminatedDate();
      if(next.isAfter(cutoff)&&next.isAfter(s.endDate()))throw conflict("Overdue cutoff regressed");
      for(int i=0;i<366&&next.isBefore(cutoff);i++){
        bill(tenant,id,"OVERDUE:"+next,"RENTAL","OVERDUE_RENT",origin,1,n(a,"overdue_daily_fen"),next,next.plusDays(1),"Completed overdue UTC day",0);next=next.plusDays(1);
      }
      jdbc.update("UPDATE billing_account SET end_date=?,source_revision=?,as_of_date=?,rental_status=?,terminated_date=?,next_overdue_date=?,catchup_pending=? WHERE tenant_id=? AND id=?",s.endDate(),s.revision(),s.asOfDate(),s.status(),s.terminatedDate(),next,next.isBefore(cutoff),tenant,id);
      return statementLocked(lock(tenant,ref));
    });
  }
  public Map<String,Object> sync(long tenant,String ref,String origin){
    try{
      var result=apply(source.snapshot(tenant,ref),origin);
      jdbc.update("DELETE FROM billing_sync_error WHERE tenant_id=? AND rental_ref=?",tenant,ref);return result;
    }catch(RuntimeException e){
      String err=e instanceof ResponseStatusException re?re.getStatusCode()+" "+re.getReason():"Billing sync failed";
      jdbc.update("INSERT INTO billing_sync_error(tenant_id,rental_ref,last_error) VALUES(?,?,?) ON DUPLICATE KEY UPDATE last_error=VALUES(last_error)",tenant,ref,err.substring(0,Math.min(err.length(),500)));throw e;
    }
  }
  private String startRun(long tenant,String trigger,long operator,long after){
    String run=UUID.randomUUID().toString();
    jdbc.update("INSERT INTO billing_job_run(tenant_id,run_no,trigger_type,operator_id,start_cursor,next_cursor,status) VALUES(?,?,?,?,?,?,'RUNNING')",tenant,run,trigger,operator,after,after);
    return run;
  }
  private void finishRun(long tenant,String run,long next,int scanned,int ok,int failed,String error){
    String status=error!=null||failed>0&&ok==0?"FAILED":failed>0?"PARTIAL":"SUCCESS";
    jdbc.update("UPDATE billing_job_run SET next_cursor=?,scanned=?,succeeded=?,failed=?,status=?,last_error=?,finished_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND run_no=?",next,scanned,ok,failed,status,error,tenant,run);
  }
  private Map<String,Object> runDetail(long tenant,String run){
    return one(jdbc.queryForList("SELECT run_no AS runNo,trigger_type AS triggerType,operator_id AS operatorId,start_cursor AS startCursor,next_cursor AS nextCursor,scanned,succeeded,failed,status,last_error AS lastError,started_at AS startedAt,finished_at AS finishedAt FROM billing_job_run WHERE tenant_id=? AND run_no=?",tenant,run));
  }
  private void processRun(long tenant,String run,long after,List<RentalBillingSource.Scan> entries,String trigger){
    if(entries.stream().anyMatch(x->x.tenantId()!=tenant)){finishRun(tenant,run,after,0,0,0,"Tenant mismatch in source scan");return;}
    long next=after;int ok=0,failed=0;
    for(var entry:entries){
      try{sync(tenant,entry.rentalRef(),trigger);ok++;}
      catch(RuntimeException e){failed++;org.slf4j.LoggerFactory.getLogger(BillingService.class).warn("Billing sync pending: {}",entry.rentalRef());}
      next=entry.id();
    }
    finishRun(tenant,run,next,entries.size(),ok,failed,null);
  }
  public Map<String,Object> manualBatch(BillingController.Batch c){
    String run=startRun(c.tenantId(),"MANUAL_BATCH",c.operatorId(),c.afterId());
    try{processRun(c.tenantId(),run,c.afterId(),source.scan(c.afterId(),c.tenantId(),c.size()),"MANUAL_BATCH");}
    catch(RuntimeException e){finishRun(c.tenantId(),run,c.afterId(),0,0,0,"Rental billing scan unavailable");}
    var result=runDetail(c.tenantId(),run);result.put("hasMore",n(result,"scanned")==c.size());return result;
  }
  public List<Map<String,Object>> jobRuns(long tenant){return jdbc.queryForList("SELECT run_no AS runNo,trigger_type AS triggerType,operator_id AS operatorId,start_cursor AS startCursor,next_cursor AS nextCursor,scanned,succeeded,failed,status,last_error AS lastError,started_at AS startedAt,finished_at AS finishedAt FROM billing_job_run WHERE tenant_id=? ORDER BY id DESC LIMIT 200",tenant);}
  @Scheduled(fixedDelayString="${billing.scan-delay-ms:5000}")
  public synchronized void scan(){
    try{
      var page=source.scan(cursor);
      var groups=new LinkedHashMap<Long,List<RentalBillingSource.Scan>>();
      for(var entry:page)groups.computeIfAbsent(entry.tenantId(),key->new ArrayList<>()).add(entry);
      for(var group:groups.entrySet()){
        long tenant=group.getKey();String run=startRun(tenant,"SCHEDULED",0,cursor);
        processRun(tenant,run,cursor,group.getValue(),"SCHEDULED");
      }
      cursor=page.size()<50?0:page.get(page.size()-1).id();
    }catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(BillingService.class).warn("Rental billing scan unavailable: {}",e.getMessage());}
  }
  public List<Map<String,Object>> errors(long tenant){return jdbc.queryForList("SELECT rental_ref AS rentalRef,last_error AS lastError,updated_at AS updatedAt FROM billing_sync_error WHERE tenant_id=? ORDER BY updated_at DESC LIMIT 200",tenant);}
  private static final String BILL_VIEW="SELECT b.id,b.source_key AS sourceKey,b.fee_type AS feeType,b.fee_subtype AS feeSubtype,b.origin,b.quantity,b.unit_fen AS unitFen,b.amount_fen AS amountFen,b.period_start AS periodStart,b.period_end AS periodEnd,b.reason,b.operator_id AS operatorId,(COALESCE((SELECT SUM(a.amount_fen) FROM billing_allocation a WHERE a.tenant_id=b.tenant_id AND a.account_id=b.account_id AND a.bill_id=b.id),0)-COALESCE((SELECT SUM(ra.amount_fen) FROM billing_refund_allocation ra JOIN billing_refund_request rr ON rr.id=ra.request_id AND rr.tenant_id=ra.tenant_id JOIN billing_allocation al ON al.id=ra.allocation_id AND al.tenant_id=ra.tenant_id WHERE rr.status='SUCCEEDED' AND rr.account_id=b.account_id AND al.bill_id=b.id AND al.tenant_id=b.tenant_id),0)) AS paidFen,COALESCE((SELECT SUM(c.amount_fen) FROM billing_credit c WHERE c.tenant_id=b.tenant_id AND c.account_id=b.account_id AND c.bill_id=b.id),0) AS creditFen FROM billing_bill b WHERE b.tenant_id=? AND b.account_id=?";
  private List<Map<String,Object>> bills(long tenant,long account){
    var rows=jdbc.queryForList(BILL_VIEW+" ORDER BY b.id",tenant,account);
    for(var b:rows){
      long balance=n(b,"amountFen")-n(b,"paidFen")-n(b,"creditFen");
      if(balance<0)throw new IllegalStateException("Negative bill balance");
      b.put("outstandingFen",balance);
      b.put("status",balance==0?(n(b,"creditFen")>0?"CLEARED":"PAID"):n(b,"paidFen")+n(b,"creditFen")>0?"PARTIAL":"UNPAID");
      b.put("feeItemCode",b.get("feeSubtype"));b.put("feeItemName",NAMES.get((String)b.get("feeSubtype")));
    }
    return rows;
  }
  private Map<String,Object> statementLocked(Map<String,Object> a){
    long tenant=n(a,"tenant_id"),id=n(a,"id");var rows=bills(tenant,id);
    long rent=0,deposit=0,credit=0,paid=0,depositPaid=0,outstanding=0;
    for(var b:rows){
      if("DEPOSIT".equals(b.get("feeType"))){deposit=Math.addExact(deposit,n(b,"amountFen"));depositPaid=Math.addExact(depositPaid,n(b,"paidFen"));}
      else rent=Math.addExact(rent,n(b,"amountFen"));
      credit=Math.addExact(credit,n(b,"creditFen"));paid=Math.addExact(paid,n(b,"paidFen"));outstanding=Math.addExact(outstanding,n(b,"outstandingFen"));
    }
    long refunded=sum("SELECT COALESCE(SUM(amount_fen),0) FROM billing_refund WHERE tenant_id=? AND account_id=?",tenant,id);
    var result=new LinkedHashMap<String,Object>();
    result.put("rentalRef",a.get("rental_ref"));result.put("customerId",a.get("customer_id"));result.put("modelCode",a.get("model_code"));result.put("status",a.get("status"));result.put("rentalStatus",a.get("rental_status"));result.put("currency","CNY");result.put("startDate",a.get("start_date"));result.put("endDate",a.get("end_date"));result.put("terminatedDate",a.get("terminated_date"));result.put("asOfDate",a.get("as_of_date"));result.put("sourceRevision",a.get("source_revision"));result.put("catchupPending",a.get("catchup_pending"));result.put("tariffId",a.get("tariff_id"));result.put("tariff",Map.of("dailyFen",n(a,"daily_fen"),"overdueDailyFen",n(a,"overdue_daily_fen"),"depositFen",n(a,"deposit_fen"),"activationFen",n(a,"activation_fen")));
    result.put("revenueChargeFen",rent);result.put("netRevenueReceivableFen",rent-credit);result.put("revenuePaidFen",paid-depositPaid);result.put("revenueOutstandingFen",rent-credit-(paid-depositPaid));result.put("depositChargeFen",deposit);result.put("totalChargeFen",Math.addExact(rent,deposit));result.put("creditFen",credit);result.put("paidFen",paid);result.put("depositPaidFen",depositPaid);result.put("outstandingFen",outstanding);result.put("refundedFen",refunded);result.put("depositLiabilityFen",depositPaid-refunded);result.put("netReceivedFen",paid-refunded);result.put("settlementRef",a.get("settlement_ref"));
    result.put("bills",rows);
    result.put("payments",jdbc.queryForList("SELECT id,payment_ref AS paymentRef,target_bill_id AS targetBillId,origin,amount_fen AS amountFen,status,operator_id AS operatorId,created_at AS createdAt FROM billing_payment WHERE tenant_id=? AND account_id=? ORDER BY id",tenant,id));
    result.put("allocations",jdbc.queryForList("SELECT payment_id AS paymentId,bill_id AS billId,amount_fen AS amountFen FROM billing_allocation WHERE tenant_id=? AND account_id=? ORDER BY id",tenant,id));
    result.put("credits",jdbc.queryForList("SELECT id,bill_id AS billId,request_id AS requestId,fee_subtype AS feeSubtype,amount_fen AS amountFen,reason,operator_id AS operatorId FROM billing_credit WHERE tenant_id=? AND account_id=? ORDER BY id",tenant,id));
    result.put("generalRefunds",jdbc.queryForList("SELECT request_ref AS requestRef,amount_fen AS amountFen,status FROM billing_refund_request WHERE tenant_id=? AND account_id=? ORDER BY id",tenant,id));
    result.put("generalRefundedFen",sum("SELECT COALESCE(SUM(amount_fen),0) FROM billing_refund_request WHERE tenant_id=? AND account_id=? AND status='SUCCEEDED'",tenant,id));
    result.put("refunds",jdbc.queryForList("SELECT settlement_ref AS settlementRef,amount_fen AS amountFen,status,operator_id AS operatorId FROM billing_refund WHERE tenant_id=? AND account_id=?",tenant,id));
    return result;
  }
  public Map<String,Object> statement(long tenant,String ref){return tx.execute(s->statementLocked(lock(tenant,ref)));}
  public Map<String,Object> accounts(long tenant,int page,int size){
    if(tenant<=0||page<1||size<1||size>200)throw bad("Invalid paging");
    return Map.of("data",jdbc.queryForList("SELECT rental_ref AS rentalRef,customer_id AS customerId,model_code AS modelCode,status,rental_status AS rentalStatus,end_date AS endDate,as_of_date AS asOfDate,catchup_pending AS catchupPending FROM billing_account WHERE tenant_id=? ORDER BY id DESC LIMIT ? OFFSET ?",tenant,size,(long)(page-1)*size),"total",jdbc.queryForObject("SELECT COUNT(*) FROM billing_account WHERE tenant_id=?",Long.class,tenant),"page",page,"size",size);
  }
  public Map<String,Object> manualFee(String ref,BillingController.Fee c){
    if(!MANUAL.containsKey(c.feeSubtype())||c.amountFen()<=0)throw bad("Unsupported manual fee");
    return tx.execute(s->{
      var a=lock(c.tenantId(),ref);long id=n(a,"id");String key="MANUAL:"+c.requestId();
      if(jdbc.queryForList("SELECT id FROM billing_bill WHERE tenant_id=? AND account_id=? AND source_key=?",c.tenantId(),id,key).isEmpty())open(a);
      bill(c.tenantId(),id,key,MANUAL.get(c.feeSubtype()),c.feeSubtype(),"MANUAL",1,c.amountFen(),null,null,c.reason(),c.operatorId());
      return statementLocked(a);
    });
  }
  public Map<String,Object> credit(String ref,BillingController.Credit c){
    if(!Set.of("DISCOUNT","WAIVER").contains(c.feeSubtype())||c.amountFen()<=0)throw bad("Invalid credit");
    return tx.execute(s->{
      var a=lock(c.tenantId(),ref);long id=n(a,"id");
      var prior=jdbc.queryForList("SELECT * FROM billing_credit WHERE tenant_id=? AND account_id=? AND request_id=?",c.tenantId(),id,c.requestId());
      if(!prior.isEmpty()){
        var row=prior.get(0);if(!same(row,"bill_id",c.billId())||!same(row,"amount_fen",c.amountFen())||!same(row,"operator_id",c.operatorId())||!c.feeSubtype().equals(row.get("fee_subtype"))||!c.reason().equals(row.get("reason")))throw conflict("Credit replay differs");
        return statementLocked(a);
      }
      open(a);
      var b=one(bills(c.tenantId(),id).stream().filter(x->same(x,"id",c.billId())).toList());
      if("DEPOSIT".equals(b.get("feeType"))||c.amountFen()>n(b,"outstandingFen"))throw conflict("Credit exceeds eligible unpaid balance");
      jdbc.update("INSERT INTO billing_credit(tenant_id,account_id,bill_id,request_id,fee_subtype,amount_fen,reason,operator_id) VALUES(?,?,?,?,?,?,?,?)",c.tenantId(),id,c.billId(),c.requestId(),c.feeSubtype(),c.amountFen(),c.reason(),c.operatorId());
      return statementLocked(a);
    });
  }
  private List<Map<String,Object>> prior(BillingController.Payment c){return jdbc.queryForList("SELECT * FROM billing_payment WHERE tenant_id=? AND payment_ref=?",c.tenantId(),c.paymentRef());}
  private void paymentReplay(Map<String,Object> row,long id,Long target,String origin,BillingController.Payment c){
    if(!same(row,"account_id",id)||!same(row,"target_bill_id",target)||!same(row,"amount_fen",c.amountFen())||!same(row,"operator_id",c.operatorId())||!origin.equals(row.get("origin"))||!c.status().equals(row.get("status")))throw conflict("Payment replay differs");
  }
  public Map<String,Object> orderPayment(String ref,BillingController.Payment c){
    if(!Set.of("SUCCESS","FAILED").contains(c.status())||c.amountFen()<=0)throw bad("Invalid simulated payment");
    if(prior(c).isEmpty()&&"NOT_BILLABLE".equals(sync(c.tenantId(),ref,"ORDER_PAYMENT").get("status")))throw conflict("Rental activation not confirmed");
    return payment(ref,null,"ORDER_PAYMENT",c);
  }
  public Map<String,Object> payment(String ref,Long target,String origin,BillingController.Payment c){
    if(!Set.of("SUCCESS","FAILED").contains(c.status())||c.amountFen()<=0)throw bad("Invalid simulated payment");
    return tx.execute(s->{
      var a=lock(c.tenantId(),ref);long id=n(a,"id");
      var prior=prior(c);if(!prior.isEmpty()){paymentReplay(prior.get(0),id,target,origin,c);return statementLocked(a);}
      open(a);
      if("ORDER_PAYMENT".equals(origin)&&pending(a))throw conflict("Billing catch-up incomplete");
      var selected=bills(c.tenantId(),id).stream().filter(b->target==null||same(b,"id",target)).toList();
      if(target!=null&&selected.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Bill not found");
      long outstanding=0;for(var b:selected)outstanding=Math.addExact(outstanding,n(b,"outstandingFen"));
      if("SUCCESS".equals(c.status())&&c.amountFen()>outstanding)throw conflict("Overpayment");
      try{jdbc.update("INSERT INTO billing_payment(tenant_id,account_id,payment_ref,target_bill_id,origin,amount_fen,status,operator_id) VALUES(?,?,?,?,?,?,?,?)",c.tenantId(),id,c.paymentRef(),target,origin,c.amountFen(),c.status(),c.operatorId());}
      catch(DuplicateKeyException e){throw conflict("Payment reference already used");}
      long paymentId=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
      if("SUCCESS".equals(c.status())){
        long remaining=c.amountFen();
        for(var b:selected){
          long allocated=Math.min(remaining,n(b,"outstandingFen"));if(allocated==0)continue;
          jdbc.update("INSERT INTO billing_allocation(tenant_id,account_id,payment_id,bill_id,amount_fen) VALUES(?,?,?,?,?)",c.tenantId(),id,paymentId,n(b,"id"),allocated);
          remaining-=allocated;if(remaining==0)break;
        }
        if(remaining!=0)throw new IllegalStateException("Allocation mismatch");
      }
      return statementLocked(a);
    });
  }
  public Map<String,Object> settle(String ref,BillingController.Settle c){
    // An already settled request can replay without requiring the rental dependency.
    var old=jdbc.queryForList("SELECT status FROM billing_account WHERE tenant_id=? AND rental_ref=?",c.tenantId(),ref);
    if(old.isEmpty()||!"SETTLED".equals(old.get(0).get("status")))sync(c.tenantId(),ref,"MANUAL_SYNC");
    return tx.execute(s->{
      var a=lock(c.tenantId(),ref);long id=n(a,"id");
      if("SETTLED".equals(a.get("status"))){
        if(!c.settlementRef().equals(a.get("settlement_ref"))||!same(a,"settled_by",c.operatorId()))throw conflict("Settlement replay differs");
        return statementLocked(a);
      }
      if(!"TERMINATED".equals(a.get("rental_status"))||pending(a))throw conflict("Rental not fully terminated/billed");
      var statement=statementLocked(a);
      if(n(statement,"outstandingFen")!=0)throw conflict("Unpaid bills remain");
      if(sum("SELECT COUNT(*) FROM billing_refund_request WHERE tenant_id=? AND account_id=? AND status IN ('REQUESTED','APPROVED')",c.tenantId(),id)>0)throw conflict("Pending refund requests remain");
      long deposit=n(statement,"depositPaidFen");
      if(deposit>0)jdbc.update("INSERT INTO billing_refund(tenant_id,account_id,settlement_ref,amount_fen,operator_id) VALUES(?,?,?,?,?)",c.tenantId(),id,c.settlementRef(),deposit,c.operatorId());
      jdbc.update("UPDATE billing_account SET status='SETTLED',settlement_ref=?,settled_by=?,settled_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",c.settlementRef(),c.operatorId(),c.tenantId(),id);
      return statementLocked(lock(c.tenantId(),ref));
    });
  }
}
