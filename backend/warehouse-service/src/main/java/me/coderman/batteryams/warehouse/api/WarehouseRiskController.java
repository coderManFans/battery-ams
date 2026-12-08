package me.coderman.batteryams.warehouse.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/warehouses")
public class WarehouseRiskController {
  private final JdbcTemplate jdbc;
  public WarehouseRiskController(JdbcTemplate jdbc){this.jdbc=jdbc;}
  public record Hold(@NotNull @Positive Long tenantId,@NotNull @Positive Long riskId,@NotNull @Positive Long batteryId,@NotBlank @Size(max=64) String batteryCode){}
  static int lockGate(JdbcTemplate jdbc,long tenant,long battery){
    jdbc.update("INSERT INTO warehouse_asset_gate(tenant_id,battery_id,hold_count) VALUES(?,?,0) ON DUPLICATE KEY UPDATE battery_id=battery_id",tenant,battery);
    return jdbc.queryForObject("SELECT hold_count FROM warehouse_asset_gate WHERE tenant_id=? AND battery_id=? FOR UPDATE",Integer.class,tenant,battery);
  }
  static void requireClear(JdbcTemplate jdbc,long tenant,long battery){
    if(lockGate(jdbc,tenant,battery)>0)throw conflict("Battery held by preservation");
  }
  private static ResponseStatusException conflict(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}
  private Map<String,Object> result(String status){return Map.of("data",Map.of("holdStatus",status));}
  private void verify(Map<String,Object> row,Hold h){
    if(((Number)row.get("battery_id")).longValue()!=h.batteryId()||!h.batteryCode().equals(row.get("battery_code")))throw conflict("Risk hold identity mismatch");
  }
  @PostMapping("/risk-holds") @Transactional
  public Map<String,Object> freeze(@Valid @RequestBody Hold h){
    lockGate(jdbc,h.tenantId(),h.batteryId());
    var rows=jdbc.queryForList("SELECT * FROM warehouse_risk_hold WHERE tenant_id=? AND risk_id=?",h.tenantId(),h.riskId());
    if(!rows.isEmpty()){verify(rows.get(0),h);return result((String)rows.get(0).get("status"));}
    jdbc.update("INSERT INTO warehouse_risk_hold(tenant_id,risk_id,battery_id,battery_code,status) VALUES(?,?,?,?,'ACTIVE')",h.tenantId(),h.riskId(),h.batteryId(),h.batteryCode());
    jdbc.update("UPDATE warehouse_asset_gate SET hold_count=hold_count+1 WHERE tenant_id=? AND battery_id=?",h.tenantId(),h.batteryId());
    return result("ACTIVE");
  }
  @PostMapping("/risk-holds/release") @Transactional
  public Map<String,Object> release(@Valid @RequestBody Hold h){
    int count=lockGate(jdbc,h.tenantId(),h.batteryId());
    var rows=jdbc.queryForList("SELECT * FROM warehouse_risk_hold WHERE tenant_id=? AND risk_id=?",h.tenantId(),h.riskId());
    if(rows.isEmpty())throw conflict("Risk hold missing");
    var row=rows.get(0);verify(row,h);
    if("RELEASED".equals(row.get("status")))return result("RELEASED");
    if(count<=0)throw conflict("Risk hold count inconsistent");
    jdbc.update("UPDATE warehouse_risk_hold SET status='RELEASED',released_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND risk_id=?",h.tenantId(),h.riskId());
    jdbc.update("UPDATE warehouse_asset_gate SET hold_count=hold_count-1 WHERE tenant_id=? AND battery_id=?",h.tenantId(),h.batteryId());
    return result("RELEASED");
  }
}
