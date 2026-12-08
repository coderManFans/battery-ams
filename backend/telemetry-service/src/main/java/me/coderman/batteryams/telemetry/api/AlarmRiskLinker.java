package me.coderman.batteryams.telemetry.api;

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
public class AlarmRiskLinker {
  private final JdbcTemplate jdbc;
  private final TransactionTemplate tx;
  private final RestClient preservation;
  public AlarmRiskLinker(JdbcTemplate jdbc,TransactionTemplate tx,@Value("${PRESERVATION_SERVICE_URL:http://localhost:8084}") String url){
    this.jdbc=jdbc;this.tx=tx;
    var f=new SimpleClientHttpRequestFactory();f.setConnectTimeout(2000);f.setReadTimeout(12000);
    preservation=RestClient.builder().baseUrl(url).requestFactory(f).build();
  }
  public Map<String,Object> detail(long tenant,long id){
    var rows=jdbc.queryForList("SELECT id,alarm_no AS alarmNo,battery_code AS batteryCode,alarm_type AS alarmType,severity,metric_value AS metricValue,threshold_value AS thresholdValue,description,status,reported_at AS reportedAt,risk_id AS riskId,risk_link_status AS riskLinkStatus,risk_status_snapshot AS riskStatusSnapshot,risk_link_error AS riskLinkError FROM telemetry_alarm WHERE tenant_id=? AND id=?",tenant,id);
    if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Alarm not found");
    return rows.get(0);
  }
  public Map<String,Object> advance(long tenant,long id){
    tx.executeWithoutResult(s->{
      var rows=jdbc.queryForList("SELECT * FROM telemetry_alarm WHERE tenant_id=? AND id=? FOR UPDATE",tenant,id);
      if(rows.isEmpty())throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Alarm not found");
      var row=rows.get(0);
      if(!"PENDING".equals(row.get("risk_link_status")))return;
      try{
        JsonNode reply=preservation.post().uri("/api/v1/risk-events/telemetry-link").body(Map.of("tenantId",tenant,"alarmNo",row.get("alarm_no"),"batteryCode",row.get("battery_code"),"alarmType",row.get("alarm_type"),"severity",row.get("severity"),"description",row.get("description"))).retrieve().body(JsonNode.class);
        if(reply==null)throw new IllegalStateException("Missing risk receipt");
        long riskId=reply.path("data").path("riskId").asLong(-1);
        String riskStatus=reply.path("data").path("riskStatus").asText("");
        if(riskId<=0||!Set.of("OPEN","FREEZING","FROZEN","RESOLVING","RESOLVED").contains(riskStatus)||(row.get("risk_id")!=null&&((Number)row.get("risk_id")).longValue()!=riskId))throw new IllegalStateException("Invalid risk receipt");
        boolean complete="HIGH".equals(row.get("severity"))||Set.of("FROZEN","RESOLVED").contains(riskStatus);
        jdbc.update("UPDATE telemetry_alarm SET risk_id=?,risk_status_snapshot=?,risk_link_status=?,risk_link_error=?,risk_link_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",riskId,riskStatus,complete?"LINKED":"PENDING",complete?null:"Awaiting confirmed managed freeze",tenant,id);
      }catch(RestClientException|IllegalStateException e){
        String error=e instanceof RestClientResponseException re?"Preservation HTTP "+re.getStatusCode().value():"Preservation unavailable or invalid receipt";
        jdbc.update("UPDATE telemetry_alarm SET risk_link_error=?,risk_link_updated_at=CURRENT_TIMESTAMP(3) WHERE tenant_id=? AND id=?",error,tenant,id);
      }
    });
    return detail(tenant,id);
  }
  @Scheduled(fixedDelayString="${telemetry.risk-retry-ms:5000}")
  public void resumePending(){
    for(var row:jdbc.queryForList("SELECT tenant_id,id FROM telemetry_alarm WHERE risk_link_status='PENDING' ORDER BY risk_link_updated_at,id LIMIT 20")){
      try{advance(((Number)row.get("tenant_id")).longValue(),((Number)row.get("id")).longValue());}
      catch(RuntimeException e){org.slf4j.LoggerFactory.getLogger(AlarmRiskLinker.class).warn("Alarm link retry failed: {}",row.get("id"),e);}
    }
  }
}
