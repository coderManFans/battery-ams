package me.coderman.batteryams.preservation.api;

import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.Set;

@Service
public class PreservationWorkflow {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final RestClient asset,warehouse;
  public PreservationWorkflow(JdbcTemplate jdbc,TransactionTemplate tx,@Value("${ASSET_SERVICE_URL:http://localhost:8081}") String assetUrl,@Value("${WAREHOUSE_SERVICE_URL:http://localhost:8082}") String warehouseUrl){
    this.jdbc=jdbc;this.tx=tx;asset=client(assetUrl);warehouse=client(warehouseUrl);
  }
  private static RestClient client(String url){
    var factory=new SimpleClientHttpRequestFactory();factory.setConnectTimeout(2000);factory.setReadTimeout(4000);
    return RestClient.builder().baseUrl(url).requestFactory(factory).build();
  }
  private long number(Map<String,Object> row,String key){return ((Number)row.get(key)).longValue();}
  private ResponseStatusException conflict(String s){return new ResponseStatusException(HttpStatus.CONFLICT,s);}
  private Map<String,Object> lock(long tenant,long id){
    var rows=jdbc.queryForList("SELECT * FROM risk_event WHERE tenant_id=? AND id=? FOR UPDATE",tenant,id);
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Risk not found");
    return rows.get(0);
  }
  private Map<String,Object> freezeRecord(long tenant,long risk){
    var rows=jdbc.queryForList("SELECT * FROM asset_freeze_record WHERE tenant_id=? AND risk_event_id=?",tenant,risk);
    if(rows.size()!=1)throw new IllegalStateException("Freeze record missing");
    return rows.get(0);
  }
  public Map<String,Object> detail(long tenant,long id){
    var rows=jdbc.queryForList("SELECT id AS riskEventId,risk_no AS riskNo,battery_id AS batteryId,battery_code AS batteryCode,risk_type AS riskType,severity,source,source_ref AS sourceRef,description,status,last_error AS lastError,resolved_by AS resolvedBy,resolved_at AS resolvedAt FROM risk_event WHERE tenant_id=? AND id=?",tenant,id);
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Risk not found");
    var result=rows.get(0);
    result.put("freezeRecords",jdbc.queryForList("SELECT id,status,freeze_reason AS reason,frozen_by AS frozenBy,frozen_at AS frozenAt,released_by AS releasedBy,released_at AS releasedAt FROM asset_freeze_record WHERE tenant_id=? AND risk_event_id=?",tenant,id));
    return result;
  }
  private JsonNode data(JsonNode response){
    if(response==null||!response.path("data").isObject())throw new IllegalStateException("Invalid participant response");
    return response.path("data");
  }
  private String eligibleAsset(long tenant,long id,String code){
    try{
      var row=data(asset.get().uri("/api/v1/assets/{id}?tenantId={tenant}",id,tenant).retrieve().body(JsonNode.class));
      String actual=row.path("batteryCode").asText("");
      String status=row.path("status").asText("");
      if(row.path("id").asLong(-1)!=id||row.path("tenantId").asLong(-1)!=tenant||actual.isBlank()||(code!=null&&!code.isBlank()&&!code.equals(actual))||
          (!Set.of("AVAILABLE","IN_SERVICE").contains(status)&&!("FROZEN".equals(status)&&Set.of("AVAILABLE","IN_SERVICE").contains(row.path("preFreezeStatus").asText("")))))throw conflict("Asset not eligible for managed freeze");
      return actual;
    }catch(HttpClientErrorException e){throw conflict("Asset identity or eligibility rejected");}
    catch(RestClientException|IllegalStateException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Asset service unavailable",e);}
  }
  public Map<String,Object> freeze(long id,PreservationController.FreezeRequest r){
    tx.executeWithoutResult(s->{
      var row=lock(r.tenantId(),id);
      if(!"OPEN".equals(row.get("status"))){
        if(!Set.of("FREEZING","FROZEN","RESOLVING","RESOLVED").contains(row.get("status")))throw conflict("Risk not open");
        var records=jdbc.queryForList("SELECT * FROM asset_freeze_record WHERE tenant_id=? AND risk_event_id=?",r.tenantId(),id);
        if(records.size()!=1||!r.reason().equals(records.get(0).get("freeze_reason"))||number(records.get(0),"frozen_by")!=r.operatorId())throw conflict("Freeze replay differs");
        return;
      }
      if(row.get("battery_id")==null)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Risk has no battery");
      long battery=number(row,"battery_id");
      String code=eligibleAsset(r.tenantId(),battery,(String)row.get("battery_code"));
      jdbc.update("INSERT INTO asset_freeze_record(tenant_id,battery_id,battery_code,risk_event_id,freeze_reason,status,frozen_by) VALUES(?,?,?,?,?,'PENDING',?)",r.tenantId(),battery,code,id,r.reason(),r.operatorId());
      jdbc.update("UPDATE risk_event SET battery_code=?,status='FREEZING',last_error=NULL,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",code,r.tenantId(),id);
    });
    return advance(r.tenantId(),id);
  }
  public Map<String,Object> resolve(long id,PreservationController.ResolveRequest r){
    tx.executeWithoutResult(s->{
      var row=lock(r.tenantId(),id);
      String status=(String)row.get("status");
      if(Set.of("RESOLVING","RESOLVED").contains(status)){
        if(row.get("resolved_by")==null||number(row,"resolved_by")!=r.operatorId())throw conflict("Resolve replay differs");
        return;
      }
      if("OPEN".equals(status)){
        jdbc.update("UPDATE risk_event SET status='RESOLVED',resolved_by=?,resolved_at=CURRENT_TIMESTAMP(3),last_error=NULL,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",r.operatorId(),r.tenantId(),id);
        return;
      }
      if(!"FROZEN".equals(status))throw conflict("Risk freeze is not confirmed");
      jdbc.update("UPDATE asset_freeze_record SET status='RELEASING',released_by=? WHERE tenant_id=? AND risk_event_id=? AND status='ACTIVE'",r.operatorId(),r.tenantId(),id);
      jdbc.update("UPDATE risk_event SET status='RESOLVING',resolved_by=?,last_error=NULL,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",r.operatorId(),r.tenantId(),id);
    });
    return advance(r.tenantId(),id);
  }
  private void command(RestClient client,String path,Map<String,Object> body,String expected){
    var response=data(client.post().uri(path).body(body).retrieve().body(JsonNode.class));
    if(!expected.equals(response.path("holdStatus").asText()))throw new IllegalStateException("Participant hold receipt mismatch");
  }
  public Map<String,Object> advance(long tenant,long id){
    tx.executeWithoutResult(s->{
      var row=lock(tenant,id);String status=(String)row.get("status");
      if(!Set.of("FREEZING","RESOLVING").contains(status))return;
      var f=freezeRecord(tenant,id);long battery=number(f,"battery_id");String code=(String)f.get("battery_code");
      var gate=Map.<String,Object>of("tenantId",tenant,"riskId",id,"batteryId",battery,"batteryCode",code);
      String path="/api/v1/assets/"+battery+"/risk-holds";
      try{
        if("FREEZING".equals(status)){
          command(warehouse,"/api/v1/warehouses/risk-holds",gate,"ACTIVE");
          command(asset,path,Map.of("tenantId",tenant,"riskId",id,"batteryCode",code,"reason",f.get("freeze_reason"),"operatorId",number(f,"frozen_by")),"ACTIVE");
          jdbc.update("UPDATE asset_freeze_record SET status='ACTIVE',frozen_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND risk_event_id=?",tenant,id);
          jdbc.update("UPDATE risk_event SET status='FROZEN',last_error=NULL,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",tenant,id);
        }else{
          command(asset,path+"/release",Map.of("tenantId",tenant,"riskId",id,"batteryCode",code,"operatorId",number(row,"resolved_by")),"RELEASED");
          command(warehouse,"/api/v1/warehouses/risk-holds/release",gate,"RELEASED");
          jdbc.update("UPDATE asset_freeze_record SET status='RELEASED',released_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND risk_event_id=?",tenant,id);
          jdbc.update("UPDATE risk_event SET status='RESOLVED',resolved_at=CURRENT_TIMESTAMP(3),last_error=NULL,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",tenant,id);
        }
      }catch(RestClientException|IllegalStateException e){
        String error=e instanceof RestClientResponseException resp?"Participant HTTP "+resp.getStatusCode().value():"Participant unavailable or receipt mismatch";
        jdbc.update("UPDATE risk_event SET last_error=?,workflow_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",error,tenant,id);
      }
    });
    return detail(tenant,id);
  }
  @Scheduled(fixedDelayString="${preservation.retry-delay-ms:5000}")
  public void resumePending(){
    for(var row:jdbc.queryForList("SELECT tenant_id,id FROM risk_event WHERE status IN ('FREEZING','RESOLVING') ORDER BY workflow_updated_at,id LIMIT 20")){
      try{advance(number(row,"tenant_id"),number(row,"id"));}
      catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(PreservationWorkflow.class).warn("Risk retry failed: {}",row.get("id"),e);}
    }
  }
}
