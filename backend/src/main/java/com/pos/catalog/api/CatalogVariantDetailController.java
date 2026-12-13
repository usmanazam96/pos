package com.pos.catalog.api;

import com.pos.catalog.application.CatalogModels.MutationResult;
import com.pos.catalog.application.CatalogModels.VariantDetailSnapshot;
import com.pos.catalog.application.CatalogModels.VariantDetailsInput;
import com.pos.catalog.application.CatalogService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/catalog/variants/{id}/descriptive-details")
public class CatalogVariantDetailController {
  private final CatalogService catalog;
  public CatalogVariantDetailController(CatalogService catalog) { this.catalog = catalog; }

  @GetMapping
  public ResponseEntity<VariantDetailSnapshot> details(@PathVariable("id") UUID id, HttpServletRequest request) {
    CatalogController.queryParameters(request, Set.of());
    var result = catalog.variantDetails(id);
    return response(result.version()).body(result);
  }

  @PutMapping
  public ResponseEntity<MutationResult> replaceDetails(@PathVariable("id") UUID id,
      @RequestBody VariantDetailsInput input, HttpServletRequest request) {
    var key = CatalogController.commandKey(request);
    var result = catalog.setVariantDetails(id, CatalogController.expectedVersion(request), key, input);
    return response(result.version()).body(result);
  }

  private static ResponseEntity.BodyBuilder response(long version) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE).eTag("\"" + version + "\"");
  }
}
