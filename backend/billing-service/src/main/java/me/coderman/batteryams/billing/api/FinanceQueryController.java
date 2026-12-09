package me.coderman.batteryams.billing.api;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/billing/finance")
public class FinanceQueryController {
  private final JdbcTemplate jdbc;
  public FinanceQueryController(JdbcTemplate jdbc){this.jdbc=jdbc;}
  private void validate(long tenantId,int page,int size){
    if(tenantId<=0||page<1||size<1||size>200)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid tenant or pagination");
  }
  @GetMapping("/arrears")
  public Map<String,Object> arrears(@RequestParam long tenantId,
      @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){
    validate(tenantId,page,size);
    String query="""
      SELECT b.id AS billId,a.rental_ref AS rentalRef,a.customer_id AS customerId,
        b.fee_subtype AS feeSubtype,b.amount_fen AS amountFen,
        DATE_ADD(DATE(b.created_at), INTERVAL 7 DAY) AS dueDate,
        b.amount_fen
        - COALESCE((SELECT SUM(p.amount_fen) FROM billing_allocation p
          WHERE p.tenant_id=b.tenant_id AND p.account_id=b.account_id AND p.bill_id=b.id),0)
        - COALESCE((SELECT SUM(c.amount_fen) FROM billing_credit c
          WHERE c.tenant_id=b.tenant_id AND c.account_id=b.account_id AND c.bill_id=b.id),0)
        + COALESCE((SELECT SUM(ra.amount_fen) FROM billing_refund_allocation ra
          JOIN billing_refund_request rr ON rr.id=ra.request_id AND rr.tenant_id=ra.tenant_id
          JOIN billing_allocation al ON al.id=ra.allocation_id AND al.tenant_id=ra.tenant_id
          WHERE rr.status='SUCCEEDED' AND al.tenant_id=b.tenant_id AND al.account_id=b.account_id AND al.bill_id=b.id),0)
        AS outstandingFen
      FROM billing_bill b JOIN billing_account a ON a.id=b.account_id AND a.tenant_id=b.tenant_id
      WHERE b.tenant_id=? AND a.status='OPEN'
        AND DATE_ADD(DATE(b.created_at), INTERVAL 7 DAY)<UTC_DATE()
      """;
    String filtered="SELECT * FROM ("+query+") q WHERE outstandingFen>0";
    return Map.of("data",jdbc.queryForList(filtered+" ORDER BY dueDate,billId LIMIT ? OFFSET ?",tenantId,size,(long)(page-1)*size),
      "total",jdbc.queryForObject("SELECT COUNT(*) FROM ("+filtered+") t",Long.class,tenantId),
      "page",page,"size",size);
  }
  @GetMapping("/receipt-ledger")
  public Map<String,Object> receipts(@RequestParam long tenantId,
      @RequestParam LocalDate businessDate,
      @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){
    validate(tenantId,page,size);
    String filter=" FROM billing_payment p JOIN billing_account a ON a.id=p.account_id AND a.tenant_id=p.tenant_id WHERE p.tenant_id=? AND p.status='SUCCESS' AND p.created_at>=? AND p.created_at<?";
    return Map.of("data",jdbc.queryForList("SELECT p.id,p.payment_ref AS paymentRef,a.rental_ref AS rentalRef,p.amount_fen AS amountFen,p.created_at AS createdAt"+filter+" ORDER BY p.id LIMIT ? OFFSET ?",tenantId,businessDate,businessDate.plusDays(1),size,(long)(page-1)*size),
      "total",jdbc.queryForObject("SELECT COUNT(*)"+filter,Long.class,tenantId,businessDate,businessDate.plusDays(1)),
      "page",page,"size",size);
  }

  @GetMapping("/reconciliation")
  public Map<String,Object> reconcile(@RequestParam long tenantId,@RequestParam LocalDate businessDate,
      @RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){
    validate(tenantId,page,size);
    String query="""
      WITH internal_records AS (
        SELECT 'RECEIPT' direction,payment_ref business_ref,amount_fen FROM billing_payment
        WHERE tenant_id=? AND status='SUCCESS' AND created_at>=? AND created_at<?
        UNION ALL
        SELECT 'REFUND',request_ref,amount_fen FROM billing_refund_request
        WHERE tenant_id=? AND status='SUCCEEDED' AND executed_at>=? AND executed_at<?
        UNION ALL
        SELECT 'REFUND',settlement_ref,amount_fen FROM billing_refund
        WHERE tenant_id=? AND created_at>=? AND created_at<?
      ), internal_group AS (
        SELECT direction,business_ref,SUM(amount_fen) amount_fen,COUNT(*) n FROM internal_records GROUP BY direction,business_ref
      ), channel_group AS (
        SELECT direction,business_ref,SUM(amount_fen) amount_fen,COUNT(*) n FROM billing_channel_record
        WHERE tenant_id=? AND business_date=? GROUP BY direction,business_ref
      ), all_keys AS (
        SELECT direction,business_ref FROM internal_group UNION SELECT direction,business_ref FROM channel_group
      )
      SELECT k.direction,k.business_ref AS businessRef,i.amount_fen AS internalFen,c.amount_fen AS channelFen,
        CASE WHEN COALESCE(i.n,0)>1 OR COALESCE(c.n,0)>1 THEN 'DUPLICATE'
        WHEN i.n IS NULL THEN 'CHANNEL_ONLY' WHEN c.n IS NULL THEN 'INTERNAL_ONLY'
        WHEN i.amount_fen<>c.amount_fen THEN 'AMOUNT_MISMATCH' ELSE 'MATCHED' END AS status
      FROM all_keys k LEFT JOIN internal_group i ON i.direction=k.direction AND i.business_ref=k.business_ref
      LEFT JOIN channel_group c ON c.direction=k.direction AND c.business_ref=k.business_ref
      """;
    var next=businessDate.plusDays(1);
    Object[] args={tenantId,businessDate,next,tenantId,businessDate,next,tenantId,businessDate,next,tenantId,businessDate};
    var paged=Arrays.copyOf(args,args.length+2);paged[args.length]=size;paged[args.length+1]=(long)(page-1)*size;
    return Map.of("data",jdbc.queryForList(query+" ORDER BY k.direction,k.business_ref LIMIT ? OFFSET ?",paged),
      "total",jdbc.queryForObject("SELECT COUNT(*) FROM ("+query+") q",Long.class,args),"page",page,"size",size);
  }
}
