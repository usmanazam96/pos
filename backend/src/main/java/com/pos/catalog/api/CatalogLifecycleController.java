package com.pos.catalog.api;

import com.pos.catalog.application.CatalogLifecycleModels.*;
import com.pos.catalog.application.CatalogLifecycleService;
import com.pos.catalog.application.CatalogModels.MutationResult;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogLifecycleController {
  private final CatalogLifecycleService service;
  public CatalogLifecycleController(CatalogLifecycleService service) { this.service = service; }
  @GetMapping("/products/{id}/activation-candidate")
  public ResponseEntity<ActivationCandidate> activationCandidate(@PathVariable("id") UUID id, HttpServletRequest request) {
    CatalogController.queryParameters(request,Set.of()); var value = service.activationCandidate(id);
    return response().eTag(tag(value.product().version())).body(value);
  }
  @GetMapping("/products/{id}/lifecycle")
  public ResponseEntity<State> state(@PathVariable("id") UUID id, HttpServletRequest request) {
    CatalogController.queryParameters(request,Set.of()); var value = service.state(id); return response().eTag(tag(value.version())).body(value);
  }
  @PostMapping("/products/{id}/activate")
  public ResponseEntity<MutationResult> activate(@PathVariable("id") UUID id, @RequestBody ReasonInput input, HttpServletRequest request) {
    return transition(id,"ACTIVATE",input,request);
  }
  @PostMapping("/products/{id}/reactivate")
  public ResponseEntity<MutationResult> reactivate(@PathVariable("id") UUID id, @RequestBody ReasonInput input, HttpServletRequest request) {
    return transition(id,"REACTIVATE",input,request);
  }
  @PostMapping("/products/{id}/deactivate")
  public ResponseEntity<MutationResult> deactivate(@PathVariable("id") UUID id, @RequestBody ReasonInput input, HttpServletRequest request) {
    return transition(id,"DEACTIVATE",input,request);
  }
  @PostMapping("/products/{id}/discontinue")
  public ResponseEntity<MutationResult> discontinue(@PathVariable("id") UUID id, @RequestBody ReasonInput input, HttpServletRequest request) {
    return transition(id,"DISCONTINUE",input,request);
  }
  @PostMapping("/products/{id}/identifiers")
  public ResponseEntity<MutationResult> publish(@PathVariable("id") UUID id, @RequestBody PublishInput input, HttpServletRequest request) {
    var value = service.publish(CatalogController.commandKey(request),id,CatalogController.expectedVersion(request),input);
    return response().eTag(tag(value.version())).body(value);
  }
  @PostMapping("/products/{id}/identifiers/{periodId}/retire")
  public ResponseEntity<MutationResult> retire(@PathVariable("id") UUID id, @PathVariable("periodId") UUID periodId,
      @RequestBody ReasonInput input, HttpServletRequest request) {
    var value = service.retire(CatalogController.commandKey(request),id,periodId,CatalogController.expectedVersion(request),input);
    return response().eTag(tag(value.version())).body(value);
  }
  @PostMapping("/identifiers/resolve")
  public ResponseEntity<Resolution> resolve(@RequestBody ResolveInput input, HttpServletRequest request) {
    CatalogController.queryParameters(request,Set.of()); return response().body(service.resolve(input));
  }
  @GetMapping("/identifiers/{id}")
  public ResponseEntity<IdentifierPeriod> identifier(@PathVariable("id") UUID id, HttpServletRequest request) {
    CatalogController.queryParameters(request,Set.of()); var value = service.identifier(id);
    return response().eTag(tag(value.validUntil() == null ? 0 : 1)).body(value);
  }
  @PostMapping("/identifiers/inspect")
  public ResponseEntity<IdentifierPeriod> inspect(@RequestBody com.pos.catalog.application.CatalogService.BarcodeValidationInput input,
      HttpServletRequest request) {
    CatalogController.queryParameters(request,Set.of()); var value = service.inspect(input);
    return response().eTag(tag(value.validUntil() == null ? 0 : 1)).body(value);
  }
  private ResponseEntity<MutationResult> transition(UUID id, String action, ReasonInput input, HttpServletRequest request) {
    var value = service.transition(CatalogController.commandKey(request),id,CatalogController.expectedVersion(request),action,input);
    return response().eTag(tag(value.version())).body(value);
  }
  private static String tag(long version) { return "\"" + version + "\""; }
  private static ResponseEntity.BodyBuilder response() { return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE); }
}
