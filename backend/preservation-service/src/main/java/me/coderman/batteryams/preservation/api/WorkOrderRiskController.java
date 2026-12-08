package me.coderman.batteryams.preservation.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/risk-events/workorder-hold")
public class WorkOrderRiskController {
  private final JdbcTemplate jdbc;
  private final PreservationWorkflow workflow;
  public WorkOrderRiskController(JdbcTemplate jdbc,PreservationWorkflow workflow){this.jdbc=jdbc;this.workflow=workflow;}
  public record Command(@NotNull @Positive Long tenantId,@NotBlank @Size(max=40) String workOrderNo,@NotNull @Positive Long batteryId,@NotBlank @Size(max=64) String batteryCode,@NotNull @Positive Long operatorId){}
  private java.util.List<Map<String,Object>> find(Command c){
    return jdbc.queryForList("SELECT id,battery_id,battery_code FROM risk_event WHERE tenant_id=? AND source='SYSTEM' AND source_ref=?",c.tenantId(),"WO:"+c.workOrderNo());
  }
  private long identity(Command c,Map<String,Object> row){
    if(((Number)row.get("battery_id")).longValue()!=c.batteryId()||!c.batteryCode().equals(row.get("battery_code")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Work order hold identity mismatch");
    return ((Number)row.get("id")).longValue();
  }
  private Map<String,Object> result(long id,Map<String,Object> risk){return Map.of("data",Map.of("riskId",id,"riskStatus",risk.get("status")));}
  @PostMapping
  public Map<String,Object> hold(@Valid @RequestBody Command c){
    var rows=find(c);
    if(rows.isEmpty()){
      String no="RK"+UUID.randomUUID().toString().replace("-","").substring(0,18).toUpperCase();
      try{jdbc.update("INSERT INTO risk_event(tenant_id,risk_no,battery_id,battery_code,risk_type,severity,source,source_ref,description,reported_by) VALUES(?,?,?,?,'WORKORDER_HOLD','HIGH','SYSTEM',?,?,?)",c.tenantId(),no,c.batteryId(),c.batteryCode(),"WO:"+c.workOrderNo(),"Managed work order "+c.workOrderNo(),c.operatorId());}
      catch(org.springframework.dao.DuplicateKeyException ex){if(find(c).isEmpty())throw ex;}
      rows=find(c);
    }
    long id=identity(c,rows.get(0));
    // Freeze checks exact asset identity and eligibility before creating the managed hold.
    var risk=workflow.freeze(id,new PreservationController.FreezeRequest(c.tenantId(),"Work order "+c.workOrderNo(),c.operatorId()));
    return result(id,risk);
  }
  @PostMapping("/release")
  public Map<String,Object> release(@Valid @RequestBody Command c){
    var rows=find(c);
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Work order hold missing");
    long id=identity(c,rows.get(0));
    var risk=workflow.detail(c.tenantId(),id);
    if("OPEN".equals(risk.get("status")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Work order hold not confirmed");
    return result(id,workflow.resolve(id,new PreservationController.ResolveRequest(c.tenantId(),c.operatorId())));
  }
}
