package com.pos.catalog.api;

import com.pos.catalog.application.CatalogModels.BrandNameInput;
import com.pos.catalog.application.CatalogModels.ManufacturerNamesInput;
import com.pos.catalog.application.CatalogModels.MutationResult;
import com.pos.catalog.application.CatalogModels.UnitNameInput;
import com.pos.catalog.application.CatalogService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogMasterNameController {
  private final CatalogService catalog;
  public CatalogMasterNameController(CatalogService catalog) { this.catalog = catalog; }

  @PatchMapping("/manufacturers/{id}")
  public ResponseEntity<MutationResult> updateManufacturerNames(@PathVariable("id") UUID id,
      @RequestBody ManufacturerNamesInput input, HttpServletRequest request) {
    var key = CatalogController.commandKey(request);
    return response(catalog.updateManufacturerNames(id, CatalogController.expectedVersion(request), key, input));
  }

  @PatchMapping("/brands/{id}")
  public ResponseEntity<MutationResult> updateBrandName(@PathVariable("id") UUID id,
      @RequestBody BrandNameInput input, HttpServletRequest request) {
    var key = CatalogController.commandKey(request);
    return response(catalog.updateBrandName(id, CatalogController.expectedVersion(request), key, input));
  }

  @PatchMapping("/units/{id}/name")
  public ResponseEntity<MutationResult> updateUnitName(@PathVariable("id") UUID id,
      @RequestBody UnitNameInput input, HttpServletRequest request) {
    var key = CatalogController.commandKey(request);
    return response(catalog.updateUnitName(id, CatalogController.expectedVersion(request), key, input));
  }

  private static ResponseEntity<MutationResult> response(MutationResult result) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE)
        .eTag("\"" + result.version() + "\"").body(result);
  }
}
