package com.pos.catalog.api;

import com.pos.catalog.application.CatalogException;
import com.pos.catalog.application.CatalogModels.BrandInput;
import com.pos.catalog.application.CatalogModels.CategoryInput;
import com.pos.catalog.application.CatalogModels.ConversionPreview;
import com.pos.catalog.application.CatalogModels.HistoryEntry;
import com.pos.catalog.application.CatalogModels.Kind;
import com.pos.catalog.application.CatalogModels.ManufacturerInput;
import com.pos.catalog.application.CatalogModels.Master;
import com.pos.catalog.application.CatalogModels.MasterStatusInput;
import com.pos.catalog.application.CatalogModels.MutationResult;
import com.pos.catalog.application.CatalogModels.Page;
import com.pos.catalog.application.CatalogModels.Product;
import com.pos.catalog.application.CatalogModels.ProductInput;
import com.pos.catalog.application.CatalogModels.ProductMetadata;
import com.pos.catalog.application.CatalogSearchModels.ProductDiscoveryPage;
import com.pos.catalog.application.CatalogSearchModels.Request;
import com.pos.catalog.application.CatalogQueryService;
import com.pos.catalog.application.CatalogModels.UnitInput;
import com.pos.catalog.application.CatalogModels.Variant;
import com.pos.catalog.application.CatalogModels.VariantInput;
import com.pos.catalog.application.CatalogModels.VariantTracking;
import com.pos.catalog.application.CatalogModels.VariantTrackingInput;
import com.pos.catalog.application.CatalogModels.VariantUnitInput;
import com.pos.catalog.application.CatalogModels.VariantUnits;
import com.pos.catalog.application.CatalogModels.VariantSetupReview;
import com.pos.catalog.application.CatalogService;
import com.pos.catalog.application.CatalogModels.UnitConversionPreview;
import com.pos.catalog.domain.RetailBarcode;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogController {

  private final CatalogService catalogService;
  private final CatalogQueryService catalogQueryService;

  public CatalogController(CatalogService catalogService, CatalogQueryService catalogQueryService) {
    this.catalogService = catalogService;
    this.catalogQueryService = catalogQueryService;
  }

  @PostMapping("/barcodes/validate")
  public ResponseEntity<RetailBarcode.Identity> validateBarcode(
      @RequestBody CatalogService.BarcodeValidationInput input, HttpServletRequest request) {
    queryParameters(request, Set.of());
    return response(200).body(catalogService.validateBarcode(input));
  }

  @GetMapping("/variants/{id}/unit-conversion")
  public ResponseEntity<UnitConversionPreview> previewUnitConversion(@PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of("fromUnitId", "toUnitId", "quantity"));
    var result = catalogService.previewUnitConversion(id, uuid(request.getParameter("fromUnitId"), "INVALID_QUERY"),
        uuid(request.getParameter("toUnitId"), "INVALID_QUERY"), request.getParameter("quantity"));
    return response(200).eTag(etag(result.version())).body(result);
  }

  @PostMapping("/manufacturers")
  public ResponseEntity<MutationResult> createManufacturer(
      @RequestBody ManufacturerInput input, HttpServletRequest request) {
    return created("manufacturers", catalogService.createManufacturer(commandKey(request), input));
  }

  @PostMapping("/brands")
  public ResponseEntity<MutationResult> createBrand(
      @RequestBody BrandInput input, HttpServletRequest request) {
    return created("brands", catalogService.createBrand(commandKey(request), input));
  }

  @PostMapping("/categories")
  public ResponseEntity<MutationResult> createCategory(
      @RequestBody CategoryInput input, HttpServletRequest request) {
    return created("categories", catalogService.createCategory(commandKey(request), input));
  }

  @PostMapping("/units")
  public ResponseEntity<MutationResult> createUnit(
      @RequestBody UnitInput input, HttpServletRequest request) {
    return created("units", catalogService.createUnit(commandKey(request), input));
  }

  @PostMapping("/products")
  public ResponseEntity<MutationResult> createProduct(
      @RequestBody ProductInput input, HttpServletRequest request) {
    return created("products", catalogService.createProduct(commandKey(request), input));
  }

  @PostMapping("/products/{id}/variants")
  public ResponseEntity<MutationResult> createVariant(
      @PathVariable("id") UUID id, @RequestBody VariantInput input, HttpServletRequest request) {
    var key = commandKey(request);
    return created("variants", catalogService.createVariant(id, expectedVersion(request), key, input));
  }

  @GetMapping("/variants/{id}")
  public ResponseEntity<Variant> variant(@PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = catalogService.variant(id);
    return response(200).eTag(etag(result.version())).body(result);
  }

  @GetMapping("/variants/{id}/units")
  public ResponseEntity<VariantUnits> variantUnits(@PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = catalogService.variantUnits(id);
    return response(200).eTag(etag(result.version())).body(result);
  }

  @GetMapping("/variants/{id}/setup-review")
  public ResponseEntity<VariantSetupReview> reviewVariantSetup(
      @PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = catalogService.reviewVariantSetup(id);
    return response(200).eTag(etag(result.version())).body(result);
  }

  @GetMapping("/variants/{id}/tracking-policy")
  public ResponseEntity<VariantTracking> variantTracking(@PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = catalogService.variantTracking(id);
    return response(200).eTag(etag(result.version())).body(result);
  }

  @PutMapping("/variants/{id}/tracking-policy")
  public ResponseEntity<MutationResult> setVariantTracking(
      @PathVariable("id") UUID id, @RequestBody VariantTrackingInput input, HttpServletRequest request) {
    var key = commandKey(request);
    return updated(catalogService.setVariantTracking(id, expectedVersion(request), key, input));
  }

  @PutMapping("/variants/{id}/units/{unitId}")
  public ResponseEntity<MutationResult> setVariantUnit(
      @PathVariable("id") UUID id, @PathVariable("unitId") UUID unitId,
      @RequestBody VariantUnitInput input, HttpServletRequest request) {
    var key = commandKey(request);
    return updated(catalogService.setVariantUnit(id, unitId, expectedVersion(request), key, input));
  }

  @GetMapping("/variants/{id}/units/{unitId}/conversion")
  public ResponseEntity<ConversionPreview> previewConversion(
      @PathVariable("id") UUID id, @PathVariable("unitId") UUID unitId, HttpServletRequest request) {
    queryParameters(request, Set.of("quantity"));
    var quantity = request.getParameter("quantity");
    if (quantity == null || quantity.length() > 21 || !quantity.matches("[0-9]{1,14}(\\.[0-9]{1,6})?")) {
      throw invalidQuery();
    }
    var result = catalogService.previewConversion(id, unitId, quantity);
    return response(200).eTag(etag(result.version())).body(result);
  }

  @PatchMapping("/categories/{id}")
  public ResponseEntity<MutationResult> updateCategory(
      @PathVariable("id") UUID id, @RequestBody CategoryInput input, HttpServletRequest request) {
    var key = commandKey(request);
    return updated(catalogService.updateCategory(id, expectedVersion(request), key, input));
  }

  @PatchMapping("/manufacturers/{id}/status")
  public ResponseEntity<MutationResult> setManufacturerStatus(@PathVariable("id") UUID id,
      @RequestBody MasterStatusInput input, HttpServletRequest request) {
    return setMasterStatus(Kind.MANUFACTURER, id, input, request);
  }

  @PatchMapping("/brands/{id}/status")
  public ResponseEntity<MutationResult> setBrandStatus(@PathVariable("id") UUID id,
      @RequestBody MasterStatusInput input, HttpServletRequest request) {
    return setMasterStatus(Kind.BRAND, id, input, request);
  }

  @PatchMapping("/categories/{id}/status")
  public ResponseEntity<MutationResult> setCategoryStatus(@PathVariable("id") UUID id,
      @RequestBody MasterStatusInput input, HttpServletRequest request) {
    return setMasterStatus(Kind.CATEGORY, id, input, request);
  }

  @PatchMapping("/units/{id}/status")
  public ResponseEntity<MutationResult> setUnitStatus(@PathVariable("id") UUID id,
      @RequestBody MasterStatusInput input, HttpServletRequest request) {
    return setMasterStatus(Kind.UNIT, id, input, request);
  }

  private ResponseEntity<MutationResult> setMasterStatus(Kind kind, UUID id, MasterStatusInput input, HttpServletRequest request) {
    var key = commandKey(request);
    return updated(catalogService.setMasterStatus(kind, id, expectedVersion(request), key, input));
  }

  @PatchMapping("/products/{id}")
  public ResponseEntity<MutationResult> updateProduct(
      @PathVariable("id") UUID id, @RequestBody ProductMetadata input, HttpServletRequest request) {
    var key = commandKey(request);
    return updated(catalogService.updateProduct(id, expectedVersion(request), key, input));
  }

  @GetMapping("/manufacturers")
  public ResponseEntity<Page<Master>> manufacturers(HttpServletRequest request) {
    return masters(Kind.MANUFACTURER, request);
  }

  @GetMapping("/brands")
  public ResponseEntity<Page<Master>> brands(HttpServletRequest request) {
    return masters(Kind.BRAND, request);
  }

  @GetMapping("/categories")
  public ResponseEntity<Page<Master>> categories(HttpServletRequest request) {
    return masters(Kind.CATEGORY, request);
  }

  @GetMapping("/units")
  public ResponseEntity<Page<Master>> units(HttpServletRequest request) {
    return masters(Kind.UNIT, request);
  }

  @GetMapping("/products")
  public ResponseEntity<ProductDiscoveryPage> products(HttpServletRequest request) {
    queryParameters(request, Set.of("q", "context", "status", "categoryId", "manufacturerId", "brandId", "limit", "cursor"));
    var q = request.getParameter("q");
    if (q != null && q.codePointCount(0, q.length()) > 128) { throw invalidQuery(); }
    var result = catalogQueryService.products(new Request(q, request.getParameter("context"), request.getParameter("status"),
        queryUuid(request, "categoryId"), queryUuid(request, "manufacturerId"), queryUuid(request, "brandId"),
        discoveryLimit(request), request.getParameter("cursor")));
    return response(200).body(result);
  }

  @GetMapping("/manufacturers/{id}")
  public ResponseEntity<Master> manufacturer(@PathVariable("id") UUID id, HttpServletRequest request) {
    return master(Kind.MANUFACTURER, id, request);
  }

  @GetMapping("/brands/{id}")
  public ResponseEntity<Master> brand(@PathVariable("id") UUID id, HttpServletRequest request) {
    return master(Kind.BRAND, id, request);
  }

  @GetMapping("/categories/{id}")
  public ResponseEntity<Master> category(@PathVariable("id") UUID id, HttpServletRequest request) {
    return master(Kind.CATEGORY, id, request);
  }

  @GetMapping("/units/{id}")
  public ResponseEntity<Master> unit(@PathVariable("id") UUID id, HttpServletRequest request) {
    return master(Kind.UNIT, id, request);
  }

  @GetMapping("/products/{id}")
  public ResponseEntity<Product> product(@PathVariable("id") UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = catalogService.product(id);
    return response(200).eTag(etag(result.version())).body(result);
  }

  @GetMapping("/manufacturers/{id}/history")
  public ResponseEntity<Page<HistoryEntry>> manufacturerHistory(
      @PathVariable("id") UUID id, HttpServletRequest request) {
    return history(Kind.MANUFACTURER, id, request);
  }

  @GetMapping("/brands/{id}/history")
  public ResponseEntity<Page<HistoryEntry>> brandHistory(
      @PathVariable("id") UUID id, HttpServletRequest request) {
    return history(Kind.BRAND, id, request);
  }

  @GetMapping("/categories/{id}/history")
  public ResponseEntity<Page<HistoryEntry>> categoryHistory(
      @PathVariable("id") UUID id, HttpServletRequest request) {
    return history(Kind.CATEGORY, id, request);
  }

  @GetMapping("/units/{id}/history")
  public ResponseEntity<Page<HistoryEntry>> unitHistory(
      @PathVariable("id") UUID id, HttpServletRequest request) {
    return history(Kind.UNIT, id, request);
  }

  @GetMapping("/products/{id}/history")
  public ResponseEntity<Page<HistoryEntry>> productHistory(
      @PathVariable("id") UUID id, HttpServletRequest request) {
    return history(Kind.PRODUCT, id, request);
  }

  private ResponseEntity<Page<Master>> masters(Kind kind, HttpServletRequest request) {
    queryParameters(request, kind == Kind.CATEGORY
        ? Set.of("q", "active", "parentId", "limit", "cursor")
        : Set.of("q", "active", "limit", "cursor"));
    var q = request.getParameter("q");
    if (q != null && q.length() > 128) {
      throw invalidQuery();
    }
    var active = request.getParameter("active");
    if (active != null && !active.equals("true") && !active.equals("false")) {
      throw invalidQuery();
    }
    var parent = request.getParameter("parentId");
    return response(200).body(catalogService.masters(kind, q,
        active == null ? null : Boolean.valueOf(active),
        parent == null ? null : uuid(parent, "INVALID_QUERY"), limit(request), request.getParameter("cursor")));
  }

  private ResponseEntity<Master> master(Kind kind, UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of());
    var result = catalogService.master(kind, id);
    return response(200).eTag(etag(result.version())).body(result);
  }

  private ResponseEntity<Page<HistoryEntry>> history(Kind kind, UUID id, HttpServletRequest request) {
    queryParameters(request, Set.of("limit", "cursor"));
    return response(200).body(catalogService.history(kind, id, limit(request), request.getParameter("cursor")));
  }

  static int limit(HttpServletRequest request) {
    var value = request.getParameter("limit");
    if (value == null) {
      return 50;
    }
    try {
      if (!value.matches("[0-9]+")) {
        throw invalidQuery();
      }
      return Integer.parseInt(value);
    } catch (NumberFormatException exception) {
      throw invalidQuery();
    }
  }

  private static Integer discoveryLimit(HttpServletRequest request) {
    var value = request.getParameter("limit");
    if (value == null) { return null; }
    if (!value.matches("[0-9]+")) { throw invalidQuery(); }
    try {
      return Integer.valueOf(value);
    } catch (NumberFormatException exception) {
      throw invalidQuery();
    }
  }

  private static UUID queryUuid(HttpServletRequest request, String name) {
    var value = request.getParameter(name);
    return value == null ? null : uuid(value, "INVALID_QUERY");
  }

  static void queryParameters(HttpServletRequest request, Set<String> allowed) {
    request.getParameterMap().forEach((name, values) -> {
      if (!allowed.contains(name) || values.length != 1) {
        throw invalidQuery();
      }
    });
  }

  static UUID commandKey(HttpServletRequest request) {
    queryParameters(request, Set.of());
    var values = Collections.list(request.getHeaders("Idempotency-Key"));
    if (values.isEmpty()) {
      throw new CatalogException("IDEMPOTENCY_KEY_REQUIRED", 400);
    }
    if (values.size() != 1) {
      throw new CatalogException("INVALID_IDEMPOTENCY_KEY", 400);
    }
    return uuid(values.getFirst(), "INVALID_IDEMPOTENCY_KEY");
  }

  static UUID uuid(String value, String code) {
    if (!value.matches("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}")) {
      throw new CatalogException(code, 400);
    }
    return UUID.fromString(value);
  }

  static long expectedVersion(HttpServletRequest request) {
    var values = Collections.list(request.getHeaders(HttpHeaders.IF_MATCH));
    if (values.isEmpty()) {
      throw new CatalogException("PRECONDITION_REQUIRED", 428);
    }
    if (values.size() != 1 || !values.getFirst().matches("\"[0-9]+\"")) {
      throw new CatalogException("INVALID_PRECONDITION", 400);
    }
    var value = values.getFirst();
    try {
      return Long.parseLong(value.substring(1, value.length() - 1));
    } catch (NumberFormatException exception) {
      throw new CatalogException("INVALID_PRECONDITION", 400);
    }
  }

  private static ResponseEntity<MutationResult> created(String resource, MutationResult result) {
    return response(201).location(URI.create("/api/v1/catalog/" + resource + "/" + result.id()))
        .eTag(etag(result.version())).body(result);
  }

  private static ResponseEntity<MutationResult> updated(MutationResult result) {
    return response(200).eTag(etag(result.version())).body(result);
  }

  private static String etag(long version) {
    return "\"" + version + "\"";
  }

  private static ResponseEntity.BodyBuilder response(int status) {
    return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE);
  }

  private static CatalogException invalidQuery() {
    return new CatalogException("INVALID_QUERY", 400);
  }
}
