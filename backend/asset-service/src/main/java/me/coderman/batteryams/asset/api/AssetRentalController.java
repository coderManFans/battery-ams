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
public class AssetRentalController {
  private final JdbcTemplate jdbc;
  public AssetRentalController(JdbcTemplate jdbc){this.jdbc=jdbc;}
  public record Command(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String rentalRef,@NotNull @Positive Long operatorId){}
  @PostMapping("/{id}/rental-activate") @Transactional
  public Map<String,Object> activate(@PathVariable long id,@Valid @RequestBody Command c){return apply(id,c,"ACTIVATE");}
  @PostMapping("/{id}/rental-release") @Transactional
  public Map<String,Object> release(@PathVariable long id,@Valid @RequestBody Command c){return apply(id,c,"RELEASE");}
  @GetMapping("/{id}/rental-return-receipt")
  public Map<String,Object> returned(@PathVariable long id,@RequestParam long tenantId,@RequestParam String rentalRef){
    return Map.of("data",Map.of("returned",jdbc.queryForObject("SELECT COUNT(*) FROM asset_rental_receipt WHERE tenant_id=? AND rental_ref=? AND battery_id=? AND action='RETURNED'",Integer.class,tenantId,rentalRef,id)==1));
  }
  private Map<String,Object> apply(long id,Command c,String action){
    var rows=jdbc.queryForList("SELECT lifecycle_status,current_location_type,current_location_id,rental_ref FROM battery_asset WHERE tenant_id=? AND id=? FOR UPDATE",c.tenantId(),id);
    if(rows.size()!=1)throw new ResponseStatusException(HttpStatus.NOT_FOUND,"Asset not found");
    var receipts=jdbc.queryForList("SELECT battery_id,operator_id FROM asset_rental_receipt WHERE tenant_id=? AND rental_ref=? AND action=?",c.tenantId(),c.rentalRef(),action);
    if(!receipts.isEmpty()){
      var rec=receipts.get(0);
      if(((Number)rec.get("battery_id")).longValue()!=id||((Number)rec.get("operator_id")).longValue()!=c.operatorId())throw conflict("Rental command identity conflict");
      return Map.of("data",Map.of("applied",true,"replayed",true));
    }
    var row=rows.get(0);
    boolean activation=action.equals("ACTIVATE");
    String from=activation?"AVAILABLE":"IN_SERVICE",to=activation?"IN_SERVICE":"AVAILABLE";
    if(!from.equals(row.get("lifecycle_status"))||row.get("current_location_type")!=null||row.get("current_location_id")!=null||
       (activation?row.get("rental_ref")!=null:!c.rentalRef().equals(row.get("rental_ref"))))throw conflict("Asset not eligible for rental "+action);
    jdbc.update("UPDATE battery_asset SET lifecycle_status=?,rental_ref=?,version=version+1 WHERE tenant_id=? AND id=?",to,c.rentalRef(),c.tenantId(),id);
    jdbc.update("INSERT INTO battery_status_history(battery_id,from_status,to_status,reason,operator_id) VALUES(?,?,?,?,?)",id,from,to,"Rental "+action+" "+c.rentalRef(),c.operatorId());
    jdbc.update("INSERT INTO asset_rental_receipt(tenant_id,rental_ref,action,battery_id,operator_id) VALUES(?,?,?,?,?)",c.tenantId(),c.rentalRef(),action,id,c.operatorId());
    return Map.of("data",Map.of("applied",true,"replayed",false));
  }
  private ResponseStatusException conflict(String message){return new ResponseStatusException(HttpStatus.CONFLICT,message);}
}
