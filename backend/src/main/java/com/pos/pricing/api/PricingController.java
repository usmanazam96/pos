package com.pos.pricing.api;

import com.pos.pricing.application.PricingException;
import com.pos.pricing.application.PricingModels.EvaluationInput;
import com.pos.pricing.application.PricingModels.MutationResult;
import com.pos.pricing.application.PricingModels.RuleInput;
import com.pos.pricing.application.PricingModels.RuleRevision;
import com.pos.pricing.application.PricingModels.SavedEvaluation;
import com.pos.pricing.application.PricingService;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/pricing")
public class PricingController {

  private final PricingService pricing;

  public PricingController(PricingService pricing) { this.pricing = pricing; }

  @GetMapping("/rules")
  public ResponseEntity<List<RuleRevision>> rules(HttpServletRequest request) {
    queryParameters(request, Set.of());
    return response(200).body(pricing.rules());
  }

  @PostMapping("/rules")
  public ResponseEntity<MutationResult> createRule(@RequestBody RuleInput input, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = pricing.createRule(commandKey(request), input);
    return response(201).location(URI.create("/api/v1/pricing/rules/" + result.id()))
        .eTag(etag(result.version())).body(result);
  }

  @GetMapping("/rules/{id}")
  public ResponseEntity<RuleRevision> rule(@PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = pricing.rule(id);
    return response(200).eTag(etag(result.revision())).body(result);
  }

  @PutMapping("/rules/{id}")
  public ResponseEntity<MutationResult> reviseRule(@PathVariable("id") UUID id,
      @RequestBody RuleInput input, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = pricing.reviseRule(id, expectedVersion(request), commandKey(request), input);
    return response(200).eTag(etag(result.version())).body(result);
  }

  @GetMapping("/rules/{id}/history")
  public ResponseEntity<List<RuleRevision>> history(@PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    return response(200).body(pricing.history(id));
  }

  @PostMapping("/evaluations")
  public ResponseEntity<SavedEvaluation> evaluate(@RequestBody EvaluationInput input,
      HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = pricing.evaluate(commandKey(request), input);
    return response(201).location(URI.create("/api/v1/pricing/evaluations/" + result.id()))
        .eTag(etag(result.sourceVersion())).body(result);
  }

  @GetMapping("/evaluations/{id}")
  public ResponseEntity<SavedEvaluation> evaluation(@PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = pricing.evaluation(id);
    return response(200).eTag(etag(result.sourceVersion())).body(result);
  }

  private static UUID commandKey(HttpServletRequest request) {
    var values = Collections.list(request.getHeaders("Idempotency-Key"));
    if (values.isEmpty()) { throw new PricingException("IDEMPOTENCY_KEY_REQUIRED", 400); }
    if (values.size() != 1) { throw new PricingException("INVALID_IDEMPOTENCY_KEY", 400); }
    return uuid(values.getFirst(), "INVALID_IDEMPOTENCY_KEY");
  }

  private static long expectedVersion(HttpServletRequest request) {
    var values = Collections.list(request.getHeaders(HttpHeaders.IF_MATCH));
    if (values.isEmpty()) { throw new PricingException("PRECONDITION_REQUIRED", 428); }
    if (values.size() != 1 || !values.getFirst().matches("\"[0-9]+\"")) {
      throw new PricingException("INVALID_PRECONDITION", 400);
    }
    try { return Long.parseLong(values.getFirst().substring(1, values.getFirst().length() - 1)); }
    catch (NumberFormatException exception) { throw new PricingException("INVALID_PRECONDITION", 400); }
  }

  private static UUID uuid(String value, String code) {
    if (value == null || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
      throw new PricingException(code, 400);
    }
    return UUID.fromString(value);
  }

  private static void queryParameters(HttpServletRequest request, Set<String> allowed) {
    request.getParameterMap().forEach((name, values) -> {
      if (!allowed.contains(name) || values.length != 1) { throw new PricingException("INVALID_QUERY", 400); }
    });
  }

  private static String etag(long version) { return "\"" + version + "\""; }

  private static ResponseEntity.BodyBuilder response(int status) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);
  }
}