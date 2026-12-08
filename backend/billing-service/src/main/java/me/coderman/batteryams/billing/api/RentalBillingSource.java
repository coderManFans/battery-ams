package me.coderman.batteryams.billing.api;
import com.fasterxml.jackson.databind.JsonNode;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.*;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;

@Component
public class RentalBillingSource {
  private final RestClient client;
  public RentalBillingSource(@Value("${billing.rental-url}") String url){
    var f=new SimpleClientHttpRequestFactory();f.setConnectTimeout(2000);f.setReadTimeout(5000);
    client=RestClient.builder().baseUrl(url).requestFactory(f).build();
  }
  public record Renewal(String requestId,int days,LocalDate previousEndDate,LocalDate newEndDate){}
  public record Snapshot(long tenantId,String rentalRef,long customerId,String modelCode,String status,LocalDate startDate,LocalDate endDate,int initialDays,long revision,LocalDate terminatedDate,LocalDate asOfDate,List<Renewal> renewals){}
  public record Scan(long id,long tenantId,String rentalRef){}
  private JsonNode read(String path,Object... vars){
    try{var body=client.get().uri(path,vars).retrieve().body(JsonNode.class);if(body==null||!body.has("data"))throw new IllegalStateException("Missing rental data");return body.path("data");}
    catch(HttpClientErrorException.NotFound e){throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Rental not found",e);}
    catch(RestClientException|IllegalStateException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Rental snapshot unavailable",e);}
  }
  private LocalDate date(JsonNode row,String field){return LocalDate.parse(row.path(field).asText());}
  public Snapshot snapshot(long tenant,String ref){
    var row=read("/api/v1/rentals/{ref}/billing-snapshot?tenantId={t}",ref,tenant);
    try{
      if(row.path("tenantId").asLong(-1)!=tenant||!ref.equals(row.path("rentalRef").asText())||!row.path("renewals").isArray())throw new IllegalStateException("Invalid identity");
      var renewals=new ArrayList<Renewal>();
      for(var a:row.path("renewals"))renewals.add(new Renewal(a.path("requestId").asText(),a.path("days").asInt(-1),date(a,"previousEndDate"),date(a,"newEndDate")));
      return new Snapshot(tenant,ref,row.path("customerId").asLong(-1),row.path("modelCode").asText(),row.path("status").asText(),date(row,"startDate"),date(row,"endDate"),row.path("initialDays").asInt(-1),row.path("revision").asLong(-1),row.path("terminatedDate").isNull()?null:date(row,"terminatedDate"),date(row,"asOfDate"),List.copyOf(renewals));
    }catch(RuntimeException e){throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"Invalid rental snapshot",e);}
  }
  public List<Scan> scan(long after){return scan(after,null,50);}
  public List<Scan> scan(long after,Long tenant,int size){
    var rows=tenant==null?read("/api/v1/rentals/billing-scan?afterId={after}&size={size}",after,size):read("/api/v1/rentals/billing-scan?afterId={after}&size={size}&tenantId={tenant}",after,size,tenant);
    if(!rows.isArray())throw new IllegalStateException("Invalid scan");
    var result=new ArrayList<Scan>();long last=after;
    for(var row:rows){
      long id=row.path("id").asLong(-1),owner=row.path("tenantId").asLong(-1);String ref=row.path("rentalRef").asText();
      if(id<=last||owner<=0||ref.isBlank()||tenant!=null&&owner!=tenant||result.size()>=size)throw new IllegalStateException("Invalid scan entry");
      result.add(new Scan(id,owner,ref));last=id;
    }
    return result;
  }
}
