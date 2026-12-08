package me.coderman.batteryams.workorder.api;

import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.*;

@RestController
@RequestMapping("/api/v1/work-orders")
public class WorkOrderController {
  private final JdbcTemplate jdbc;
  private final WorkOrderWorkflow workflow;
  public WorkOrderController(JdbcTemplate jdbc,WorkOrderWorkflow workflow){this.jdbc=jdbc;this.workflow=workflow;}
  static final String VIEW="SELECT id,work_order_no AS workOrderNo,work_order_type AS workOrderType,battery_id AS batteryId,battery_code AS batteryCode,title,description,priority,status,assignee_id AS assigneeId,reporter_id AS reporterId,due_at AS dueAt,version,linked_risk_id AS linkedRiskId,hold_risk_id AS holdRiskId,current_result_id AS currentResultId,last_error AS lastError,created_at AS createdAt,updated_at AS updatedAt FROM work_order";

  @GetMapping
  public Map<String,Object> list(@RequestParam(defaultValue="1") long tenantId,@RequestParam(required=false) String status,@RequestParam(required=false) String type,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){
    if(tenantId<=0||page<1||size<1||size>200)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid paging");
    StringBuilder where=new StringBuilder(" WHERE tenant_id=?");var args=new ArrayList<Object>();args.add(tenantId);
    if(status!=null&&!status.isBlank()){where.append(" AND status=?");args.add(status);}
    if(type!=null&&!type.isBlank()){where.append(" AND work_order_type=?");args.add(type);}
    Long total=jdbc.queryForObject("SELECT COUNT(*) FROM work_order"+where,args.toArray(),Long.class);
    args.add(size);args.add((long)(page-1)*size);
    return Map.of("data",jdbc.queryForList(VIEW+where+" ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?",args.toArray()),"page",page,"size",size,"total",total);
  }
  @GetMapping("/{id}")
  public Map<String,Object> detail(@PathVariable long id,@RequestParam(defaultValue="1") long tenantId){
    var row=workflow.detail(tenantId,id);
    return Map.of("data",row,"logs",jdbc.queryForList("SELECT action,from_status AS fromStatus,to_status AS toStatus,comment,operator_id AS operatorId,created_at AS createdAt FROM work_order_log WHERE tenant_id=? AND work_order_id=? ORDER BY id",tenantId,id),
      "results",jdbc.queryForList("SELECT id,request_id AS requestId,result,findings,work_performed AS workPerformed,operator_id AS operatorId,review_status AS reviewStatus,reviewed_by AS reviewedBy,review_comment AS reviewComment,created_at AS createdAt,reviewed_at AS reviewedAt FROM work_order_result WHERE tenant_id=? AND work_order_id=? ORDER BY id",tenantId,id));
  }
  @PostMapping @ResponseStatus(HttpStatus.CREATED)
  public Map<String,Object> create(@Valid @RequestBody CreateRequest r){return Map.of("data",workflow.create(r));}
  @PostMapping("/{id}/assign")
  public Map<String,Object> assign(@PathVariable long id,@Valid @RequestBody AssignRequest r){return Map.of("data",workflow.assign(id,r));}
  @PostMapping("/{id}/transitions")
  public ResponseEntity<Map<String,Object>> transition(@PathVariable long id,@Valid @RequestBody TransitionRequest r){
    var row=workflow.transition(id,r);
    return response(row);
  }
  @PostMapping("/{id}/results")
  public Map<String,Object> result(@PathVariable long id,@Valid @RequestBody ResultRequest r){return Map.of("data",workflow.submit(id,r));}
  @PostMapping("/{id}/retry")
  public ResponseEntity<Map<String,Object>> retry(@PathVariable long id,@Valid @RequestBody RetryRequest r){return response(workflow.advance(r.tenantId(),id));}
  private ResponseEntity<Map<String,Object>> response(Map<String,Object> row){
    return ResponseEntity.status(Set.of("STARTING","COMPLETING").contains(row.get("status"))?202:200).body(Map.of("data",row));
  }
  private boolean allowed(String from,String to){return WorkOrderWorkflow.allowed(from,to);}
  public record CreateRequest(@NotNull @Positive Long tenantId,@NotBlank String type,@Positive Long batteryId,@Size(max=64) String batteryCode,@NotBlank @Size(max=160) String title,String description,@NotBlank String priority,@NotNull @Positive Long reporterId,java.time.LocalDateTime dueAt,@Size(max=64) String requestId,@Positive Long linkedRiskId){}
  public record AssignRequest(@NotNull @Positive Long tenantId,@NotNull @Positive Long assigneeId,@NotNull @Positive Long operatorId,@Size(max=1000) String comment){}
  public record TransitionRequest(@NotNull @Positive Long tenantId,@NotBlank String toStatus,@NotNull @Positive Long operatorId,@Size(max=1000) String comment,@Positive Long resultId){}
  public record ResultRequest(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String requestId,@NotBlank String result,@NotBlank @Size(max=1000) String findings,@NotBlank @Size(max=1000) String workPerformed,@NotNull @Positive Long operatorId){}
  public record RetryRequest(@NotNull @Positive Long tenantId){}
}
