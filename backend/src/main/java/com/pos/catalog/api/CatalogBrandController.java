package com.pos.catalog.api;

import com.pos.catalog.application.CatalogException;
import com.pos.catalog.application.CatalogModels.Master;
import com.pos.catalog.application.CatalogModels.Page;
import com.pos.catalog.application.CatalogService;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/catalog/brands")
public class CatalogBrandController {
  private final CatalogService catalog;
  public CatalogBrandController(CatalogService catalog) { this.catalog = catalog; }

  @GetMapping("/compatible")
  public ResponseEntity<Page<Master>> compatibleBrands(HttpServletRequest request) {
    CatalogController.queryParameters(request, Set.of("manufacturerId", "q", "active", "limit", "cursor"));
    var q = request.getParameter("q");
    var active = request.getParameter("active");
    if ((q != null && q.length() > 128) || (active != null && !active.equals("true") && !active.equals("false"))) {
      throw new CatalogException("INVALID_QUERY", 400);
    }
    var manufacturer = request.getParameter("manufacturerId");
    var page = catalog.compatibleBrands(q, active == null ? null : Boolean.valueOf(active),
        manufacturer == null ? null : CatalogController.uuid(manufacturer, "INVALID_QUERY"),
        CatalogController.limit(request), request.getParameter("cursor"));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.COOKIE).body(page);
  }
}
