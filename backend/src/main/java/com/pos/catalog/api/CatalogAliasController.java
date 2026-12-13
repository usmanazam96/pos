package com.pos.catalog.api;

import com.pos.catalog.application.CatalogModels.MutationResult;
import com.pos.catalog.application.CatalogModels.ProductSearchAliases;
import com.pos.catalog.application.CatalogModels.SearchAliasesInput;
import com.pos.catalog.application.CatalogService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/catalog/products/{id}/search-aliases")
public class CatalogAliasController {
  private final CatalogService catalog;
  public CatalogAliasController(CatalogService catalog) { this.catalog = catalog; }

  @GetMapping
  public ResponseEntity<ProductSearchAliases> aliases(@PathVariable("id") UUID id, HttpServletRequest request) {
    CatalogController.queryParameters(request, Set.of());
    var result = catalog.productSearchAliases(id);
    return response(result.version()).body(result);
  }

  @PutMapping
  public ResponseEntity<MutationResult> replaceAliases(@PathVariable("id") UUID id,
      @RequestBody SearchAliasesInput input, HttpServletRequest request) {
    var key = CatalogController.commandKey(request);
    var result = catalog.setProductSearchAliases(id, CatalogController.expectedVersion(request), key, input);
    return response(result.version()).body(result);
  }

  private static ResponseEntity.BodyBuilder response(long version) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE).eTag("\"" + version + "\"");
  }
}
