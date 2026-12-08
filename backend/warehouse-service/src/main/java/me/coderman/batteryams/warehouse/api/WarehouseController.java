package me.coderman.batteryams.warehouse.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.NotEmpty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import me.coderman.batteryams.warehouse.messaging.OutboxService;

@RestController
@RequestMapping("/api/v1/warehouses")
public class WarehouseController {
  private final JdbcTemplate jdbc;
  private final OutboxService outbox;
  public WarehouseController(JdbcTemplate jdbc,OutboxService outbox) { this.jdbc = jdbc; this.outbox=outbox; }

  @GetMapping
  public Map<String,Object> warehouses(@RequestParam(defaultValue="1") long tenantId) {
    return Map.of("data", jdbc.queryForList("SELECT id,tenant_id AS tenantId,warehouse_code AS warehouseCode,name,status FROM warehouse WHERE tenant_id=? ORDER BY id DESC",tenantId));
  }

  @PostMapping
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String,Object> createWarehouse(@Valid @RequestBody CreateWarehouseRequest r) {
    try {
      jdbc.update("INSERT INTO warehouse(tenant_id,warehouse_code,name,address,status) VALUES(?,?,?,?,'ACTIVE')",
        r.tenantId(),r.warehouseCode(),r.name(),r.address());
    } catch(org.springframework.dao.DuplicateKeyException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"仓库编码已存在");
    }
    return Map.of("data",jdbc.queryForMap("SELECT id,warehouse_code AS warehouseCode,name,status FROM warehouse WHERE tenant_id=? AND warehouse_code=?",r.tenantId(),r.warehouseCode()));
  }

  @GetMapping("/{warehouseId}/locations")
  public Map<String,Object> locations(@PathVariable long warehouseId,@RequestParam(defaultValue="1") long tenantId) {
    return Map.of("data",jdbc.queryForList("SELECT id,location_code AS locationCode,name,status FROM warehouse_location WHERE tenant_id=? AND warehouse_id=? ORDER BY id",tenantId,warehouseId));
  }

  @PostMapping("/{warehouseId}/locations")
  @ResponseStatus(HttpStatus.CREATED)
  public Map<String,Object> createLocation(@PathVariable long warehouseId,@Valid @RequestBody CreateLocationRequest r) {
    requireWarehouse(r.tenantId(),warehouseId);
    try {
      jdbc.update("INSERT INTO warehouse_location(tenant_id,warehouse_id,location_code,name,status) VALUES(?,?,?,?,'ACTIVE')",
        r.tenantId(),warehouseId,r.locationCode(),r.name());
    } catch(org.springframework.dao.DuplicateKeyException e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"库位编码已存在");
    }
    return Map.of("data",jdbc.queryForMap("SELECT id,location_code AS locationCode,name,status FROM warehouse_location WHERE tenant_id=? AND warehouse_id=? AND location_code=?",r.tenantId(),warehouseId,r.locationCode()));
  }

  @GetMapping("/inventory")
  public Map<String,Object> inventory(@RequestParam(defaultValue="1") long tenantId,
      @RequestParam(required=false) Long warehouseId,@RequestParam(required=false) String status) {
    StringBuilder sql=new StringBuilder("SELECT i.id,i.battery_id AS batteryId,i.battery_code AS batteryCode,i.model_code AS modelCode,i.status,COALESCE(g.hold_count,0) AS riskHoldCount,w.warehouse_code AS warehouseCode,l.location_code AS locationCode,i.received_at AS receivedAt FROM inventory_item i JOIN warehouse w ON w.id=i.warehouse_id LEFT JOIN warehouse_location l ON l.id=i.location_id LEFT JOIN warehouse_asset_gate g ON g.tenant_id=i.tenant_id AND g.battery_id=i.battery_id WHERE i.tenant_id=?");
    java.util.ArrayList<Object> args=new java.util.ArrayList<>(); args.add(tenantId);
    if(warehouseId!=null){sql.append(" AND i.warehouse_id=?");args.add(warehouseId);}
    if(status!=null&&!status.isBlank()){sql.append(" AND i.status=?");args.add(status);}
    sql.append(" ORDER BY i.id DESC LIMIT 500");
    return Map.of("data",jdbc.queryForList(sql.toString(),args.toArray()));
  }

  @PostMapping("/inbound")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public Map<String,Object> inbound(@Valid @RequestBody InboundRequest r) {
    validateInboundItems(r.items());
    requireWarehouse(r.tenantId(),r.warehouseId());
    if(jdbc.queryForObject("SELECT COUNT(*) FROM warehouse_location WHERE id=? AND warehouse_id=? AND tenant_id=? AND status='ACTIVE'",Integer.class,r.locationId(),r.warehouseId(),r.tenantId())==0)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"库位不存在或不可用");
    String orderNo="IN"+UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase();
    jdbc.update("INSERT INTO inbound_order(tenant_id,order_no,warehouse_id,status,operator_id) VALUES(?,?,?,'COMPLETED',?)",r.tenantId(),orderNo,r.warehouseId(),r.operatorId());
    for(BatteryLine line:r.items()) {
      WarehouseRiskController.requireClear(jdbc,r.tenantId(),line.batteryId());
      try {
        jdbc.update("INSERT INTO inventory_item(tenant_id,battery_id,battery_code,model_code,warehouse_id,location_id,status) VALUES(?,?,?,?,?,?,'AVAILABLE')",
          r.tenantId(),line.batteryId(),line.batteryCode(),line.modelCode(),r.warehouseId(),r.locationId());
      } catch(org.springframework.dao.DuplicateKeyException e) {
        throw new ResponseStatusException(HttpStatus.CONFLICT,"电池已存在于库存或重复入库: "+line.batteryCode());
      }
      jdbc.update("INSERT INTO inventory_transaction(tenant_id,transaction_no,transaction_type,battery_id,battery_code,warehouse_id,to_location_id,order_no,operator_id) VALUES(?,?,'INBOUND',?,?,?,?,?,?)",
        r.tenantId(),orderNo+"-"+line.batteryCode(),line.batteryId(),line.batteryCode(),r.warehouseId(),r.locationId(),orderNo,r.operatorId());
    }
    outbox.append(r.tenantId(),"INBOUND_ORDER",orderNo,"warehouse.inbound.completed","battery-warehouse-events","INBOUND_COMPLETED",Map.of("warehouseId",r.warehouseId(),"batteryCodes",r.items().stream().map(BatteryLine::batteryCode).toList(),"itemCount",r.items().size()));
    return Map.of("data",Map.of("orderNo",orderNo,"status","COMPLETED","itemCount",r.items().size()));
  }

  @PostMapping("/returns")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public Map<String,Object> returnBatteries(@Valid @RequestBody InboundRequest r) { return doReturn(r,null); }

  private Map<String,Object> doReturn(InboundRequest r,String rentalRef) {
    validateInboundItems(r.items());
    requireWarehouse(r.tenantId(),r.warehouseId());
    if(jdbc.queryForObject("SELECT COUNT(*) FROM warehouse_location WHERE id=? AND warehouse_id=? AND tenant_id=? AND status='ACTIVE'",Integer.class,r.locationId(),r.warehouseId(),r.tenantId())==0)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"库位不存在或不可用");
    var ordered=r.items().stream().sorted(java.util.Comparator.comparing(BatteryLine::batteryId)).toList();
    for(BatteryLine line:ordered) verifyReturnAsset(r.tenantId(),line,rentalRef);
    for(BatteryLine line:ordered) {
      WarehouseRiskController.requireClear(jdbc,r.tenantId(),line.batteryId());
      var rows=jdbc.queryForList("SELECT battery_code,model_code,status,rental_ref FROM inventory_item WHERE tenant_id=? AND battery_id=? FOR UPDATE",r.tenantId(),line.batteryId());
      if(rows.size()!=1 || !"DISPATCHED".equals(rows.get(0).get("status")) || !line.batteryCode().equals(rows.get(0).get("battery_code")) || !line.modelCode().equals(rows.get(0).get("model_code")) || !java.util.Objects.equals(rentalRef,rows.get(0).get("rental_ref")))
        throw new ResponseStatusException(HttpStatus.CONFLICT,"电池不符合归还条件: "+line.batteryCode());
    }
    String orderNo="RT"+UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase();
    jdbc.update("INSERT INTO inbound_order(tenant_id,order_no,warehouse_id,status,operator_id) VALUES(?,?,?,'COMPLETED',?)",r.tenantId(),orderNo,r.warehouseId(),r.operatorId());
    for(BatteryLine line:ordered) {
      int changed=jdbc.update("UPDATE inventory_item SET warehouse_id=?,location_id=?,status='AVAILABLE',rental_ref=NULL,received_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND battery_id=? AND status='DISPATCHED'",r.warehouseId(),r.locationId(),r.tenantId(),line.batteryId());
      if(changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"库存状态已变化");
      jdbc.update("INSERT INTO inventory_transaction(tenant_id,transaction_no,transaction_type,battery_id,battery_code,warehouse_id,to_location_id,order_no,operator_id) VALUES(?,?,'RETURN',?,?,?,?,?,?)",r.tenantId(),UUID.randomUUID().toString(),line.batteryId(),line.batteryCode(),r.warehouseId(),r.locationId(),orderNo,r.operatorId());
    }
    var eventData=new java.util.HashMap<String,Object>(Map.of("warehouseId",r.warehouseId(),"batteryCodes",ordered.stream().map(BatteryLine::batteryCode).toList(),"itemCount",ordered.size(),"operation","RETURN"));
    if(rentalRef!=null)eventData.put("rentalRef",rentalRef);
    outbox.append(r.tenantId(),"INBOUND_ORDER",orderNo,"warehouse.inbound.completed","battery-warehouse-events","INBOUND_COMPLETED",eventData);
    return Map.of("data",Map.of("orderNo",orderNo,"status","COMPLETED","itemCount",ordered.size()));
  }

  @org.springframework.beans.factory.annotation.Value("${ams.asset.base-url:${ASSET_SERVICE_URL:http://localhost:8081}}")
  private String assetBaseUrl="http://localhost:8081";

  private void verifyReturnAsset(long tenantId,BatteryLine line,String rentalRef) {
    com.fasterxml.jackson.databind.JsonNode asset;
    try {
      var factory=new org.springframework.http.client.SimpleClientHttpRequestFactory();
      factory.setConnectTimeout(2000);
      factory.setReadTimeout(3000);
      asset=org.springframework.web.client.RestClient.builder().requestFactory(factory).baseUrl(assetBaseUrl).build()
        .get().uri("/api/v1/assets/{id}?tenantId={tenant}",line.batteryId(),tenantId).retrieve().body(com.fasterxml.jackson.databind.JsonNode.class);
    } catch(org.springframework.web.client.HttpClientErrorException.NotFound e) {
      throw new ResponseStatusException(HttpStatus.CONFLICT,"电池资产不存在",e);
    } catch(org.springframework.web.client.RestClientException e) {
      throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"无法验证资产归还资格",e);
    }
    var row=asset==null?com.fasterxml.jackson.databind.node.MissingNode.getInstance():asset.path("data");
    if(row.path("id").asLong(-1)!=line.batteryId() || row.path("tenantId").asLong(-1)!=tenantId || !line.batteryCode().equals(row.path("batteryCode").asText()) || !line.modelCode().equals(row.path("modelCode").asText()) || !"AVAILABLE".equals(row.path("status").asText()) || !row.path("locationId").isNull() || !row.path("locationType").isNull() || (rentalRef==null ? !row.path("rentalRef").isNull() && !row.path("rentalRef").isMissingNode() : !rentalRef.equals(row.path("rentalRef").asText())))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"资产不符合归还条件: "+line.batteryCode());
  }

  public record RentalClaimRequest(@NotNull @jakarta.validation.constraints.Positive Long tenantId,@NotBlank @jakarta.validation.constraints.Size(max=64) String rentalRef,@NotNull @Valid BatteryLine item) {}
  public record RentalReturnRequest(@NotNull @jakarta.validation.constraints.Positive Long tenantId,@NotBlank @jakarta.validation.constraints.Size(max=64) String rentalRef,@NotNull Long warehouseId,@NotNull Long locationId,@NotNull Long operatorId,@NotNull @Valid BatteryLine item) {}

  @GetMapping("/rental-eligibility")
  public Map<String,Object> rentalEligibility(@RequestParam long tenantId,@RequestParam long batteryId) {
    var rows=jdbc.queryForList("SELECT battery_code AS batteryCode,model_code AS modelCode,status,rental_ref AS rentalRef FROM inventory_item WHERE tenant_id=? AND battery_id=?",tenantId,batteryId);
    if(rows.size()!=1)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Inventory missing");
    return Map.of("data",rows.get(0));
  }

  @GetMapping("/rental-destination")
  public Map<String,Object> rentalDestination(@RequestParam long tenantId,@RequestParam long warehouseId,@RequestParam long locationId) {
    requireWarehouse(tenantId,warehouseId);
    if(jdbc.queryForObject("SELECT COUNT(*) FROM warehouse_location WHERE id=? AND warehouse_id=? AND tenant_id=? AND status='ACTIVE'",Integer.class,locationId,warehouseId,tenantId)==0)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid return destination");
    return Map.of("data",Map.of("eligible",true));
  }

  @PostMapping("/rental-claims") @Transactional
  public Map<String,Object> claimRental(@Valid @RequestBody RentalClaimRequest r) {
    var line=r.item();
    var rows=jdbc.queryForList("SELECT battery_code,model_code,status,rental_ref FROM inventory_item WHERE tenant_id=? AND battery_id=? FOR UPDATE",r.tenantId(),line.batteryId());
    if(rows.size()!=1)throw rentalConflict("Inventory missing");
    var prior=jdbc.queryForList("SELECT * FROM warehouse_rental_claim WHERE tenant_id=? AND rental_ref=? FOR UPDATE",r.tenantId(),r.rentalRef());
    if(!prior.isEmpty()){
      verifyClaimIdentity(prior.get(0),line);
      return Map.of("data",Map.of("claimed",true,"status",prior.get(0).get("status")));
    }
    WarehouseRiskController.requireClear(jdbc,r.tenantId(),line.batteryId());
    var row=rows.get(0);
    if(!"DISPATCHED".equals(row.get("status"))||row.get("rental_ref")!=null||!line.batteryCode().equals(row.get("battery_code"))||!line.modelCode().equals(row.get("model_code")))throw rentalConflict("Inventory not eligible");
    jdbc.update("UPDATE inventory_item SET rental_ref=? WHERE tenant_id=? AND battery_id=?",r.rentalRef(),r.tenantId(),line.batteryId());
    jdbc.update("INSERT INTO warehouse_rental_claim(tenant_id,rental_ref,battery_id,battery_code,model_code,status) VALUES(?,?,?,?,?,'CLAIMED')",r.tenantId(),r.rentalRef(),line.batteryId(),line.batteryCode(),line.modelCode());
    return Map.of("data",Map.of("claimed",true,"status","CLAIMED"));
  }

  @PostMapping("/rental-returns") @Transactional
  public Map<String,Object> returnRental(@Valid @RequestBody RentalReturnRequest r) {
    var line=r.item();
    var rows=jdbc.queryForList("SELECT * FROM warehouse_rental_claim WHERE tenant_id=? AND rental_ref=? FOR UPDATE",r.tenantId(),r.rentalRef());
    if(rows.size()!=1)throw rentalConflict("Rental claim missing");
    var claim=rows.get(0);
    verifyClaimIdentity(claim,line);
    if("RETURNED".equals(claim.get("status"))){
      if(!r.warehouseId().equals(claim.get("return_warehouse_id"))||!r.locationId().equals(claim.get("return_location_id"))||!r.operatorId().equals(claim.get("return_operator_id")))throw rentalConflict("Return replay parameters differ");
      return Map.of("data",Map.of("orderNo",claim.get("return_order_no"),"status","COMPLETED","itemCount",1));
    }
    var result=doReturn(new InboundRequest(r.tenantId(),r.warehouseId(),r.locationId(),r.operatorId(),List.of(line)),r.rentalRef());
    var data=(Map<?,?>)result.get("data");
    jdbc.update("UPDATE warehouse_rental_claim SET status='RETURNED',return_warehouse_id=?,return_location_id=?,return_operator_id=?,return_order_no=? WHERE tenant_id=? AND rental_ref=?",r.warehouseId(),r.locationId(),r.operatorId(),data.get("orderNo"),r.tenantId(),r.rentalRef());
    return result;
  }

  private void verifyClaimIdentity(Map<String,Object> row,BatteryLine line){
    if(((Number)row.get("battery_id")).longValue()!=line.batteryId()||!line.batteryCode().equals(row.get("battery_code"))||!line.modelCode().equals(row.get("model_code")))throw rentalConflict("Rental claim identity mismatch");
  }
  private ResponseStatusException rentalConflict(String reason){return new ResponseStatusException(HttpStatus.CONFLICT,reason);}

  @PostMapping("/outbound")
  @Transactional
  public Map<String,Object> outbound(@Valid @RequestBody OutboundRequest r) {
    requireWarehouse(r.tenantId(),r.warehouseId());
    validateBatteryCodes(r.batteryCodes());
    String orderNo="OUT"+UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase();
    jdbc.update("INSERT INTO outbound_order(tenant_id,order_no,warehouse_id,status,operator_id) VALUES(?,?,?,'PROCESSING',?)",r.tenantId(),orderNo,r.warehouseId(),r.operatorId());
    for(String batteryCode:r.batteryCodes()) {
      List<Map<String,Object>> found=jdbc.queryForList("SELECT id,battery_id FROM inventory_item WHERE tenant_id=? AND warehouse_id=? AND battery_code=? AND status='AVAILABLE' FOR UPDATE",r.tenantId(),r.warehouseId(),batteryCode);
      if(found.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"电池不在该仓库可用库存中: "+batteryCode);
      long itemId=((Number)found.get(0).get("id")).longValue();
      long batteryId=((Number)found.get(0).get("battery_id")).longValue();
      WarehouseRiskController.requireClear(jdbc,r.tenantId(),batteryId);
      jdbc.update("UPDATE inventory_item SET status='DISPATCHED',updated_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='AVAILABLE'",itemId);
      jdbc.update("INSERT INTO inventory_transaction(tenant_id,transaction_no,transaction_type,battery_id,battery_code,warehouse_id,order_no,operator_id) VALUES(?,?,'OUTBOUND',?,?,?, ?,?)",
        r.tenantId(),orderNo+"-"+batteryCode,batteryId,batteryCode,r.warehouseId(),orderNo,r.operatorId());
    }
    jdbc.update("UPDATE outbound_order SET status='COMPLETED' WHERE tenant_id=? AND order_no=?",r.tenantId(),orderNo);
    outbox.append(r.tenantId(),"OUTBOUND_ORDER",orderNo,"warehouse.outbound.completed","battery-warehouse-events","OUTBOUND_COMPLETED",Map.of("warehouseId",r.warehouseId(),"batteryCodes",r.batteryCodes()));
    return Map.of("data",Map.of("orderNo",orderNo,"status","COMPLETED","itemCount",r.batteryCodes().size()));
  }


  @PostMapping("/transfer")
  @Transactional
  public Map<String,Object> transfer(@Valid @RequestBody TransferRequest r) {
    requireWarehouse(r.tenantId(),r.fromWarehouseId());
    requireWarehouse(r.tenantId(),r.toWarehouseId());
    if(jdbc.queryForObject("SELECT COUNT(*) FROM warehouse_location WHERE id=? AND warehouse_id=? AND tenant_id=? AND status='ACTIVE'",Integer.class,r.toLocationId(),r.toWarehouseId(),r.tenantId())==0)
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"调入库位不存在或不可用");
    validateBatteryCodes(r.batteryCodes());
    String orderNo="TR"+UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase();
    for(String batteryCode:r.batteryCodes()) {
      List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,battery_id,location_id FROM inventory_item WHERE tenant_id=? AND warehouse_id=? AND battery_code=? AND status='AVAILABLE' FOR UPDATE",r.tenantId(),r.fromWarehouseId(),batteryCode);
      if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"电池不在调出仓库的可用库存中: "+batteryCode);
      long itemId=((Number)rows.get(0).get("id")).longValue();
      long batteryId=((Number)rows.get(0).get("battery_id")).longValue();
      long fromLocationId=((Number)rows.get(0).get("location_id")).longValue();
      WarehouseRiskController.requireClear(jdbc,r.tenantId(),batteryId);
      jdbc.update("UPDATE inventory_item SET warehouse_id=?,location_id=?,updated_at=CURRENT_TIMESTAMP(3) WHERE id=? AND status='AVAILABLE'",r.toWarehouseId(),r.toLocationId(),itemId);
      jdbc.update("INSERT INTO inventory_transaction(tenant_id,transaction_no,transaction_type,battery_id,battery_code,warehouse_id,from_location_id,to_location_id,order_no,operator_id) VALUES(?,?,'TRANSFER',?,?,?,?,?,?,?)",
        r.tenantId(),orderNo+"-"+batteryCode,batteryId,batteryCode,r.fromWarehouseId(),fromLocationId,r.toLocationId(),orderNo,r.operatorId());
    }
    outbox.append(r.tenantId(),"TRANSFER_ORDER",orderNo,"warehouse.transfer.completed","battery-warehouse-events","TRANSFER_COMPLETED",Map.of("fromWarehouseId",r.fromWarehouseId(),"toWarehouseId",r.toWarehouseId(),"batteryCodes",r.batteryCodes()));
    return Map.of("data",Map.of("orderNo",orderNo,"status","COMPLETED","itemCount",r.batteryCodes().size(),"fromWarehouseId",r.fromWarehouseId(),"toWarehouseId",r.toWarehouseId()));
  }


  @PostMapping("/reservations")
  @ResponseStatus(HttpStatus.CREATED)
  @Transactional
  public Map<String,Object> reserve(@Valid @RequestBody ReserveRequest r) {
    requireWarehouse(r.tenantId(),r.warehouseId());
    validateBatteryCodes(r.batteryCodes());
    int ttl=r.ttlMinutes()==null?30:r.ttlMinutes();
    if(ttl<1||ttl>1440) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"预占有效期必须在 1 到 1440 分钟之间");
    String reservationNo="RS"+UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase();
    jdbc.update("INSERT INTO inventory_reservation(tenant_id,reservation_no,warehouse_id,status,operator_id,expires_at) VALUES(?,?,?,'PROCESSING',?,DATE_ADD(CURRENT_TIMESTAMP(3), INTERVAL ? MINUTE))",
      r.tenantId(),reservationNo,r.warehouseId(),r.operatorId(),ttl);
    for(String code:r.batteryCodes()) {
      List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,battery_id FROM inventory_item WHERE tenant_id=? AND warehouse_id=? AND battery_code=? AND status='AVAILABLE' FOR UPDATE",
        r.tenantId(),r.warehouseId(),code);
      if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"电池不可预占或不在该仓库: "+code);
      long inventoryId=((Number)rows.get(0).get("id")).longValue();
      long batteryId=((Number)rows.get(0).get("battery_id")).longValue();
      WarehouseRiskController.requireClear(jdbc,r.tenantId(),batteryId);
      int changed=jdbc.update("UPDATE inventory_item SET status='RESERVED',updated_at=CURRENT_TIMESTAMP(3) WHERE id=? AND tenant_id=? AND status='AVAILABLE'",inventoryId,r.tenantId());
      if(changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"电池库存状态已变化: "+code);
      jdbc.update("INSERT INTO inventory_reservation_item(tenant_id,reservation_id,inventory_item_id,battery_id,battery_code,status) VALUES(?,?,?,?,?,'RESERVED')",
        r.tenantId(),reservationNoToId(r.tenantId(),reservationNo),inventoryId,batteryId,code);
    }
    jdbc.update("UPDATE inventory_reservation SET status='ACTIVE' WHERE tenant_id=? AND reservation_no=?",r.tenantId(),reservationNo);
    outbox.append(r.tenantId(),"INVENTORY_RESERVATION",reservationNo,"warehouse.inventory.reserved","battery-warehouse-events","INVENTORY_RESERVED",Map.of("warehouseId",r.warehouseId(),"batteryCodes",r.batteryCodes(),"ttlMinutes",ttl));
    return Map.of("data",Map.of("reservationNo",reservationNo,"status","ACTIVE","expiresInMinutes",ttl,"itemCount",r.batteryCodes().size()));
  }

  @PostMapping("/reservations/{reservationNo}/release")
  @Transactional
  public Map<String,Object> releaseReservation(@PathVariable String reservationNo,@Valid @RequestBody ReservationActionRequest r) {
    Map<String,Object> reservation=lockReservation(r.tenantId(),reservationNo);
    String status=String.valueOf(reservation.get("status"));
    if("RELEASED".equals(status)) return Map.of("data",Map.of("reservationNo",reservationNo,"status","RELEASED","alreadyApplied",true));
    if(!"ACTIVE".equals(status)) throw new ResponseStatusException(HttpStatus.CONFLICT,"只有 ACTIVE 状态的预占可以释放");
    List<Map<String,Object>> items=jdbc.queryForList("SELECT inventory_item_id,battery_code FROM inventory_reservation_item WHERE tenant_id=? AND reservation_id=? AND status='RESERVED' FOR UPDATE",r.tenantId(),reservation.get("id"));
    for(Map<String,Object> item:items) {
      jdbc.update("UPDATE inventory_item SET status='AVAILABLE',updated_at=CURRENT_TIMESTAMP(3) WHERE id=? AND tenant_id=? AND status='RESERVED'",
        item.get("inventory_item_id"),r.tenantId());
    }
    jdbc.update("UPDATE inventory_reservation_item SET status='RELEASED' WHERE tenant_id=? AND reservation_id=? AND status='RESERVED'",r.tenantId(),reservation.get("id"));
    jdbc.update("UPDATE inventory_reservation SET status='RELEASED' WHERE tenant_id=? AND id=? AND status='ACTIVE'",r.tenantId(),reservation.get("id"));
    outbox.append(r.tenantId(),"INVENTORY_RESERVATION",reservationNo,"warehouse.inventory.reservation.released","battery-warehouse-events","RESERVATION_RELEASED",Map.of("itemCount",items.size()));
    return Map.of("data",Map.of("reservationNo",reservationNo,"status","RELEASED","itemCount",items.size()));
  }

  @PostMapping("/reservations/{reservationNo}/dispatch")
  @Transactional
  public Map<String,Object> dispatchReservation(@PathVariable String reservationNo,@Valid @RequestBody ReservationActionRequest r) {
    Map<String,Object> reservation=lockReservation(r.tenantId(),reservationNo);
    if(!"ACTIVE".equals(String.valueOf(reservation.get("status"))))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"只有 ACTIVE 状态的预占可以出库");
    if(Boolean.TRUE.equals(reservation.get("expired")))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"库存预占已过期，请重新预占");
    long warehouseId=((Number)reservation.get("warehouse_id")).longValue();
    String orderNo="OUT"+UUID.randomUUID().toString().replace("-","").substring(0,16).toUpperCase();
    jdbc.update("INSERT INTO outbound_order(tenant_id,order_no,warehouse_id,status,operator_id) VALUES(?,?,?,'PROCESSING',?)",
      r.tenantId(),orderNo,warehouseId,r.operatorId());
    List<Map<String,Object>> items=jdbc.queryForList("SELECT inventory_item_id,battery_id,battery_code FROM inventory_reservation_item WHERE tenant_id=? AND reservation_id=? AND status='RESERVED' FOR UPDATE",
      r.tenantId(),reservation.get("id"));
    if(items.isEmpty()) throw new ResponseStatusException(HttpStatus.CONFLICT,"预占单没有可出库明细");
    for(Map<String,Object> item:items) {
      WarehouseRiskController.requireClear(jdbc,r.tenantId(),((Number)item.get("battery_id")).longValue());
      int changed=jdbc.update("UPDATE inventory_item SET status='DISPATCHED',updated_at=CURRENT_TIMESTAMP(3) WHERE id=? AND tenant_id=? AND status='RESERVED'",
        item.get("inventory_item_id"),r.tenantId());
      if(changed!=1) throw new ResponseStatusException(HttpStatus.CONFLICT,"预占库存状态已变化: "+item.get("battery_code"));
      jdbc.update("INSERT INTO inventory_transaction(tenant_id,transaction_no,transaction_type,battery_id,battery_code,warehouse_id,order_no,operator_id) VALUES(?,?,'OUTBOUND',?,?,?, ?,?)",
        r.tenantId(),orderNo+"-"+item.get("battery_code"),item.get("battery_id"),item.get("battery_code"),warehouseId,orderNo,r.operatorId());
    }
    jdbc.update("UPDATE inventory_reservation_item SET status='DISPATCHED' WHERE tenant_id=? AND reservation_id=? AND status='RESERVED'",r.tenantId(),reservation.get("id"));
    jdbc.update("UPDATE inventory_reservation SET status='DISPATCHED' WHERE tenant_id=? AND id=? AND status='ACTIVE'",r.tenantId(),reservation.get("id"));
    jdbc.update("UPDATE outbound_order SET status='COMPLETED' WHERE tenant_id=? AND order_no=?",r.tenantId(),orderNo);
    outbox.append(r.tenantId(),"OUTBOUND_ORDER",orderNo,"warehouse.outbound.completed","battery-warehouse-events","OUTBOUND_COMPLETED",Map.of("warehouseId",warehouseId,"reservationNo",reservationNo,"batteryCodes",items.stream().map(x->x.get("battery_code")).toList()));
    return Map.of("data",Map.of("reservationNo",reservationNo,"orderNo",orderNo,"status","COMPLETED","itemCount",items.size()));
  }

  private Map<String,Object> lockReservation(long tenantId,String reservationNo) {
    List<Map<String,Object>> rows=jdbc.queryForList("SELECT id,warehouse_id,status,expires_at,(expires_at IS NOT NULL AND expires_at <= CURRENT_TIMESTAMP(3)) AS expired FROM inventory_reservation WHERE tenant_id=? AND reservation_no=? FOR UPDATE",tenantId,reservationNo);
    if(rows.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND,"预占单不存在");
    return rows.get(0);
  }

  private long reservationNoToId(long tenantId,String reservationNo) {
    return jdbc.queryForObject("SELECT id FROM inventory_reservation WHERE tenant_id=? AND reservation_no=?",Long.class,tenantId,reservationNo);
  }

  private void validateInboundItems(List<BatteryLine> items) {
    if(items==null||items.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"入库明细不能为空");
    if(items.size()>200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"单次入库最多 200 块电池");
    java.util.HashSet<Long> ids=new java.util.HashSet<>();
    java.util.HashSet<String> codes=new java.util.HashSet<>();
    for(BatteryLine item:items) {
      if(!ids.add(item.batteryId())||!codes.add(item.batteryCode()))
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"同一入库单不能包含重复电池");
    }
  }

  private void validateBatteryCodes(List<String> codes) {
    if(codes==null||codes.isEmpty()) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"电池编号不能为空");
    if(codes.size()>200) throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"单次操作最多 200 块电池");
    if(new java.util.HashSet<>(codes).size()!=codes.size())
      throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"电池编号不能重复");
  }

  private void requireWarehouse(long tenantId,long warehouseId) {
    if(jdbc.queryForObject("SELECT COUNT(*) FROM warehouse WHERE id=? AND tenant_id=? AND status='ACTIVE'",Integer.class,warehouseId,tenantId)==0)
      throw new ResponseStatusException(HttpStatus.NOT_FOUND,"仓库不存在或已停用");
  }

  public record CreateWarehouseRequest(@NotNull Long tenantId,@NotBlank String warehouseCode,@NotBlank String name,String address) {}
  public record CreateLocationRequest(@NotNull Long tenantId,@NotBlank String locationCode,@NotBlank String name) {}
  public record BatteryLine(@NotNull Long batteryId,@NotBlank String batteryCode,@NotBlank String modelCode) {}
  public record InboundRequest(@NotNull Long tenantId,@NotNull Long warehouseId,@NotNull Long locationId,@NotNull Long operatorId,@NotEmpty List<@Valid BatteryLine> items) {}
  public record OutboundRequest(@NotNull Long tenantId,@NotNull Long warehouseId,@NotNull Long operatorId,@NotEmpty List<@NotBlank String> batteryCodes) {}
  public record TransferRequest(@NotNull Long tenantId,@NotNull Long fromWarehouseId,@NotNull Long toWarehouseId,@NotNull Long toLocationId,@NotNull Long operatorId,@NotEmpty List<@NotBlank String> batteryCodes) {}
  public record ReserveRequest(@NotNull Long tenantId,@NotNull Long warehouseId,@NotNull Long operatorId,@NotEmpty List<@NotBlank String> batteryCodes,Integer ttlMinutes) {}
  public record ReservationActionRequest(@NotNull Long tenantId,@NotNull Long operatorId) {}
}