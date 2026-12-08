package me.coderman.batteryams.rental.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Service;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.web.client.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import com.fasterxml.jackson.databind.JsonNode;
import java.time.*;
import java.util.*;

@RestController
@RequestMapping("/api/v1/rentals")
public class RentalController {
  private final RentalWorkflow workflow;
  public RentalController(RentalWorkflow workflow){this.workflow=workflow;}

  public record Create(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String requestId,@NotNull @Positive Long batteryId,
    @NotNull @Positive Long customerId,@NotNull @Min(1) @Max(3650) Integer days,@NotNull @Positive Long operatorId){}
  public record Renew(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String requestId,@NotNull @Min(1) @Max(3650) Integer days,@NotNull @Positive Long operatorId){}
  public record Terminate(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String requestId,@NotNull @Positive Long warehouseId,@NotNull @Positive Long locationId,@NotNull @Positive Long operatorId){}
  public record Retry(@NotNull @Positive Long tenantId){}

  @PostMapping public ResponseEntity<Map<String,Object>> create(@Valid @RequestBody Create r){return response(workflow.create(r),201);}
  @PostMapping("/{ref}/renewals") public Map<String,Object> renew(@PathVariable String ref,@Valid @RequestBody Renew r){return Map.of("data",workflow.renew(ref,r));}
  @PostMapping("/{ref}/terminate") public ResponseEntity<Map<String,Object>> terminate(@PathVariable String ref,@Valid @RequestBody Terminate r){return response(workflow.terminate(ref,r),200);}
  @PostMapping("/{ref}/retry") public ResponseEntity<Map<String,Object>> retry(@PathVariable String ref,@Valid @RequestBody Retry r){return response(workflow.advance(r.tenantId(),ref),200);}
  @GetMapping("/billing-scan") public Map<String,Object> billingScan(@RequestParam(defaultValue="0") long afterId,@RequestParam(defaultValue="50") int size,@RequestParam(required=false) Long tenantId){return Map.of("data",workflow.billingScan(afterId,size,tenantId));}
  @GetMapping("/{ref}/billing-snapshot") public Map<String,Object> billingSnapshot(@PathVariable String ref,@RequestParam long tenantId){return Map.of("data",workflow.billingSnapshot(tenantId,ref));}
  @GetMapping("/{ref}") public Map<String,Object> detail(@PathVariable String ref,@RequestParam long tenantId){return Map.of("data",workflow.detail(tenantId,ref));}
  @GetMapping public Map<String,Object> list(@RequestParam long tenantId,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return workflow.list(tenantId,page,size);}
  private ResponseEntity<Map<String,Object>> response(Map<String,Object> row,int ok){
    return ResponseEntity.status(Set.of("ACTIVATING","RETURNING").contains(row.get("status"))?202:ok).body(Map.of("data",row));
  }
}

@Service
class RentalWorkflow {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final RestClient asset,warehouse;
  RentalWorkflow(JdbcTemplate jdbc,TransactionTemplate tx,@Value("${rental.asset-url}") String assetUrl,@Value("${rental.warehouse-url}") String warehouseUrl){
    this.jdbc=jdbc;this.tx=tx;this.asset=client(assetUrl);this.warehouse=client(warehouseUrl);
  }
  private static RestClient client(String url){
    var f=new SimpleClientHttpRequestFactory();f.setConnectTimeout(2000);f.setReadTimeout(4000);
    return RestClient.builder().baseUrl(url).requestFactory(f).build();
  }
  private static final String VIEW="SELECT rental_ref AS rentalRef,tenant_id AS tenantId,battery_id AS batteryId,battery_code AS batteryCode,model_code AS modelCode,customer_id AS customerId,status,start_date AS startDate,end_date AS endDate,return_order_no AS returnOrderNo,terminated_date AS terminatedDate,last_error AS lastError FROM rental_order";
  private ResponseStatusException conflict(String msg){return new ResponseStatusException(HttpStatus.CONFLICT,msg);}
  private ResponseStatusException missing(){return new ResponseStatusException(HttpStatus.NOT_FOUND,"Rental not found");}
  private long num(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
  private boolean same(Map<String,Object> row,String key,long value){return row.get(key) instanceof Number n && n.longValue()==value;}
  private Map<String,Object> one(List<Map<String,Object>> rows){if(rows.isEmpty())throw missing();return rows.get(0);}
  private Map<String,Object> lock(long tenant,String ref){return one(jdbc.queryForList("SELECT * FROM rental_order WHERE tenant_id=? AND rental_ref=? FOR UPDATE",tenant,ref));}
  Map<String,Object> detail(long tenant,String ref){return one(jdbc.queryForList(VIEW+" WHERE tenant_id=? AND rental_ref=?",tenant,ref));}
  Map<String,Object> list(long tenant,int page,int size){
    if(tenant<=0||page<1||size<1||size>200)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid paging");
    return Map.of("data",jdbc.queryForList(VIEW+" WHERE tenant_id=? ORDER BY id DESC LIMIT ? OFFSET ?",tenant,size,(long)(page-1)*size),"page",page,"size",size,"total",jdbc.queryForObject("SELECT COUNT(*) FROM rental_order WHERE tenant_id=?",Long.class,tenant));
  }
  List<Map<String,Object>> billingScan(long afterId,int size){return billingScan(afterId,size,null);}
  List<Map<String,Object>> billingScan(long afterId,int size,Long tenant){
    if(afterId<0||size<1||size>200||tenant!=null&&tenant<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid scan cursor");
    String base="SELECT id,tenant_id AS tenantId,rental_ref AS rentalRef FROM rental_order WHERE id>? AND status IN ('ACTIVE','RETURNING','TERMINATED')";
    return tenant==null?jdbc.queryForList(base+" ORDER BY id LIMIT ?",afterId,size):jdbc.queryForList(base+" AND tenant_id=? ORDER BY id LIMIT ?",afterId,tenant,size);
  }
  Map<String,Object> billingSnapshot(long tenant,String ref){
    return tx.execute(s->{
      var row=lock(tenant,ref);
      var result=new LinkedHashMap<String,Object>();
      result.put("tenantId",tenant);result.put("rentalRef",ref);result.put("customerId",row.get("customer_id"));
      result.put("modelCode",row.get("model_code"));result.put("status",row.get("status"));
      result.put("startDate",row.get("start_date"));result.put("endDate",row.get("end_date"));
      result.put("initialDays",row.get("initial_days"));result.put("revision",row.get("billing_revision"));
      result.put("terminatedDate",row.get("terminated_date"));result.put("asOfDate",LocalDate.now(ZoneOffset.UTC));
      result.put("renewals",jdbc.queryForList("SELECT request_id AS requestId,days,previous_end_date AS previousEndDate,new_end_date AS newEndDate FROM rental_renewal WHERE tenant_id=? AND rental_ref=? ORDER BY id",tenant,ref));
      return result;
    });
  }
  private JsonNode data(JsonNode response){
    if(response==null||!response.path("data").isObject())throw new IllegalStateException("Invalid participant response");
    return response.path("data");
  }
  private JsonNode read(RestClient c,String url,Object... vars){return data(c.get().uri(url,vars).retrieve().body(JsonNode.class));}
  private JsonNode post(RestClient c,String url,Object body){return data(c.post().uri(url).body(body).retrieve().body(JsonNode.class));}
  private void preflight(Runnable r){
    try{r.run();}
    catch(HttpClientErrorException e){throw new ResponseStatusException(HttpStatus.CONFLICT,"Participant rejected eligibility",e);}
    catch(RestClientException|IllegalStateException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Participant unavailable",e);}
  }
  private List<Map<String,Object>> byRequest(RentalController.Create r){return jdbc.queryForList("SELECT * FROM rental_order WHERE tenant_id=? AND request_id=?",r.tenantId(),r.requestId());}
  private String replay(RentalController.Create r,Map<String,Object> row){
    if(!same(row,"battery_id",r.batteryId())||!same(row,"customer_id",r.customerId())||!same(row,"initial_days",r.days())||!same(row,"operator_id",r.operatorId()))throw conflict("Create replay parameters differ");
    return (String)row.get("rental_ref");
  }
  Map<String,Object> create(RentalController.Create r){
    var existing=byRequest(r);if(!existing.isEmpty())return advance(r.tenantId(),replay(r,existing.get(0)));
    if(jdbc.queryForObject("SELECT COUNT(*) FROM rental_order WHERE tenant_id=? AND active_battery_id=?",Integer.class,r.tenantId(),r.batteryId())>0)throw conflict("Battery already rented");
    String[] identity=new String[2];
    preflight(()->{
      var a=read(asset,"/api/v1/assets/{id}?tenantId={tenant}",r.batteryId(),r.tenantId());
      var w=read(warehouse,"/api/v1/warehouses/rental-eligibility?tenantId={tenant}&batteryId={id}",r.tenantId(),r.batteryId());
      if(!"AVAILABLE".equals(a.path("status").asText())||!a.path("locationId").isNull()||!a.path("locationType").isNull()||!a.path("rentalRef").isNull()||!"DISPATCHED".equals(w.path("status").asText())||!w.path("rentalRef").isNull()||!a.path("batteryCode").asText().equals(w.path("batteryCode").asText())||!a.path("modelCode").asText().equals(w.path("modelCode").asText()))throw conflict("Battery is not eligible for rental");
      identity[0]=a.path("batteryCode").asText();identity[1]=a.path("modelCode").asText();
    });
    String ref=UUID.randomUUID().toString();LocalDate start=LocalDate.now(ZoneOffset.UTC);
    try{jdbc.update("INSERT INTO rental_order(tenant_id,rental_ref,request_id,battery_id,active_battery_id,battery_code,model_code,customer_id,initial_days,operator_id,status,start_date,end_date) VALUES(?,?,?,?,?,?,?,?,?,?,'ACTIVATING',?,?)",
      r.tenantId(),ref,r.requestId(),r.batteryId(),r.batteryId(),identity[0],identity[1],r.customerId(),r.days(),r.operatorId(),start,start.plusDays(r.days()));}
    catch(DuplicateKeyException e){existing=byRequest(r);if(existing.isEmpty())throw conflict("Battery already rented");ref=replay(r,existing.get(0));}
    return advance(r.tenantId(),ref);
  }
  Map<String,Object> renew(String ref,RentalController.Renew r){
    tx.executeWithoutResult(s->{
      var row=lock(r.tenantId(),ref);
      var prior=jdbc.queryForList("SELECT days,operator_id FROM rental_renewal WHERE tenant_id=? AND rental_ref=? AND request_id=?",r.tenantId(),ref,r.requestId());
      if(!prior.isEmpty()){if(!same(prior.get(0),"days",r.days())||!same(prior.get(0),"operator_id",r.operatorId()))throw conflict("Renewal replay parameters differ");return;}
      if(!"ACTIVE".equals(row.get("status")))throw conflict("Rental not active");
      LocalDate before=((java.sql.Date)row.get("end_date")).toLocalDate(),after=before.plusDays(r.days());
      if(LocalDate.now(ZoneOffset.UTC).isAfter(before))throw conflict("Expired rental cannot renew; overdue days must not overlap renewal");
      jdbc.update("INSERT INTO rental_renewal(tenant_id,rental_ref,request_id,days,operator_id,previous_end_date,new_end_date) VALUES(?,?,?,?,?,?,?)",r.tenantId(),ref,r.requestId(),r.days(),r.operatorId(),before,after);
      jdbc.update("UPDATE rental_order SET end_date=?,billing_revision=billing_revision+1 WHERE tenant_id=? AND rental_ref=?",after,r.tenantId(),ref);
    });
    return detail(r.tenantId(),ref);
  }
  Map<String,Object> terminate(String ref,RentalController.Terminate r){
    tx.executeWithoutResult(s->{
      var row=lock(r.tenantId(),ref);
      if(row.get("terminate_request_id")!=null){
        if(!r.requestId().equals(row.get("terminate_request_id"))||!same(row,"return_warehouse_id",r.warehouseId())||!same(row,"return_location_id",r.locationId())||!same(row,"return_operator_id",r.operatorId()))throw conflict("Termination replay parameters differ");
        return;
      }
      if(!"ACTIVE".equals(row.get("status")))throw conflict("Rental not active");
      preflight(()->read(warehouse,"/api/v1/warehouses/rental-destination?tenantId={t}&warehouseId={w}&locationId={l}",r.tenantId(),r.warehouseId(),r.locationId()));
      jdbc.update("UPDATE rental_order SET status='RETURNING',billing_revision=billing_revision+1,terminate_request_id=?,return_warehouse_id=?,return_location_id=?,return_operator_id=? WHERE tenant_id=? AND rental_ref=?",r.requestId(),r.warehouseId(),r.locationId(),r.operatorId(),r.tenantId(),ref);
    });
    return advance(r.tenantId(),ref);
  }
  Map<String,Object> advance(long tenant,String ref){
    tx.executeWithoutResult(s->{
      var row=lock(tenant,ref);String status=(String)row.get("status");
      if(!Set.of("ACTIVATING","RETURNING").contains(status))return;
      long id=num(row,"battery_id");
      var item=Map.of("batteryId",id,"batteryCode",row.get("battery_code"),"modelCode",row.get("model_code"));
      try{
        if(status.equals("ACTIVATING")){
          post(warehouse,"/api/v1/warehouses/rental-claims",Map.of("tenantId",tenant,"rentalRef",ref,"item",item));
          post(asset,"/api/v1/assets/"+id+"/rental-activate",Map.of("tenantId",tenant,"rentalRef",ref,"operatorId",num(row,"operator_id")));
          jdbc.update("UPDATE rental_order SET status='ACTIVE',billing_revision=billing_revision+1,last_error=NULL WHERE tenant_id=? AND rental_ref=?",tenant,ref);
        }else{
          long operator=num(row,"return_operator_id");
          post(asset,"/api/v1/assets/"+id+"/rental-release",Map.of("tenantId",tenant,"rentalRef",ref,"operatorId",operator));
          var returned=post(warehouse,"/api/v1/warehouses/rental-returns",Map.of("tenantId",tenant,"rentalRef",ref,"warehouseId",num(row,"return_warehouse_id"),"locationId",num(row,"return_location_id"),"operatorId",operator,"item",item));
          var receipt=read(asset,"/api/v1/assets/{id}/rental-return-receipt?tenantId={t}&rentalRef={ref}",id,tenant,ref);
          if(receipt.path("returned").asBoolean(false)){
            jdbc.update("UPDATE rental_order SET status='TERMINATED',billing_revision=billing_revision+1,terminated_date=UTC_DATE(),active_battery_id=NULL,return_order_no=?,last_error=NULL WHERE tenant_id=? AND rental_ref=?",returned.path("orderNo").asText(),tenant,ref);
          }else jdbc.update("UPDATE rental_order SET return_order_no=?,last_error='Awaiting asset return projection',updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND rental_ref=?",returned.path("orderNo").asText(),tenant,ref);
        }
      }catch(RestClientException|IllegalStateException e){
        String error=e instanceof RestClientResponseException response?"Participant HTTP "+response.getStatusCode().value():"Participant unavailable or invalid response";
        jdbc.update("UPDATE rental_order SET last_error=?,updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND rental_ref=?",error,tenant,ref);
      }
    });
    return detail(tenant,ref);
  }
  @Scheduled(fixedDelayString="${rental.retry-delay-ms:5000}")
  public void resumePending(){
    for(var row:jdbc.queryForList("SELECT tenant_id,rental_ref FROM rental_order WHERE status IN ('ACTIVATING','RETURNING') ORDER BY updated_at,id LIMIT 20")){
      try{advance(num(row,"tenant_id"),(String)row.get("rental_ref"));}
      catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(RentalWorkflow.class).warn("Rental retry failed: {}",row.get("rental_ref"),e);}
    }
  }
}
