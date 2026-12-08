package me.coderman.batteryams.asset.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ConsumedEventService {
  private final JdbcTemplate jdbc;
  public ConsumedEventService(JdbcTemplate jdbc) { this.jdbc = jdbc; }

  @Transactional
  public void record(JsonNode event, String rawPayload) {
    String eventId = required(event, "eventId");
    long tenantId = event.path("tenantId").asLong(-1);
    if (tenantId <= 0) throw new IllegalArgumentException("Invalid tenantId in domain event");
    String eventType = required(event, "eventType");
    String aggregateType = required(event, "aggregateType");
    String aggregateId = required(event, "aggregateId");

    // Insert inbox first. Its unique key is the final defense against duplicate delivery.
    try {
      jdbc.update("INSERT INTO consumed_event(event_id,tenant_id,event_type,aggregate_type,aggregate_id,payload) VALUES(?,?,?,?,?,?)",
      eventId, tenantId, eventType, aggregateType, aggregateId, rawPayload);
    } catch (DuplicateKeyException duplicate) {
      // Only the inbox unique key can acknowledge an already committed event.
      return;
    }

    JsonNode data = event.path("data");
    switch (eventType) {
      case "warehouse.inbound.completed" -> applyInbound(tenantId, data);
      case "warehouse.transfer.completed" -> applyTransfer(tenantId, data);
      // Dispatch destination is not yet modeled by the warehouse command, so do not
      // invent a station/location. The event is recorded until that contract exists.
      case "warehouse.outbound.completed" -> applyOutbound(tenantId, data);
      case
           "warehouse.inventory.reserved",
           "warehouse.inventory.reservation.released",
           "warehouse.inventory.adjusted" -> { /* inbox-only until asset projection semantics are defined */ }
      default -> throw new IllegalArgumentException("Unsupported warehouse eventType: " + eventType);
    }
  }

  private void applyInbound(long tenantId, JsonNode data) {
    if (data.has("movementRevisions")) { applyVersionedArrival(tenantId,data,false); return; }
    if ("RETURN".equals(data.path("operation").asText())) throw new IllegalArgumentException("Return requires movement revision");
    long warehouseId = requiredLong(data, "warehouseId");
    JsonNode codes = data.path("batteryCodes");
    if (!codes.isArray() || codes.isEmpty()) throw new IllegalArgumentException("Inbound event batteryCodes must not be empty");
    for (JsonNode codeNode : codes) {
      String code = codeNode.asText("");
      if (code.isBlank()) throw new IllegalArgumentException("Inbound event contains blank batteryCode");
      int changed = jdbc.update(
        "UPDATE battery_asset SET current_location_type='WAREHOUSE',current_location_id=?,lifecycle_status=CASE WHEN lifecycle_status='REGISTERED' THEN 'AVAILABLE' ELSE lifecycle_status END,version=version+1,updated_at=CURRENT_TIMESTAMP(3) " +
        "WHERE tenant_id=? AND battery_code=? AND lifecycle_status IN ('REGISTERED','AVAILABLE') AND warehouse_movement_revision=0 AND rental_ref IS NULL",
        warehouseId, tenantId, code);
      if (changed != 1) throw new IllegalStateException("Inbound event cannot reconcile asset: " + code);
    }
  }

  private void applyTransfer(long tenantId, JsonNode data) {
    if (data.has("movementRevisions")) { applyVersionedArrival(tenantId,data,true); return; }
    long toWarehouseId = requiredLong(data, "toWarehouseId");
    JsonNode codes = data.path("batteryCodes");
    if (!codes.isArray() || codes.isEmpty()) throw new IllegalArgumentException("Transfer event batteryCodes must not be empty");
    for (JsonNode codeNode : codes) {
      String code = codeNode.asText("");
      if (code.isBlank()) throw new IllegalArgumentException("Transfer event contains blank batteryCode");
      int changed = jdbc.update(
        "UPDATE battery_asset SET current_location_type='WAREHOUSE',current_location_id=?,version=version+1,updated_at=CURRENT_TIMESTAMP(3) " +
        "WHERE tenant_id=? AND battery_code=? AND lifecycle_status='AVAILABLE' AND warehouse_movement_revision=0 AND rental_ref IS NULL",
        toWarehouseId, tenantId, code);
      if (changed != 1) throw new IllegalStateException("Transfer event cannot reconcile asset: " + code);
    }
  }

  private void applyVersionedArrival(long tenantId, JsonNode data, boolean transfer) {
    long destination = requiredLong(data, transfer ? "toWarehouseId" : "warehouseId");
    long source = transfer ? requiredLong(data,"fromWarehouseId") : 0;
    boolean returning = !transfer && "RETURN".equals(data.path("operation").asText());
    String rentalRef = data.path("rentalRef").asText("");
    if (!rentalRef.isEmpty() && !returning) throw new IllegalArgumentException("Rental reference only allowed for return");
    JsonNode revisions=data.path("movementRevisions"), codes=data.path("batteryCodes");
    if (!revisions.isObject() || !codes.isArray() || codes.isEmpty()) throw new IllegalArgumentException("Invalid movement payload");
    var sorted = new java.util.TreeSet<String>();
    for (JsonNode node: codes) {
      String code=node.asText("");
      if (code.isBlank() || !sorted.add(code)) throw new IllegalArgumentException("Invalid movement battery code");
    }
    for (String code: sorted) {
      long revision=requiredLong(revisions,code);
      var rows=jdbc.queryForList("SELECT warehouse_movement_revision AS revision,current_location_type AS locationType,current_location_id AS locationId FROM battery_asset WHERE tenant_id=? AND battery_code=? FOR UPDATE",tenantId,code);
      if (rows.size()!=1) throw new IllegalStateException("Movement asset not found: "+code);
      var row=rows.get(0);
      long current=((Number)row.get("revision")).longValue();
      if (revision<current) continue;
      if (revision-current!=1) throw new IllegalStateException("Movement revision conflict or gap: "+code);
      if (transfer && (!"WAREHOUSE".equals(row.get("locationType")) || !(row.get("locationId") instanceof Number location) || location.longValue()!=source))
        throw new IllegalStateException("Transfer source mismatch: "+code);
      if (returning && (row.get("locationType") != null || row.get("locationId") != null))
        throw new IllegalStateException("Return asset already assigned: "+code);
      String available="(lifecycle_status='AVAILABLE' OR (lifecycle_status='FROZEN' AND pre_freeze_status='AVAILABLE'))";
      String lifecycle=returning ? available+" AND current_location_type IS NULL AND current_location_id IS NULL" : transfer ? available : "("+available+" OR lifecycle_status='REGISTERED')";
      if (!rentalRef.isEmpty()) {
        int changed=jdbc.update("UPDATE battery_asset SET current_location_type='WAREHOUSE',current_location_id=?,rental_ref=NULL,warehouse_movement_revision=?,version=version+1,updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND battery_code=? AND warehouse_movement_revision=? AND rental_ref=? AND "+lifecycle,destination,revision,tenantId,code,current,rentalRef);
        if(changed!=1)throw new IllegalStateException("Rental return ownership conflict: "+code);
        jdbc.update("INSERT INTO asset_rental_receipt(tenant_id,rental_ref,action,battery_id,operator_id) SELECT tenant_id,?,'RETURNED',id,0 FROM battery_asset WHERE tenant_id=? AND battery_code=?",rentalRef,tenantId,code);
        continue;
      }
      lifecycle+=" AND rental_ref IS NULL";
      int changed=jdbc.update("UPDATE battery_asset SET current_location_type='WAREHOUSE',current_location_id=?,lifecycle_status=CASE WHEN lifecycle_status='REGISTERED' THEN 'AVAILABLE' ELSE lifecycle_status END,warehouse_movement_revision=?,version=version+1,updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND battery_code=? AND warehouse_movement_revision=? AND "+lifecycle,destination,revision,tenantId,code,current);
      if (changed!=1) throw new IllegalStateException("Arrival projection conflict: "+code);
    }
  }

  // Versioned outbound only: legacy messages remain inbox-only during rollout.
  private void applyOutbound(long tenantId, JsonNode data) {
    long warehouseId = requiredLong(data, "warehouseId");
    JsonNode revisions = data.path("movementRevisions");
    if (revisions.isMissingNode()) return;
    if (!revisions.isObject()) throw new IllegalArgumentException("Invalid movementRevisions");
    JsonNode codes = data.path("batteryCodes");
    if (!codes.isArray() || codes.isEmpty()) throw new IllegalArgumentException("Outbound event batteryCodes must not be empty");
    java.util.Set<String> seen = new java.util.HashSet<>();
    for (JsonNode codeNode : codes) {
      String code = codeNode.asText("");
      if (code.isBlank() || !seen.add(code)) throw new IllegalArgumentException("Invalid outbound batteryCode");
      long revision = requiredLong(revisions, code);
      var rows = jdbc.queryForList("SELECT warehouse_movement_revision AS revision,current_location_type AS locationType,current_location_id AS locationId FROM battery_asset WHERE tenant_id=? AND battery_code=? FOR UPDATE", tenantId, code);
      if (rows.size() != 1) throw new IllegalStateException("Outbound asset not found: " + code);
      var row = rows.get(0);
      long current = ((Number) row.get("revision")).longValue();
      if (revision < current) continue;
      if (revision == current) throw new IllegalStateException("Conflicting movement revision: " + code);
      if (revision - current != 1) throw new IllegalStateException("Movement revision gap: " + code);
      if (!"WAREHOUSE".equals(row.get("locationType")) || !(row.get("locationId") instanceof Number location) || location.longValue() != warehouseId)
        throw new IllegalStateException("Outbound source mismatch: " + code);
      int changed = jdbc.update("UPDATE battery_asset SET current_location_type=NULL,current_location_id=NULL,warehouse_movement_revision=?,version=version+1,updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND battery_code=? AND warehouse_movement_revision=?", revision, tenantId, code, current);
      if (changed != 1) throw new IllegalStateException("Outbound projection conflict: " + code);
    }
  }

  private long requiredLong(JsonNode node, String field) {
    long value = node.path(field).asLong(-1);
    if (value <= 0) throw new IllegalArgumentException("Missing or invalid " + field + " in domain event");
    return value;
  }

  private String required(JsonNode event, String field) {
    String value = event.path(field).asText("");
    if (value.isBlank()) throw new IllegalArgumentException("Missing " + field + " in domain event");
    return value;
  }
}
