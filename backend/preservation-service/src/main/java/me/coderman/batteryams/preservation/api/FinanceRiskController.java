package me.coderman.batteryams.preservation.api;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.util.*;
@RestController
@RequestMapping("/api/v1/risk-events/finance-holds")
public class FinanceRiskController {
  private final JdbcTemplate jdbc;
  private final PreservationWorkflow workflow;
  public FinanceRiskController(JdbcTemplate jdbc,PreservationWorkflow workflow){this.jdbc=jdbc;this.workflow=workflow;}
  public record Hold(@NotNull @Positive Long tenantId,@NotBlank @Size(max=60) String holdRef,@NotNull @Positive Long batteryId,@NotBlank @Size(max=64) String batteryCode,@NotNull Boolean active){}
  @PostMapping
  public Map<String,Object> hold(@Valid @RequestBody Hold c){
    String ref="FIN:"+c.holdRef();
    if(c.active())jdbc.update("INSERT INTO risk_event(tenant_id,risk_no,battery_id,battery_code,risk_type,severity,source,source_ref,description,reported_by) VALUES(?,?,?,?,'ARREARS','HIGH','SYSTEM',?,'Overdue rental balance',1) ON DUPLICATE KEY UPDATE id=id",c.tenantId(),"RK"+UUID.randomUUID().toString().replace("-","").substring(0,18).toUpperCase(),c.batteryId(),c.batteryCode(),ref);
    var rows=jdbc.queryForList("SELECT id,battery_id,battery_code FROM risk_event WHERE tenant_id=? AND source='SYSTEM' AND source_ref=?",c.tenantId(),ref);
    if(rows.isEmpty()){
      if(!c.active())return Map.of("data",Map.of("status","RESOLVED"));
      throw new IllegalStateException("Risk missing");
    }
    var r=rows.get(0);
    if(((Number)r.get("battery_id")).longValue()!=c.batteryId()||!c.batteryCode().equals(r.get("battery_code")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Hold identity mismatch");
    long id=((Number)r.get("id")).longValue();
    var state=workflow.detail(c.tenantId(),id);
    if(c.active()){
      if("OPEN".equals(state.get("status")))state=workflow.freeze(id,new PreservationController.FreezeRequest(c.tenantId(),"Overdue rental balance",1L));
      else if("FREEZING".equals(state.get("status")))state=workflow.advance(c.tenantId(),id);
    }else{
      if("FREEZING".equals(state.get("status")))state=workflow.advance(c.tenantId(),id);
      if(Set.of("OPEN","FROZEN","RESOLVING").contains(state.get("status")))state=workflow.resolve(id,new PreservationController.ResolveRequest(c.tenantId(),1L));
    }
    return Map.of("data",state);
  }
}
