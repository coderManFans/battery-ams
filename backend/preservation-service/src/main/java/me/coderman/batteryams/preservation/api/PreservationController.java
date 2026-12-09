package me.coderman.batteryams.preservation.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1")
public class PreservationController {
  private final JdbcTemplate jdbc;
  private final PreservationWorkflow workflow;
  public PreservationController(JdbcTemplate jdbc,PreservationWorkflow workflow){this.jdbc=jdbc;this.workflow=workflow;}

  @GetMapping("/risk-events")
  public Map<String,Object> risks(@RequestParam(defaultValue="1") long tenantId,@RequestParam(required=false) String status,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){
    if(page<1||size<1||size>200)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"分页参数无效");
    String where=" WHERE tenant_id=?"+(status==null||status.isBlank()?"":" AND status=?");
    Object[] args=status==null||status.isBlank()?new Object[]{tenantId}:new Object[]{tenantId,status};
    Long total=jdbc.queryForObject("SELECT COUNT(*) FROM risk_event"+where,args,Long.class);
    var rows=jdbc.queryForList("SELECT id,risk_no AS riskNo,battery_id AS batteryId,battery_code AS batteryCode,risk_type AS riskType,severity,source,source_ref AS sourceRef,description,status,last_error AS lastError,reported_by AS reportedBy,created_at AS createdAt FROM risk_event"+where+" ORDER BY created_at DESC LIMIT ? OFFSET ?",append(args,size,(page-1)*size));
    return Map.of("data",rows,"page",page,"size",size,"total",total==null?0:total);
  }

  @PostMapping("/risk-events") @ResponseStatus(HttpStatus.CREATED) @Transactional
  public Map<String,Object> createRisk(@Valid @RequestBody RiskRequest r){
    if(!List.of("LOW","MEDIUM","HIGH","CRITICAL").contains(r.severity()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"风险等级无效");
    if(!List.of("BMS","MANUAL","INSPECTION","SYSTEM").contains(r.source()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"风险来源无效");
    String no="RK"+UUID.randomUUID().toString().replace("-","").substring(0,18).toUpperCase();
    jdbc.update("INSERT INTO risk_event(tenant_id,risk_no,battery_id,battery_code,risk_type,severity,source,description,reported_by) VALUES(?,?,?,?,?,?,?,?,?)",r.tenantId(),no,r.batteryId(),r.batteryCode(),r.riskType(),r.severity(),r.source(),r.description(),r.reportedBy());
    long id=jdbc.queryForObject("SELECT id FROM risk_event WHERE tenant_id=? AND risk_no=?",Long.class,r.tenantId(),no);
    return Map.of("data",Map.of("id",id,"riskNo",no,"status","OPEN"));
  }

  @GetMapping("/risk-events/{id}")
  public Map<String,Object> risk(@PathVariable long id,@RequestParam long tenantId){return Map.of("data",workflow.detail(tenantId,id));}

  @PostMapping("/risk-events/{id}/freeze")
  public org.springframework.http.ResponseEntity<Map<String,Object>> freeze(@PathVariable long id,@Valid @RequestBody FreezeRequest r){
    requirePublicRisk(r.tenantId(),id);
    return response(workflow.freeze(id,r));
  }

  @PostMapping("/risk-events/{id}/resolve")
  public org.springframework.http.ResponseEntity<Map<String,Object>> resolve(@PathVariable long id,@Valid @RequestBody ResolveRequest r){
    requirePublicRisk(r.tenantId(),id);
    return response(workflow.resolve(id,r));
  }

  @PostMapping("/risk-events/{id}/retry")
  public org.springframework.http.ResponseEntity<Map<String,Object>> retry(@PathVariable long id,@Valid @RequestBody RetryRequest r){
    return response(workflow.advance(r.tenantId(),id));
  }

  private void requirePublicRisk(long tenant,long id){
    var row=workflow.detail(tenant,id);
    if("SYSTEM".equals(row.get("source")) && (String.valueOf(row.get("sourceRef")).startsWith("WO:")||String.valueOf(row.get("sourceRef")).startsWith("FIN:")))
      throw new ResponseStatusException(HttpStatus.CONFLICT,"Source service owns this hold");
  }

  private org.springframework.http.ResponseEntity<Map<String,Object>> response(Map<String,Object> row){
    return org.springframework.http.ResponseEntity.status(java.util.Set.of("FREEZING","RESOLVING").contains(row.get("status"))?202:200).body(Map.of("data",row));
  }

  @PostMapping("/inspections") @ResponseStatus(HttpStatus.CREATED)
  public Map<String,Object> inspect(@Valid @RequestBody InspectionRequest r){
    if(!List.of("PASS","ATTENTION","FAIL").contains(r.result()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"检查结果无效");
    jdbc.update("INSERT INTO inspection_record(tenant_id,battery_id,battery_code,inspection_type,result,findings,inspected_by) VALUES(?,?,?,?,?,?,?)",r.tenantId(),r.batteryId(),r.batteryCode(),r.inspectionType(),r.result(),r.findings(),r.inspectedBy());
    return Map.of("data",Map.of("batteryId",r.batteryId(),"batteryCode",r.batteryCode(),"result",r.result()));
  }

  @GetMapping("/inspections")
  public Map<String,Object> inspections(@RequestParam(defaultValue="1") long tenantId,@RequestParam(required=false) String batteryCode){
    if(batteryCode==null||batteryCode.isBlank())return Map.of("data",jdbc.queryForList("SELECT id,battery_id AS batteryId,battery_code AS batteryCode,inspection_type AS inspectionType,result,findings,inspected_by AS inspectedBy,inspected_at AS inspectedAt FROM inspection_record WHERE tenant_id=? ORDER BY inspected_at DESC LIMIT 200",tenantId));
    return Map.of("data",jdbc.queryForList("SELECT id,battery_id AS batteryId,battery_code AS batteryCode,inspection_type AS inspectionType,result,findings,inspected_by AS inspectedBy,inspected_at AS inspectedAt FROM inspection_record WHERE tenant_id=? AND battery_code=? ORDER BY inspected_at DESC LIMIT 200",tenantId,batteryCode));
  }

  private Object[] append(Object[] a,Object... b){Object[] c=java.util.Arrays.copyOf(a,a.length+b.length);System.arraycopy(b,0,c,a.length,b.length);return c;}
  public record RiskRequest(@NotNull Long tenantId,Long batteryId,String batteryCode,@NotBlank String riskType,@NotBlank String severity,@NotBlank String source,@NotBlank String description,@NotNull Long reportedBy){}
  public record FreezeRequest(@NotNull @jakarta.validation.constraints.Positive Long tenantId,@NotBlank @jakarta.validation.constraints.Size(max=500) String reason,@NotNull @jakarta.validation.constraints.Positive Long operatorId){}
  public record ResolveRequest(@NotNull @jakarta.validation.constraints.Positive Long tenantId,@NotNull @jakarta.validation.constraints.Positive Long operatorId){}
  public record RetryRequest(@NotNull @jakarta.validation.constraints.Positive Long tenantId){}
  public record InspectionRequest(@NotNull Long tenantId,@NotNull Long batteryId,@NotBlank String batteryCode,@NotBlank String inspectionType,@NotBlank String result,String findings,@NotNull Long inspectedBy){}
}
