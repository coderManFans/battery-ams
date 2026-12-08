package me.coderman.batteryams.workorder.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.stereotype.Service;
import org.springframework.scheduling.annotation.Scheduled;
import java.util.*;

@Service
public class WorkOrderWorkflow {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final RestClient asset,preservation;
  public WorkOrderWorkflow(JdbcTemplate jdbc,TransactionTemplate tx,@Value("${ASSET_SERVICE_URL:http://localhost:8081}") String assetUrl,@Value("${PRESERVATION_SERVICE_URL:http://localhost:8084}") String preservationUrl){
    this.jdbc=jdbc;this.tx=tx;asset=client(assetUrl);preservation=client(preservationUrl);
  }
  private static RestClient client(String url){var f=new SimpleClientHttpRequestFactory();f.setConnectTimeout(2000);f.setReadTimeout(15000);return RestClient.builder().baseUrl(url).requestFactory(f).build();}
  private ResponseStatusException conflict(String s){return new ResponseStatusException(HttpStatus.CONFLICT,s);}
  private ResponseStatusException bad(String s){return new ResponseStatusException(HttpStatus.BAD_REQUEST,s);}
  private Map<String,Object> one(List<Map<String,Object>> rows){if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Work order not found");return rows.get(0);}
  private long num(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
  private boolean same(Map<String,Object> row,String key,Long n){return n==null?row.get(key)==null:row.get(key) instanceof Number v&&v.longValue()==n;}
  private boolean managed(String type){return Set.of("REPAIR","INSPECTION","MAINTENANCE").contains(type);}
  private boolean managed(Map<String,Object> row){return managed((String)row.get("work_order_type"));}
  private Map<String,Object> lock(long tenant,long id){return one(jdbc.queryForList("SELECT * FROM work_order WHERE tenant_id=? AND id=? FOR UPDATE",tenant,id));}
  public Map<String,Object> detail(long tenant,long id){return one(jdbc.queryForList(WorkOrderController.VIEW+" WHERE tenant_id=? AND id=?",tenant,id));}
  private void log(long tenant,long id,String action,String from,String to,String comment,long operator){jdbc.update("INSERT INTO work_order_log(tenant_id,work_order_id,action,from_status,to_status,comment,operator_id) VALUES(?,?,?,?,?,?,?)",tenant,id,action,from,to,comment,operator);}
  private JsonNode data(JsonNode body){if(body==null||!body.path("data").isObject())throw new IllegalStateException("Invalid participant response");return body.path("data");}
  private JsonNode read(RestClient client,String url,Object... args){return data(client.get().uri(url,args).retrieve().body(JsonNode.class));}
  private void validateIdentity(WorkOrderController.CreateRequest r){
    if(r.batteryId()==null||r.batteryCode()==null||r.batteryCode().isBlank()||r.requestId()==null||r.requestId().isBlank())throw bad("Managed work requires batteryId, batteryCode and requestId");
    try{
      var a=read(asset,"/api/v1/assets/{id}?tenantId={t}",r.batteryId(),r.tenantId());
      if(a.path("id").asLong(-1)!=r.batteryId()||a.path("tenantId").asLong(-1)!=r.tenantId()||!r.batteryCode().equals(a.path("batteryCode").asText()))throw conflict("Asset identity mismatch");
      if(r.linkedRiskId()!=null){
        var risk=read(preservation,"/api/v1/risk-events/{id}?tenantId={t}",r.linkedRiskId(),r.tenantId());
        if(risk.path("riskEventId").asLong(-1)!=r.linkedRiskId()||risk.path("batteryId").asLong(-1)!=r.batteryId()||!r.batteryCode().equals(risk.path("batteryCode").asText()))throw conflict("Linked risk identity mismatch");
      }
    }catch(HttpClientErrorException e){throw conflict("Asset or risk not found/eligible");}
    catch(RestClientException|IllegalStateException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Identity service unavailable",e);}
  }
  private List<Map<String,Object>> byRequest(WorkOrderController.CreateRequest r,boolean locking){return jdbc.queryForList("SELECT * FROM work_order WHERE tenant_id=? AND request_id=?"+(locking?" FOR UPDATE":""),r.tenantId(),r.requestId());}
  private long replay(WorkOrderController.CreateRequest r,Map<String,Object> row){
    Object due=row.get("due_at");String stored=due==null?null:due instanceof java.sql.Timestamp t?t.toLocalDateTime().toString():due.toString();
    String requested=r.dueAt()==null?null:r.dueAt().truncatedTo(java.time.temporal.ChronoUnit.MILLIS).toString();
    if(!Objects.equals(r.type(),row.get("work_order_type"))||!same(row,"battery_id",r.batteryId())||!Objects.equals(r.batteryCode(),row.get("battery_code"))||!Objects.equals(r.title(),row.get("title"))||!Objects.equals(r.description(),row.get("description"))||!Objects.equals(r.priority(),row.get("priority"))||!same(row,"reporter_id",r.reporterId())||!same(row,"linked_risk_id",r.linkedRiskId())||!Objects.equals(stored,requested))throw conflict("Create replay parameters differ");
    return num(row,"id");
  }
  public Map<String,Object> create(WorkOrderController.CreateRequest r){
    if(!Set.of("REPAIR","INSPECTION","MAINTENANCE","EXCEPTION").contains(r.type())||!Set.of("LOW","NORMAL","HIGH","URGENT").contains(r.priority()))throw bad("Unsupported work order type/priority");
    if(r.requestId()!=null&&!r.requestId().isBlank()){var prior=byRequest(r,false);if(!prior.isEmpty())return detail(r.tenantId(),replay(r,prior.get(0)));}
    if(managed(r.type()))validateIdentity(r);
    else if(r.linkedRiskId()!=null)throw bad("Linked risk requires managed order");
    Long id=tx.execute(s->{
      String no="WO"+UUID.randomUUID().toString().replace("-","").substring(0,18).toUpperCase();
      try{
        jdbc.update("INSERT INTO work_order(tenant_id,work_order_no,work_order_type,battery_id,battery_code,title,description,priority,status,reporter_id,due_at,request_id,linked_risk_id) VALUES(?,?,?,?,?,?,?,?,'PENDING',?,?,?,?)",r.tenantId(),no,r.type(),r.batteryId(),r.batteryCode(),r.title(),r.description(),r.priority(),r.reporterId(),r.dueAt()==null?null:r.dueAt().truncatedTo(java.time.temporal.ChronoUnit.MILLIS),r.requestId()==null||r.requestId().isBlank()?null:r.requestId(),r.linkedRiskId());
      }catch(org.springframework.dao.DuplicateKeyException e){
        if(r.requestId()==null||r.requestId().isBlank())throw e;
        var prior=byRequest(r,true);if(prior.isEmpty())throw e;return replay(r,prior.get(0));
      }
      long newId=jdbc.queryForObject("SELECT id FROM work_order WHERE tenant_id=? AND work_order_no=?",Long.class,r.tenantId(),no);
      log(r.tenantId(),newId,"CREATED",null,"PENDING","Created",r.reporterId());return newId;
    });
    return detail(r.tenantId(),id);
  }
  public Map<String,Object> assign(long id,WorkOrderController.AssignRequest r){
    tx.executeWithoutResult(s->{
      var row=lock(r.tenantId(),id);String from=(String)row.get("status");
      if(!Set.of("PENDING","ASSIGNED").contains(from))throw conflict("Cannot assign in current status");
      jdbc.update("UPDATE work_order SET assignee_id=?,status='ASSIGNED',version=version+1 WHERE tenant_id=? AND id=?",r.assigneeId(),r.tenantId(),id);
      log(r.tenantId(),id,"ASSIGNED",from,"ASSIGNED",r.comment(),r.operatorId());
    });return detail(r.tenantId(),id);
  }
  static boolean allowed(String from,String to){return switch(from){case "PENDING"->List.of("CANCELLED").contains(to);case "ASSIGNED"->List.of("ACCEPTED","CANCELLED").contains(to);case "ACCEPTED"->List.of("IN_PROGRESS","CANCELLED").contains(to);case "IN_PROGRESS"->List.of("WAITING_REVIEW","CANCELLED").contains(to);case "WAITING_REVIEW"->List.of("COMPLETED","IN_PROGRESS").contains(to);default->false;};}
  private void move(long tenant,long id,Map<String,Object> row,String to,String action,String comment,long actor){
    if(jdbc.update("UPDATE work_order SET status=?,version=version+1,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=? AND version=?",to,tenant,id,num(row,"version"))!=1)throw conflict("Version conflict");
    log(tenant,id,action,(String)row.get("status"),to,comment,actor);
  }
  private void assignee(Map<String,Object> row,long actor){if(!same(row,"assignee_id",actor))throw conflict("Only assigned executor may perform action");}
  private void reviewer(Map<String,Object> row,long actor){if(same(row,"assignee_id",actor))throw conflict("Independent reviewer required");}
  public Map<String,Object> transition(long id,WorkOrderController.TransitionRequest r){
    tx.executeWithoutResult(s->{
      var row=lock(r.tenantId(),id);String from=(String)row.get("status"),to=r.toStatus();
      if(!managed(row)){
        if(!allowed(from,to))throw conflict("Illegal transition");
        move(r.tenantId(),id,row,to,"STATUS_CHANGED",r.comment(),r.operatorId());return;
      }
      if("IN_PROGRESS".equals(to)&&Set.of("STARTING","IN_PROGRESS").contains(from)){
        assignee(row,r.operatorId());if(!same(row,"started_by",r.operatorId()))throw conflict("Start replay differs");return;
      }
      if("COMPLETED".equals(to)&&Set.of("COMPLETING","COMPLETED").contains(from)){
        if(!same(row,"reviewed_by",r.operatorId())||r.resultId()==null||!same(row,"current_result_id",r.resultId()))throw conflict("Review replay differs");return;
      }
      if(!allowed(from,to))throw conflict("Illegal transition");
      if("CANCELLED".equals(to)&&!Set.of("PENDING","ASSIGNED","ACCEPTED").contains(from))throw conflict("Cannot cancel after managed work starts");
      if("ACCEPTED".equals(to))assignee(row,r.operatorId());
      if("ACCEPTED".equals(from)&&"IN_PROGRESS".equals(to)){
        assignee(row,r.operatorId());
        jdbc.update("UPDATE work_order SET started_by=?,last_error=NULL WHERE tenant_id=? AND id=?",r.operatorId(),r.tenantId(),id);
        move(r.tenantId(),id,row,"STARTING","START_REQUESTED",r.comment(),r.operatorId());return;
      }
      if("WAITING_REVIEW".equals(to))throw conflict("Submit structured execution result");
      if("WAITING_REVIEW".equals(from)){
        reviewer(row,r.operatorId());
        if(r.resultId()==null||!same(row,"current_result_id",r.resultId()))throw conflict("Review must reference current execution result");
        if(r.comment()==null||r.comment().isBlank())throw bad("Review comment required");
        var result=one(jdbc.queryForList("SELECT * FROM work_order_result WHERE tenant_id=? AND work_order_id=? AND id=? FOR UPDATE",r.tenantId(),id,row.get("current_result_id")));
        boolean approve="COMPLETED".equals(to);
        if(approve&&!"PASS".equals(result.get("result")))throw conflict("Only PASS result can be approved");
        if(jdbc.update("UPDATE work_order_result SET review_status=?,reviewed_by=?,review_comment=?,reviewed_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=? AND review_status='PENDING'",approve?"APPROVED":"REJECTED",r.operatorId(),r.comment(),r.tenantId(),num(result,"id"))!=1)throw conflict("Result already reviewed");
        jdbc.update("UPDATE work_order SET reviewed_by=?,last_error=NULL,current_result_id=? WHERE tenant_id=? AND id=?",approve?r.operatorId():null,approve?num(result,"id"):null,r.tenantId(),id);
        move(r.tenantId(),id,row,approve?"COMPLETING":"IN_PROGRESS",approve?"REVIEW_APPROVED":"REVIEW_REJECTED",r.comment(),r.operatorId());return;
      }
      move(r.tenantId(),id,row,to,"STATUS_CHANGED",r.comment(),r.operatorId());
    });
    return advance(r.tenantId(),id);
  }
  public Map<String,Object> submit(long id,WorkOrderController.ResultRequest r){
    if(!Set.of("PASS","ATTENTION","FAIL").contains(r.result()))throw bad("Unsupported result");
    return tx.execute(s->{
      var row=lock(r.tenantId(),id);
      if(!managed(row))throw conflict("Structured result requires managed work");
      assignee(row,r.operatorId());
      var prior=jdbc.queryForList("SELECT * FROM work_order_result WHERE tenant_id=? AND work_order_id=? AND request_id=?",r.tenantId(),id,r.requestId());
      if(!prior.isEmpty()){
        var result=prior.get(0);
        if(!Objects.equals(r.result(),result.get("result"))||!Objects.equals(r.findings(),result.get("findings"))||!Objects.equals(r.workPerformed(),result.get("work_performed"))||!same(result,"operator_id",r.operatorId()))throw conflict("Result replay differs");
        return Map.of("resultId",num(result,"id"),"status","WAITING_REVIEW");
      }
      if(!"IN_PROGRESS".equals(row.get("status")))throw conflict("Work order not in progress");
      jdbc.update("INSERT INTO work_order_result(tenant_id,work_order_id,request_id,result,findings,work_performed,operator_id) VALUES(?,?,?,?,?,?,?)",r.tenantId(),id,r.requestId(),r.result(),r.findings(),r.workPerformed(),r.operatorId());
      long resultId=jdbc.queryForObject("SELECT LAST_INSERT_ID()",Long.class);
      jdbc.update("UPDATE work_order SET current_result_id=? WHERE tenant_id=? AND id=?",resultId,r.tenantId(),id);
      move(r.tenantId(),id,row,"WAITING_REVIEW","RESULT_SUBMITTED",r.result(),r.operatorId());
      return Map.of("resultId",resultId,"status","WAITING_REVIEW");
    });
  }
  public Map<String,Object> advance(long tenant,long id){
    tx.executeWithoutResult(s->{
      var row=lock(tenant,id);String status=(String)row.get("status");
      if(!Set.of("STARTING","COMPLETING").contains(status))return;
      boolean starting=status.equals("STARTING");long actor=num(row,starting?"started_by":"reviewed_by");
      try{
        var reply=data(preservation.post().uri("/api/v1/risk-events/workorder-hold"+(starting?"":"/release")).body(Map.of("tenantId",tenant,"workOrderNo",row.get("work_order_no"),"batteryId",num(row,"battery_id"),"batteryCode",row.get("battery_code"),"operatorId",actor)).retrieve().body(JsonNode.class));
        long risk=reply.path("riskId").asLong(-1);String rs=reply.path("riskStatus").asText("");
        if(risk<=0||(row.get("hold_risk_id")!=null&&!same(row,"hold_risk_id",risk)))throw new IllegalStateException("Risk receipt mismatch");
        boolean done=starting?"FROZEN".equals(rs):"RESOLVED".equals(rs);
        jdbc.update("UPDATE work_order SET hold_risk_id=?,last_error=?,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",risk,done?null:"Awaiting confirmed "+(starting?"hold":"release"),tenant,id);
        if(done)move(tenant,id,row,starting?"IN_PROGRESS":"COMPLETED",starting?"HOLD_CONFIRMED":"RELEASE_CONFIRMED",null,actor);
      }catch(RestClientException|IllegalStateException e){
        String err=e instanceof RestClientResponseException re?"Preservation HTTP "+re.getStatusCode().value():"Preservation unavailable or invalid receipt";
        jdbc.update("UPDATE work_order SET last_error=?,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",err,tenant,id);
      }
    });return detail(tenant,id);
  }
  @Scheduled(fixedDelayString="${workorder.retry-delay-ms:5000}")
  public void resumePending(){
    for(var row:jdbc.queryForList("SELECT tenant_id,id FROM work_order WHERE status IN ('STARTING','COMPLETING') ORDER BY workflow_updated_at,id LIMIT 20")){
      try{advance(num(row,"tenant_id"),num(row,"id"));}
      catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(WorkOrderWorkflow.class).warn("Work order retry failed: {}",row.get("id"),e);}
    }
  }
}
