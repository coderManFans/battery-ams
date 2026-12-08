package me.coderman.batteryams.preservation.api;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/risk-events")
public class TelemetryRiskController {
  private final JdbcTemplate jdbc;
  private final PreservationWorkflow workflow;
  private final RestClient asset;
  public TelemetryRiskController(JdbcTemplate jdbc,PreservationWorkflow workflow,@Value("${ASSET_SERVICE_URL:http://localhost:8081}") String assetUrl){
    this.jdbc=jdbc;this.workflow=workflow;
    var f=new SimpleClientHttpRequestFactory();f.setConnectTimeout(2000);f.setReadTimeout(4000);
    asset=RestClient.builder().baseUrl(assetUrl).requestFactory(f).build();
  }
  public record Link(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String alarmNo,@NotBlank @Size(max=64) String batteryCode,@NotBlank @Size(max=32) String alarmType,@NotBlank String severity,@NotBlank @Size(max=500) String description){}
  private java.util.List<Map<String,Object>> existing(Link r){
    return jdbc.queryForList("SELECT id,battery_code,risk_type,severity,description FROM risk_event WHERE tenant_id=? AND source='BMS' AND source_ref=?",r.tenantId(),r.alarmNo());
  }
  @PostMapping("/telemetry-link")
  public Map<String,Object> link(@Valid @RequestBody Link r){
    if(!java.util.Set.of("HIGH","CRITICAL").contains(r.severity()))throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Unsupported risk severity");
    var rows=existing(r);
    if(rows.isEmpty()){
      JsonNode response;
      try{response=asset.get().uri("/api/v1/assets/by-code?tenantId={t}&batteryCode={c}",r.tenantId(),r.batteryCode()).retrieve().body(JsonNode.class);}
      catch(HttpClientErrorException.NotFound e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Linked asset not found",e);}
      catch(RestClientException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Asset lookup failed",e);}
      if(response==null||response.path("data").path("tenantId").asLong(-1)!=r.tenantId()||!r.batteryCode().equals(response.path("data").path("batteryCode").asText())||response.path("data").path("id").asLong(-1)<=0)throw new ResponseStatusException(HttpStatus.CONFLICT,"Linked asset identity mismatch");
      long battery=response.path("data").path("id").asLong();
      String no="RK"+UUID.randomUUID().toString().replace("-","").substring(0,18).toUpperCase();
      try{jdbc.update("INSERT INTO risk_event(tenant_id,risk_no,battery_id,battery_code,risk_type,severity,source,source_ref,description,reported_by) VALUES(?,?,?,?,?,?,'BMS',?,?,0)",r.tenantId(),no,battery,r.batteryCode(),r.alarmType(),r.severity(),r.alarmNo(),r.description());}
      catch(org.springframework.dao.DuplicateKeyException e){if(existing(r).isEmpty())throw e;}
      rows=existing(r);
    }
    var row=rows.get(0);
    if(!r.batteryCode().equals(row.get("battery_code"))||!r.alarmType().equals(row.get("risk_type"))||!r.severity().equals(row.get("severity"))||!r.description().equals(row.get("description")))throw new ResponseStatusException(HttpStatus.CONFLICT,"Alarm replay parameters differ");
    long id=((Number)row.get("id")).longValue();
    var risk=workflow.detail(r.tenantId(),id);
    if("CRITICAL".equals(r.severity())&&"FREEZING".equals(risk.get("status")))risk=workflow.advance(r.tenantId(),id);
    if("CRITICAL".equals(r.severity())&&"OPEN".equals(risk.get("status"))){
      // Operator 1 is the existing Demo system actor; no production identity claim.
      risk=workflow.freeze(id,new PreservationController.FreezeRequest(r.tenantId(),"Automatic critical telemetry alarm "+r.alarmNo(),1L));
    }
    return Map.of("data",Map.of("riskId",id,"riskStatus",risk.get("status")));
  }
}
