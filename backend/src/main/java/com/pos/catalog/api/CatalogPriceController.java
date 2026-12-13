package com.pos.catalog.api;

import com.pos.catalog.application.CatalogPriceModels.PriceMutation;
import com.pos.catalog.application.CatalogPriceModels.PriceSchedule;
import com.pos.catalog.application.CatalogPriceModels.PriceScheduleInput;
import com.pos.catalog.application.CatalogPriceService;
import com.pos.catalog.application.CatalogException;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog/price-schedules")
public class CatalogPriceController {

  private final CatalogPriceService prices;

  public CatalogPriceController(CatalogPriceService prices) { this.prices = prices; }

  @PostMapping
  public ResponseEntity<PriceMutation> create(@RequestBody PriceScheduleInput input,
      HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = prices.create(commandKey(request), input);
    return response(201).location(URI.create("/api/v1/catalog/price-schedules/" + result.id()))
        .eTag(etag(result.version())).body(result);
  }

  @GetMapping
  public ResponseEntity<java.util.List<PriceSchedule>> schedules(HttpServletRequest request) {
    queryParameters(request, Set.of("variantId"));
    var value = request.getParameter("variantId");
    if (value == null) { throw new CatalogException("INVALID_QUERY", 400); }
    return response(200).body(prices.schedules(uuid(value, "INVALID_QUERY")));
  }

  @GetMapping("/{id}")
  public ResponseEntity<PriceSchedule> schedule(@PathVariable UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = prices.schedule(id);
    return response(200).eTag(etag(result.version())).body(result);
  }

  private static UUID commandKey(HttpServletRequest request) {
    var values = Collections.list(request.getHeaders("Idempotency-Key"));
    if (values.isEmpty()) { throw new CatalogException("IDEMPOTENCY_KEY_REQUIRED", 400); }
    if (values.size() != 1) { throw new CatalogException("INVALID_IDEMPOTENCY_KEY", 400); }
    return uuid(values.getFirst(), "INVALID_IDEMPOTENCY_KEY");
  }

  private static UUID uuid(String value, String code) {
    if (value == null || !value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
      throw new CatalogException(code, 400);
    }
    return UUID.fromString(value);
  }

  private static void queryParameters(HttpServletRequest request, Set<String> allowed) {
    request.getParameterMap().forEach((name, values) -> {
      if (!allowed.contains(name) || values.length != 1) { throw new CatalogException("INVALID_QUERY", 400); }
    });
  }

  private static String etag(long version) { return "\"" + version + "\""; }

  private static ResponseEntity.BodyBuilder response(int status) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);
  }
}