package me.coderman.batteryams.billing.api;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/billing/finance")
public class FinanceReconciliationController {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final FinanceQueryController queries;
  public FinanceReconciliationController(JdbcTemplate jdbc,TransactionTemplate tx,FinanceQueryController queries){this.jdbc=jdbc;this.tx=tx;this.queries=queries;}
  public record Run(@NotNull @Positive Long tenantId,@NotNull LocalDate businessDate){}
  public record Resolve(@NotNull @Positive Long tenantId,@NotNull @Positive Long operatorId,@NotBlank @Size(max=500) String resolution){}
  @PostMapping("/reconciliation-runs")
  public Map<String,Object> run(@Valid @RequestBody Run c){
    if(c.businessDate().isAfter(LocalDate.now(ZoneOffset.UTC)))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Future reconciliation date");
    return tx.execute(s->{
      int page=1,scanned=0,differences=0;
      while(true){
        var result=queries.reconcile(c.tenantId(),c.businessDate(),page,200);
        @SuppressWarnings("unchecked") var rows=(List<Map<String,Object>>)result.get("data");
        for(var r:rows){
          scanned++;
          if("MATCHED".equals(r.get("status"))){
            jdbc.update("UPDATE billing_reconciliation_difference SET status='MATCHED',resolution=NULL,resolved_by=NULL,resolved_at=NULL,internal_fen=?,channel_fen=?,difference_type='MATCHED' WHERE tenant_id=? AND business_date=? AND direction=? AND business_ref=? AND status<>'MATCHED'",r.get("internalFen"),r.get("channelFen"),c.tenantId(),c.businessDate(),r.get("direction"),r.get("businessRef"));
            continue;
          }
          differences++;
          jdbc.update("""
            INSERT INTO billing_reconciliation_difference(tenant_id,business_date,direction,business_ref,internal_fen,channel_fen,difference_type)
            VALUES(?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE
            status=IF((internal_fen <=> VALUES(internal_fen)) AND (channel_fen <=> VALUES(channel_fen)) AND difference_type=VALUES(difference_type),status,'OPEN'),
            resolution=IF(status='OPEN',NULL,resolution),resolved_by=IF(status='OPEN',NULL,resolved_by),
            resolved_at=IF(status='OPEN',NULL,resolved_at),
            internal_fen=VALUES(internal_fen),channel_fen=VALUES(channel_fen),difference_type=VALUES(difference_type)
            """,c.tenantId(),c.businessDate(),r.get("direction"),r.get("businessRef"),r.get("internalFen"),r.get("channelFen"),r.get("status"));
        }
        if(rows.size()<200)break;
        page++;
      }
      return Map.of("data",Map.of("scanned",scanned,"differences",differences,"businessDate",c.businessDate()));
    });
  }
  @GetMapping("/differences")
  public Map<String,Object> differences(@RequestParam long tenantId,@RequestParam LocalDate businessDate,
      @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){
    if(tenantId<=0||page<1||size<1||size>200)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid pagination");
    String where=" FROM billing_reconciliation_difference WHERE tenant_id=? AND business_date=?";
    return Map.of("data",jdbc.queryForList("SELECT *"+where+" ORDER BY id LIMIT ? OFFSET ?",tenantId,businessDate,size,(long)(page-1)*size),
      "total",jdbc.queryForObject("SELECT COUNT(*)"+where,Long.class,tenantId,businessDate),"page",page,"size",size);
  }
  @PostMapping("/differences/{id}/resolve")
  public Map<String,Object> resolve(@PathVariable long id,@Valid @RequestBody Resolve c){
    return tx.execute(s->{
      var rows=jdbc.queryForList("SELECT * FROM billing_reconciliation_difference WHERE tenant_id=? AND id=? FOR UPDATE",c.tenantId(),id);
      if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Difference not found");
      var r=rows.get(0);
      if("RESOLVED".equals(r.get("status"))&&c.resolution().equals(r.get("resolution"))&&c.operatorId().equals(((Number)r.get("resolved_by")).longValue()))return Map.of("data",r);
      if(!"OPEN".equals(r.get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Difference is not open");
      jdbc.update("UPDATE billing_reconciliation_difference SET status='RESOLVED',resolution=?,resolved_by=?,resolved_at=UTC_TIMESTAMP(3) WHERE tenant_id=? AND id=?",c.resolution(),c.operatorId(),c.tenantId(),id);
      return Map.of("data",jdbc.queryForMap("SELECT * FROM billing_reconciliation_difference WHERE tenant_id=? AND id=?",c.tenantId(),id));
    });
  }
  @Scheduled(cron="${billing.reconciliation-cron:0 15 1 * * *}",zone="UTC")
  public void daily(){
    var date=LocalDate.now(ZoneOffset.UTC).minusDays(1);
    var tenants=jdbc.queryForList("SELECT tenant_id FROM billing_payment WHERE created_at>=? AND created_at<? UNION SELECT tenant_id FROM billing_channel_record WHERE business_date=? UNION SELECT tenant_id FROM billing_refund WHERE created_at>=? AND created_at<? UNION SELECT tenant_id FROM billing_refund_request WHERE executed_at>=? AND executed_at<?",Long.class,date,date.plusDays(1),date,date,date.plusDays(1),date,date.plusDays(1));
    for(Long tenant:tenants)try{run(new Run(tenant,date));}catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(getClass()).error("Reconciliation failed for tenant {} date {}",tenant,date,e);}
  }
}
