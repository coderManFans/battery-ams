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
}
