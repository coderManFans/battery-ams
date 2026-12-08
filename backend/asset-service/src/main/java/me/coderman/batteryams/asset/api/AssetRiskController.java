package me.coderman.batteryams.asset.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/assets")
public class AssetRiskController {
  private final JdbcTemplate jdbc;
  public AssetRiskController(JdbcTemplate jdbc){this.jdbc=jdbc;}
  public record Freeze(@NotNull @Positive Long tenantId,@NotNull @Positive Long riskId,@NotBlank @Size(max=64) String batteryCode,@NotBlank @Size(max=500) String reason,@NotNull @Positive Long operatorId){}
  public record Release(@NotNull @Positive Long tenantId,@NotNull @Positive Long riskId,@NotBlank @Size(max=64) String batteryCode,@NotNull @Positive Long operatorId){}
  private ResponseStatusException conflict(String s){return new ResponseStatusException(HttpStatus.CONFLICT,s);}
  private Map<String,Object> lock(long tenant,long id,String code){
    var rows=jdbc.queryForList("SELECT battery_code,lifecycle_status,pre_freeze_status FROM battery_asset WHERE tenant_id=? AND id=? FOR UPDATE",tenant,id);
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Asset missing");
    var row=rows.get(0);
    if(!code.equals(row.get("battery_code")))throw conflict("Asset identity mismatch");
    return row;
  }
  private java.util.List<Map<String,Object>> receipt(long tenant,long risk){return jdbc.queryForList("SELECT * FROM asset_risk_hold WHERE tenant_id=? AND risk_id=?",tenant,risk);}
  private void identity(Map<String,Object> row,long id,String code){
    if(((Number)row.get("battery_id")).longValue()!=id||!code.equals(row.get("battery_code")))throw conflict("Risk identity mismatch");
  }
  private void history(long id,String from,String to,String reason,long operator){
    jdbc.update("INSERT INTO battery_status_history(battery_id,from_status,to_status,reason,operator_id) VALUES(?,?,?,?,?)",id,from,to,reason,operator);
  }
  private Map<String,Object> result(String status){return Map.of("data",Map.of("holdStatus",status));}
  @PostMapping("/{id}/risk-holds") @Transactional
  public Map<String,Object> freeze(@PathVariable long id,@Valid @RequestBody Freeze c){
    var row=lock(c.tenantId(),id,c.batteryCode());var prior=receipt(c.tenantId(),c.riskId());
    if(!prior.isEmpty()){
      var p=prior.get(0);identity(p,id,c.batteryCode());
      if(!c.reason().equals(p.get("freeze_reason"))||((Number)p.get("frozen_by")).longValue()!=c.operatorId())throw conflict("Freeze replay differs");
      return result((String)p.get("status"));
    }
    String status=(String)row.get("lifecycle_status");
    if(!java.util.Set.of("AVAILABLE","IN_SERVICE").contains(status)&&!("FROZEN".equals(status)&&row.get("pre_freeze_status")!=null))throw conflict("Asset cannot be risk-frozen");
    jdbc.update("INSERT INTO asset_risk_hold(tenant_id,risk_id,battery_id,battery_code,freeze_reason,frozen_by,status) VALUES(?,?,?,?,?,?,'ACTIVE')",c.tenantId(),c.riskId(),id,c.batteryCode(),c.reason(),c.operatorId());
    if(!"FROZEN".equals(status)){
      jdbc.update("UPDATE battery_asset SET lifecycle_status='FROZEN',pre_freeze_status=?,version=version+1 WHERE tenant_id=? AND id=?",status,c.tenantId(),id);
      history(id,status,"FROZEN","Risk hold "+c.riskId(),c.operatorId());
    }
    return result("ACTIVE");
  }
  @PostMapping("/{id}/risk-holds/release") @Transactional
  public Map<String,Object> release(@PathVariable long id,@Valid @RequestBody Release c){
    var row=lock(c.tenantId(),id,c.batteryCode());var prior=receipt(c.tenantId(),c.riskId());
    if(prior.isEmpty())throw conflict("Risk hold missing");
    var p=prior.get(0);identity(p,id,c.batteryCode());
    if("RELEASED".equals(p.get("status"))){
      if(((Number)p.get("released_by")).longValue()!=c.operatorId())throw conflict("Release replay differs");
      return result("RELEASED");
    }
    if(!"FROZEN".equals(row.get("lifecycle_status"))||row.get("pre_freeze_status")==null)throw conflict("Managed freeze state inconsistent");
    jdbc.update("UPDATE asset_risk_hold SET status='RELEASED',released_by=?,released_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND risk_id=?",c.operatorId(),c.tenantId(),c.riskId());
    int active=jdbc.queryForObject("SELECT COUNT(*) FROM asset_risk_hold WHERE tenant_id=? AND battery_id=? AND status='ACTIVE'",Integer.class,c.tenantId(),id);
    if(active==0){
      String previous=(String)row.get("pre_freeze_status");
      jdbc.update("UPDATE battery_asset SET lifecycle_status=?,pre_freeze_status=NULL,version=version+1 WHERE tenant_id=? AND id=?",previous,c.tenantId(),id);
      history(id,"FROZEN",previous,"Risk release "+c.riskId(),c.operatorId());
    }
    return result("RELEASED");
  }
}
