package com.pos.catalog.api;

import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.application.CatalogService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/catalog/variants/{id}/pack-hierarchy")
public class CatalogPackController {
  private final CatalogService catalog;
  public CatalogPackController(CatalogService catalog) { this.catalog = catalog; }
  @GetMapping
  public ResponseEntity<VariantPackHierarchy> hierarchy(@PathVariable("id") UUID id, HttpServletRequest request) {
    CatalogController.queryParameters(request, Set.of());
    var result = catalog.packHierarchy(id);
    return response(result.version()).body(result);
  }
  @PutMapping
  public ResponseEntity<MutationResult> replaceHierarchy(@PathVariable("id") UUID id, @RequestBody PackHierarchyInput input, HttpServletRequest request) {
    var key = CatalogController.commandKey(request);
    var result = catalog.setPackHierarchy(id, CatalogController.expectedVersion(request), key, input);
    return response(result.version()).body(result);
  }
  private static ResponseEntity.BodyBuilder response(long version) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE).eTag("\"" + version + "\"");
  }
}
