package me.coderman.batteryams.billing.api;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;
import java.time.LocalDate;
import java.util.*;

@RestController
@RequestMapping("/api/v1/billing")
public class BillingController {
  private final BillingService billing;
  public BillingController(BillingService billing){this.billing=billing;}
  public record Tenant(@NotNull @Positive Long tenantId){}
  public record Batch(@NotNull @Positive Long tenantId,@NotNull @PositiveOrZero Long afterId,@NotNull @Min(1) @Max(10) Integer size,@NotNull @Positive Long operatorId){}
  public record Tariff(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String modelCode,@NotNull LocalDate effectiveDate,
    @NotNull @Positive @Max(1000000000L) Long dailyFen,@NotNull @Positive @Max(1000000000L) Long overdueDailyFen,
    @NotNull @PositiveOrZero @Max(1000000000L) Long depositFen,@NotNull @PositiveOrZero @Max(1000000000L) Long activationFen,@NotNull @Positive Long operatorId){}
  public record Fee(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String requestId,@NotBlank String feeSubtype,
    @NotNull @Positive @Max(1000000000000L) Long amountFen,@NotBlank @Size(max=500) String reason,@NotNull @Positive Long operatorId){}
  public record Credit(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String requestId,@NotNull @Positive Long billId,
    @NotBlank String feeSubtype,@NotNull @Positive @Max(1000000000000L) Long amountFen,@NotBlank @Size(max=500) String reason,@NotNull @Positive Long operatorId){}
  public record Payment(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String paymentRef,@NotNull @Positive @Max(100000000000000L) Long amountFen,
    @NotBlank String status,@NotNull @Positive Long operatorId){}
  public record Settle(@NotNull @Positive Long tenantId,@NotBlank @Size(max=64) String settlementRef,@NotNull @Positive Long operatorId){}
  @GetMapping("/fee-types") public Map<String,Object> feeTypes(){return Map.of("data",BillingService.feeTypes());}
  @PostMapping("/tariffs") @ResponseStatus(HttpStatus.CREATED) public Map<String,Object> tariff(@Valid @RequestBody Tariff c){return Map.of("data",billing.tariff(c));}
  @GetMapping("/tariffs") public Map<String,Object> tariffs(@RequestParam long tenantId){return Map.of("data",billing.tariffs(tenantId));}
  @PostMapping("/rentals/{ref}/sync") public Map<String,Object> sync(@PathVariable String ref,@Valid @RequestBody Tenant c){return Map.of("data",billing.sync(c.tenantId(),ref,"MANUAL_SYNC"));}
  @GetMapping("/rentals/{ref}") public Map<String,Object> detail(@PathVariable String ref,@RequestParam long tenantId){return Map.of("data",billing.statement(tenantId,ref));}
  @GetMapping("/accounts") public Map<String,Object> accounts(@RequestParam long tenantId,@RequestParam(defaultValue="1") int page,@RequestParam(defaultValue="20") int size){return billing.accounts(tenantId,page,size);}
  @PostMapping("/batches") public Map<String,Object> batch(@Valid @RequestBody Batch c){return Map.of("data",billing.manualBatch(c));}
  @GetMapping("/job-runs") public Map<String,Object> runs(@RequestParam long tenantId){return Map.of("data",billing.jobRuns(tenantId));}
  @GetMapping("/sync-errors") public Map<String,Object> errors(@RequestParam long tenantId){return Map.of("data",billing.errors(tenantId));}
  @PostMapping("/rentals/{ref}/fees") public Map<String,Object> fee(@PathVariable String ref,@Valid @RequestBody Fee c){return Map.of("data",billing.manualFee(ref,c));}
  @PostMapping("/rentals/{ref}/credits") public Map<String,Object> credit(@PathVariable String ref,@Valid @RequestBody Credit c){return Map.of("data",billing.credit(ref,c));}
  @PostMapping("/rentals/{ref}/order-payments") public Map<String,Object> orderPayment(@PathVariable String ref,@Valid @RequestBody Payment c){return Map.of("data",billing.orderPayment(ref,c));}
  @PostMapping("/rentals/{ref}/bills/{billId}/receipts") public Map<String,Object> receipt(@PathVariable String ref,@PathVariable long billId,@Valid @RequestBody Payment c){if(billId<=0)throw new ResponseStatusException(HttpStatus.BAD_REQUEST,"Invalid bill ID");return Map.of("data",billing.payment(ref,billId,"MANUAL_RECEIPT",c));}
  @PostMapping("/rentals/{ref}/settlements") public Map<String,Object> settle(@PathVariable String ref,@Valid @RequestBody Settle c){return Map.of("data",billing.settle(ref,c));}
}
