package com.pos.catalog.api;

import com.pos.catalog.application.CatalogModels.DraftBarcodeInput;
import com.pos.catalog.application.CatalogModels.DraftBarcodes;
import com.pos.catalog.application.CatalogModels.DraftBarcodeLookup;
import com.pos.catalog.application.CatalogModels.MutationResult;
import com.pos.catalog.application.CatalogModels.RetireDraftBarcodeInput;
import com.pos.catalog.application.CatalogService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/catalog")
public class CatalogBarcodeController {
  private final CatalogService catalog;

  public CatalogBarcodeController(CatalogService catalog) { this.catalog = catalog; }

  @PostMapping("/barcodes/check-digit")
  public ResponseEntity<com.pos.catalog.domain.RetailBarcode.Identity> completeBarcode(
      @RequestBody CatalogService.BarcodeCompletionInput input, HttpServletRequest request) {
    CatalogController.queryParameters(request, Set.of());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE)
        .body(catalog.completeBarcode(input));
  }

  @GetMapping("/variants/{id}/barcodes")
  public ResponseEntity<DraftBarcodes> barcodes(@PathVariable("id") UUID id, HttpServletRequest request) {
    CatalogController.queryParameters(request, Set.of());
    var result = catalog.draftBarcodes(id);
    return response(result.version()).body(result);
  }

  @PostMapping("/variants/{id}/barcodes")
  public ResponseEntity<MutationResult> assign(@PathVariable("id") UUID id,
      @RequestBody DraftBarcodeInput input, HttpServletRequest request) {
    var key = CatalogController.commandKey(request);
    var result = catalog.assignDraftBarcode(id, CatalogController.expectedVersion(request), key, input);
    return response(result.version()).body(result);
  }

  private static ResponseEntity.BodyBuilder response(long version) {
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE)
        .eTag("\"" + version + "\"");
  }

  @PostMapping("/variants/{id}/barcodes/{barcodeId}/retire")
  public ResponseEntity<MutationResult> retire(@PathVariable("id") UUID id,
      @PathVariable("barcodeId") UUID barcodeId, @RequestBody RetireDraftBarcodeInput input,
      HttpServletRequest request) {
    var key = CatalogController.commandKey(request);
    var result = catalog.retireDraftBarcode(id, barcodeId, CatalogController.expectedVersion(request), key, input);
    return response(result.version()).body(result);
  }

  @PostMapping("/barcodes/lookup")
  public ResponseEntity<DraftBarcodeLookup> lookup(@RequestBody CatalogService.BarcodeValidationInput input,
      HttpServletRequest request) {
    CatalogController.queryParameters(request, Set.of());
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE)
        .body(catalog.lookupDraftBarcode(input));
  }
}
