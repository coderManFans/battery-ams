package me.coderman.batteryams.billing.api;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/billing/finance")
public class FinanceCommandController {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  public FinanceCommandController(JdbcTemplate jdbc, TransactionTemplate tx){this.jdbc=jdbc;this.tx=tx;}
  public record Refund(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String rentalRef,
    @NotBlank @Size(max=64) String paymentRef,@NotBlank @Size(max=64) String requestRef,
    @NotNull @Positive @Max(100000000000000L) Long amountFen,@NotBlank @Size(max=500) String reason,@NotNull @Positive Long operatorId){}
  public record Review(@NotNull @Positive Long tenantId,@NotNull @Positive Long operatorId,@NotNull Boolean approve){}
  public record Execute(@NotNull @Positive Long tenantId,@NotNull @Positive Long operatorId){}
  public record Channel(@NotNull @Positive Long tenantId,@NotBlank @Size(max=32) String channelCode,
    @NotBlank @Size(max=64) String externalRef,@NotBlank @Size(max=64) String businessRef,
    @NotBlank @Pattern(regexp="RECEIPT|REFUND") String direction,@NotNull @Positive @Max(100000000000000L) Long amountFen,
    @NotNull LocalDate businessDate,@NotNull @Positive Long operatorId){}
  private ResponseStatusException conflict(String msg){return new ResponseStatusException(HttpStatus.CONFLICT,msg);}
  private Map<String,Object> one(List<Map<String,Object>> rows){if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Finance record not found");return rows.get(0);}
  private long n(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
  private Map<String,Object> account(long tenant,long id){return one(jdbc.queryForList("SELECT * FROM billing_account WHERE tenant_id=? AND id=? FOR UPDATE",tenant,id));}
  private Map<String,Object> request(long tenant,String ref){return one(jdbc.queryForList("SELECT * FROM billing_refund_request WHERE tenant_id=? AND request_ref=?",tenant,ref));}
  private Map<String,Object> lockedRequest(long tenant,String ref){var r=request(tenant,ref);account(tenant,n(r,"account_id"));return one(jdbc.queryForList("SELECT * FROM billing_refund_request WHERE tenant_id=? AND request_ref=? FOR UPDATE",tenant,ref));}
  @PostMapping("/refunds")
  public Map<String,Object> refund(@Valid @RequestBody Refund c){
    return tx.execute(s->{
      var a=one(jdbc.queryForList("SELECT * FROM billing_account WHERE tenant_id=? AND rental_ref=? FOR UPDATE",c.tenantId(),c.rentalRef()));
      long aid=n(a,"id");
      var p=one(jdbc.queryForList("SELECT * FROM billing_payment WHERE tenant_id=? AND account_id=? AND payment_ref=? FOR UPDATE",c.tenantId(),aid,c.paymentRef()));
      long pid=n(p,"id");
      var prior=jdbc.queryForList("SELECT * FROM billing_refund_request WHERE tenant_id=? AND request_ref=?",c.tenantId(),c.requestRef());
      if(!prior.isEmpty()){
        var r=prior.get(0);
        if(n(r,"account_id")!=aid||n(r,"payment_id")!=pid||n(r,"amount_fen")!=c.amountFen()||n(r,"requested_by")!=c.operatorId()||!c.reason().equals(r.get("reason")))throw conflict("Refund replay differs");
        return Map.of("data",r);
      }
      if(!"OPEN".equals(a.get("status"))||!"SUCCESS".equals(p.get("status")))throw conflict("Payment not refundable");
      // Deposit refunds remain exclusively owned by existing settlement.
      var allocations=jdbc.queryForList("""
        SELECT al.id,al.amount_fen-COALESCE((SELECT SUM(ra.amount_fen)
        FROM billing_refund_allocation ra JOIN billing_refund_request rr ON rr.id=ra.request_id AND rr.tenant_id=ra.tenant_id
        WHERE ra.tenant_id=al.tenant_id AND ra.allocation_id=al.id AND rr.status IN ('REQUESTED','APPROVED','SUCCEEDED')),0) AS available
        FROM billing_allocation al JOIN billing_bill b ON b.id=al.bill_id AND b.tenant_id=al.tenant_id AND b.account_id=al.account_id
        WHERE al.tenant_id=? AND al.account_id=? AND al.payment_id=? AND b.fee_type<>'DEPOSIT' ORDER BY al.id
        """,c.tenantId(),aid,pid);
      long available=0;for(var al:allocations)available=Math.addExact(available,n(al,"available"));
      if(c.amountFen()>available)throw conflict("Refund exceeds available non-deposit payment");
      jdbc.update("INSERT INTO billing_refund_request(tenant_id,account_id,payment_id,request_ref,amount_fen,reason,requested_by) VALUES(?,?,?,?,?,?,?)",c.tenantId(),aid,pid,c.requestRef(),c.amountFen(),c.reason(),c.operatorId());
      var r=request(c.tenantId(),c.requestRef());long left=c.amountFen();
      for(var al:allocations){long take=Math.min(left,n(al,"available"));if(take<=0)continue;
        jdbc.update("INSERT INTO billing_refund_allocation(tenant_id,request_id,allocation_id,amount_fen) VALUES(?,?,?,?)",c.tenantId(),n(r,"id"),n(al,"id"),take);
        left-=take;if(left==0)break;
      }
      if(left!=0)throw new IllegalStateException("Refund allocation mismatch");
      return Map.of("data",r);
    });
  }
  @PostMapping("/refunds/{ref}/review")
  public Map<String,Object> review(@PathVariable String ref,@Valid @RequestBody Review c){
    return tx.execute(s->{
      var r=lockedRequest(c.tenantId(),ref);String next=c.approve()?"APPROVED":"REJECTED";
      if(next.equals(r.get("status"))&&r.get("reviewed_by")!=null&&n(r,"reviewed_by")==c.operatorId())return Map.of("data",r);
      if(!"REQUESTED".equals(r.get("status"))||n(r,"requested_by")==c.operatorId())throw conflict("Independent review required");
      jdbc.update("UPDATE billing_refund_request SET status=?,reviewed_by=? WHERE tenant_id=? AND id=?",next,c.operatorId(),c.tenantId(),n(r,"id"));
      return Map.of("data",request(c.tenantId(),ref));
    });
  }
  @PostMapping("/refunds/{ref}/execute")
  public Map<String,Object> execute(@PathVariable String ref,@Valid @RequestBody Execute c){
    return tx.execute(s->{
      var r=lockedRequest(c.tenantId(),ref);
      if("SUCCEEDED".equals(r.get("status")))return Map.of("data",r);
      if(!"APPROVED".equals(r.get("status"))||!"OPEN".equals(account(c.tenantId(),n(r,"account_id")).get("status")))throw conflict("Refund not executable");
      jdbc.update("UPDATE billing_refund_request SET status='SUCCEEDED',executed_by=?,executed_at=UTC_TIMESTAMP(3) WHERE tenant_id=? AND id=?",c.operatorId(),c.tenantId(),n(r,"id"));
      return Map.of("data",request(c.tenantId(),ref));
    });
  }
  @PostMapping("/channel-records")
  public Map<String,Object> channel(@Valid @RequestBody Channel c){
    return tx.execute(s->{
      jdbc.update("INSERT INTO billing_channel_record(tenant_id,channel_code,external_ref,business_ref,direction,amount_fen,business_date,operator_id) VALUES(?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE id=id",c.tenantId(),c.channelCode(),c.externalRef(),c.businessRef(),c.direction(),c.amountFen(),c.businessDate(),c.operatorId());
      var r=one(jdbc.queryForList("SELECT * FROM billing_channel_record WHERE tenant_id=? AND channel_code=? AND external_ref=? FOR UPDATE",c.tenantId(),c.channelCode(),c.externalRef()));
      if(!c.businessRef().equals(r.get("business_ref"))||!c.direction().equals(r.get("direction"))||n(r,"amount_fen")!=c.amountFen()||!c.businessDate().toString().equals(r.get("business_date").toString())||n(r,"operator_id")!=c.operatorId())throw conflict("Channel record replay differs");
      return Map.of("data",r);
    });
  }
  @GetMapping("/refunds")
  public Map<String,Object> refunds(@RequestParam long tenantId){
    if(tenantId<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid tenant");
    return Map.of("data",jdbc.queryForList("SELECT * FROM billing_refund_request WHERE tenant_id=? ORDER BY id DESC LIMIT 200",tenantId));
  }
}
