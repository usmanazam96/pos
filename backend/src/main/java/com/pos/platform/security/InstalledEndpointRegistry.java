package com.pos.platform.security;

import com.pos.hardware.api.HardwareController;
import com.pos.hardware.api.DeviceProfileController;
import com.pos.tax.api.TaxPolicyController;
import com.pos.tax.api.TaxAssignmentController;
import com.pos.compliance.api.ComplianceClassificationController;
import com.pos.settings.api.BranchContextController;
import com.pos.access.api.BrowserSessionController;
import com.pos.access.api.CurrentAccessController;
import com.pos.catalog.api.CatalogController;
import com.pos.catalog.api.CatalogLifecycleController;
import com.pos.catalog.api.CatalogReadinessController;
import com.pos.catalog.api.CatalogAliasController;
import com.pos.catalog.api.CatalogMasterNameController;
import com.pos.catalog.api.CatalogBrandController;
import com.pos.catalog.api.CatalogVariantDetailController;
import com.pos.catalog.api.CatalogPackController;
import com.pos.catalog.api.CatalogBarcodeController;
import com.pos.catalog.api.CatalogPriceController;
import com.pos.pricing.api.PricingController;
import com.pos.settings.api.BranchRegionController;
import com.pos.inventory.api.LocationController;
import com.pos.inventory.api.OpeningStockController;
import com.pos.inventory.api.OperationalEligibilityController;
import com.pos.pos.api.CashController;
import com.pos.pos.api.CashSaleController;
import com.pos.inventory.api.OpeningPostingController;
import jakarta.servlet.http.HttpServletRequest;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.security.web.util.matcher.RequestMatcher;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.util.pattern.PathPatternParser;

/** Installed transport boundaries, not domain permissions or a field-policy registry. */
@Component
public final class InstalledEndpointRegistry {

  private final List<Endpoint> endpoints = List.of(
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/device-profiles",DeviceProfileController.class,"create",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/devices/{id}/profiles",DeviceProfileController.class,"list",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/device-profiles/{id}",DeviceProfileController.class,"get",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/device-profiles/{id}/history",DeviceProfileController.class,"history",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/device-profiles/{id}/review",DeviceProfileController.class,"review",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/device-profiles/{id}/approve",DeviceProfileController.class,"approve",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/device-profiles/{id}/withdraw",DeviceProfileController.class,"withdraw",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/devices",HardwareController.class,"register",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/devices/{id}",HardwareController.class,"device",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/devices/{id}/history",HardwareController.class,"deviceHistory",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/registers/{id}/devices",HardwareController.class,"devices",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/devices/{id}/withdraw",HardwareController.class,"withdraw",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/devices/{id}/scan-resolution",HardwareController.class,"scan",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/receipts/{id}/print-jobs",HardwareController.class,"request",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/receipts/{id}/print-jobs",HardwareController.class,"discover",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/print-jobs/{id}",HardwareController.class,"job",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/print-jobs/{id}/history",HardwareController.class,"history",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/print-jobs/{id}/handoff",HardwareController.class,"handoff",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/hardware/print-jobs/{id}/copies",HardwareController.class,"copy",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/hardware/print-jobs/{id}/artifact",HardwareController.class,"artifact",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/pos/cash-preparations/{id}/post",CashSaleController.class,"post",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/pos/cash-invoices/{id}",CashSaleController.class,"get",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/pos/cash-invoices/{id}/receipt",CashSaleController.class,"receipt",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/pos/cash-registers",CashController.class,"registers",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/pos/cash-registers",CashController.class,"create",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/pos/cash-registers/{id}",CashController.class,"register",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/pos/cash-registers/{id}/session",CashController.class,"current",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/pos/cash-registers/{id}/sessions",CashController.class,"open",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/pos/cash-sessions/{id}",CashController.class,"session",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/pos/cash-sessions/{id}/stop",CashController.class,"stop",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/pos/cash-sessions/{id}/preparations",CashController.class,"prepare",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/pos/cash-preparations/{id}",CashController.class,"preparation",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/pos/cash-preparations/{id}/readiness",CashController.class,"readiness",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/inventory/eligibility/{locationId}/{variantId}",OperationalEligibilityController.class,"create",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/inventory/eligibility/reviews/{id}",OperationalEligibilityController.class,"get",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/inventory/eligibility/reviews/{id}/history",OperationalEligibilityController.class,"history",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/inventory/eligibility/reviews/{id}/approve",OperationalEligibilityController.class,"approve",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/inventory/eligibility/reviews/{id}/withdraw",OperationalEligibilityController.class,"withdraw",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/inventory/availability/{locationId}/{variantId}",OperationalEligibilityController.class,"read",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/catalog/products/{id}/readiness/coverage",CatalogReadinessController.class,"create",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/catalog/products/{id}/readiness/coverage",CatalogReadinessController.class,"list",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/catalog/products/{id}/readiness/coverage/current",CatalogReadinessController.class,"current",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/catalog/readiness/coverage/{id}",CatalogReadinessController.class,"get",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/catalog/readiness/coverage/{id}/history",CatalogReadinessController.class,"history",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/catalog/readiness/coverage/{id}/approve",CatalogReadinessController.class,"approve",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/catalog/readiness/coverage/{id}/withdraw",CatalogReadinessController.class,"withdraw",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST,"/api/v1/catalog/products/{id}/readiness/decisions",CatalogReadinessController.class,"issue",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET,"/api/v1/catalog/readiness/decisions/{id}",CatalogReadinessController.class,"decision",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/settings/branch-contexts", BranchContextController.class,"create",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/settings/branch-contexts", BranchContextController.class,"list",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/settings/branch-contexts/{id}", BranchContextController.class,"get",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/settings/branch-contexts/{id}/history", BranchContextController.class,"history",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/settings/branch-contexts/{id}/approve", BranchContextController.class,"approve",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/settings/branch-contexts/{id}/withdraw", BranchContextController.class,"withdraw",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/settings/branch-contexts/current", BranchContextController.class,"current",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/compliance/classifications", ComplianceClassificationController.class,"create",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/compliance/classifications", ComplianceClassificationController.class,"list",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/compliance/classifications/{id}", ComplianceClassificationController.class,"get",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/compliance/classifications/{id}/history", ComplianceClassificationController.class,"history",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/compliance/classifications/{id}/approve", ComplianceClassificationController.class,"approve",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/compliance/classifications/{id}/withdraw", ComplianceClassificationController.class,"withdraw",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/compliance/classifications/products/{productId}/applicability", ComplianceClassificationController.class,"inspect",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/tax/assignments", TaxAssignmentController.class,"create",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/tax/assignments", TaxAssignmentController.class,"list",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/tax/assignments/{id}", TaxAssignmentController.class,"get",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/tax/assignments/{id}/history", TaxAssignmentController.class,"history",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/tax/assignments/{id}/approve", TaxAssignmentController.class,"approve",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/tax/assignments/{id}/withdraw", TaxAssignmentController.class,"withdraw",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/tax/assignments/products/{productId}/applicability", TaxAssignmentController.class,"inspect",AuthenticationBoundary.VERIFIED_BROWSER,CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/tax/policies", TaxPolicyController.class, "list", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/tax/policies/{id}", TaxPolicyController.class, "get", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/tax/policies/{id}/history", TaxPolicyController.class, "history", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/tax/policies", TaxPolicyController.class, "create", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/tax/policies/{id}/approve", TaxPolicyController.class, "approve", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/tax/policies/{id}/suspend", TaxPolicyController.class, "suspend", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/catalog/products/{id}/activation-candidate", CatalogLifecycleController.class,
          "activationCandidate", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/identifiers/inspect", CatalogLifecycleController.class,
          "inspect", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/catalog/products/{id}/lifecycle", CatalogLifecycleController.class,
          "state", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/products/{id}/activate", CatalogLifecycleController.class,
          "activate", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/products/{id}/reactivate", CatalogLifecycleController.class,
          "reactivate", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/products/{id}/deactivate", CatalogLifecycleController.class,
          "deactivate", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/products/{id}/discontinue", CatalogLifecycleController.class,
          "discontinue", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/products/{id}/identifiers", CatalogLifecycleController.class,
          "publish", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/products/{id}/identifiers/{periodId}/retire", CatalogLifecycleController.class,
          "retire", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/identifiers/resolve", CatalogLifecycleController.class,
          "resolve", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/catalog/identifiers/{id}", CatalogLifecycleController.class,
          "identifier", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/inventory/opening-policy", OpeningPostingController.class,
          "policy", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/inventory/opening-policy", OpeningPostingController.class,
          "configure", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/inventory/openings/{id}/post", OpeningPostingController.class,
          "post", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/inventory/balances/{locationId}/{variantId}", OpeningPostingController.class,
          "balance", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/inventory/valuation/{variantId}", OpeningPostingController.class,
          "valuation", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/inventory/movements/{id}", OpeningPostingController.class,
          "movement", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/inventory/openings", OpeningStockController.class,
          "propose", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/inventory/openings/{id}", OpeningStockController.class,
          "read", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/inventory/openings/{id}/approve", OpeningStockController.class,
          "approve", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      adapter(HttpMethod.GET, "/api/v1/browser/csrf", "csrf"),
      adapter(HttpMethod.POST, "/api/v1/browser/login", "login"),
      adapter(HttpMethod.GET, "/api/v1/browser/context", "context"),
      adapter(HttpMethod.GET, "/api/v1/browser/context-options", "contextOptions"),
      adapter(HttpMethod.POST, "/api/v1/browser/context-switch", "contextSwitch"),
      adapter(HttpMethod.POST, "/api/v1/browser/rotate", "rotate"),
      adapter(HttpMethod.POST, "/api/v1/browser/logout", "logout"),
      new Endpoint(HttpMethod.GET, "/api/v1/access/me", CurrentAccessController.class,
          "currentAccess", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.SPRING_SECURITY),
      catalog(HttpMethod.POST, "/manufacturers", "createManufacturer"),
      catalog(HttpMethod.POST, "/barcodes/validate", "validateBarcode"),
      new Endpoint(HttpMethod.GET, "/api/v1/catalog/variants/{id}/barcodes", CatalogBarcodeController.class,
          "barcodes", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/variants/{id}/barcodes", CatalogBarcodeController.class,
          "assign", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/variants/{id}/barcodes/{barcodeId}/retire", CatalogBarcodeController.class,
          "retire", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/barcodes/lookup", CatalogBarcodeController.class,
          "lookup", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      catalog(HttpMethod.POST, "/brands", "createBrand"),
      catalog(HttpMethod.POST, "/categories", "createCategory"),
      catalog(HttpMethod.POST, "/units", "createUnit"),
      catalog(HttpMethod.POST, "/products", "createProduct"),
      catalog(HttpMethod.POST, "/products/{id}/variants", "createVariant"),
      catalog(HttpMethod.GET, "/variants/{id}", "variant"),
      catalog(HttpMethod.GET, "/variants/{id}/tracking-policy", "variantTracking"),
      catalog(HttpMethod.PUT, "/variants/{id}/tracking-policy", "setVariantTracking"),
      catalog(HttpMethod.GET, "/variants/{id}/units", "variantUnits"),
      catalog(HttpMethod.GET, "/variants/{id}/setup-review", "reviewVariantSetup"),
      catalog(HttpMethod.PUT, "/variants/{id}/units/{unitId}", "setVariantUnit"),
      catalog(HttpMethod.GET, "/variants/{id}/units/{unitId}/conversion", "previewConversion"),
      catalog(HttpMethod.PATCH, "/categories/{id}", "updateCategory"),
      catalog(HttpMethod.PATCH, "/manufacturers/{id}/status", "setManufacturerStatus"),
      catalog(HttpMethod.PATCH, "/brands/{id}/status", "setBrandStatus"),
      catalog(HttpMethod.PATCH, "/categories/{id}/status", "setCategoryStatus"),
      catalog(HttpMethod.PATCH, "/units/{id}/status", "setUnitStatus"),
      catalog(HttpMethod.PATCH, "/products/{id}", "updateProduct"),
      catalog(HttpMethod.GET, "/manufacturers", "manufacturers"),
      catalog(HttpMethod.GET, "/brands", "brands"),
      catalog(HttpMethod.GET, "/categories", "categories"),
      catalog(HttpMethod.GET, "/units", "units"),
      catalog(HttpMethod.GET, "/products", "products"),
      catalog(HttpMethod.GET, "/manufacturers/{id}", "manufacturer"),
      catalog(HttpMethod.GET, "/brands/{id}", "brand"),
      catalog(HttpMethod.GET, "/categories/{id}", "category"),
      catalog(HttpMethod.GET, "/units/{id}", "unit"),
      catalog(HttpMethod.GET, "/variants/{id}/unit-conversion", "previewUnitConversion"),
      catalog(HttpMethod.GET, "/products/{id}", "product"),
      catalog(HttpMethod.GET, "/manufacturers/{id}/history", "manufacturerHistory"),
      catalog(HttpMethod.GET, "/brands/{id}/history", "brandHistory"),
      catalog(HttpMethod.GET, "/categories/{id}/history", "categoryHistory"),
      catalog(HttpMethod.GET, "/units/{id}/history", "unitHistory"),
      catalog(HttpMethod.GET, "/products/{id}/history", "productHistory"),
      new Endpoint(HttpMethod.GET, "/api/v1/catalog/products/{id}/search-aliases", CatalogAliasController.class,
          "aliases", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.PATCH, "/api/v1/catalog/manufacturers/{id}", CatalogMasterNameController.class,
          "updateManufacturerNames", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.PATCH, "/api/v1/catalog/brands/{id}", CatalogMasterNameController.class,
          "updateBrandName", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.PATCH, "/api/v1/catalog/units/{id}/name", CatalogMasterNameController.class,
          "updateUnitName", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/catalog/barcodes/check-digit", CatalogBarcodeController.class,
          "completeBarcode", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/catalog/brands/compatible", CatalogBrandController.class,
          "compatibleBrands", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/catalog/variants/{id}/descriptive-details", CatalogVariantDetailController.class,
          "details", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.PUT, "/api/v1/catalog/variants/{id}/descriptive-details", CatalogVariantDetailController.class,
          "replaceDetails", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/catalog/variants/{id}/pack-hierarchy", CatalogPackController.class,
          "hierarchy", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.PUT, "/api/v1/catalog/variants/{id}/pack-hierarchy", CatalogPackController.class,
          "replaceHierarchy", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.PUT, "/api/v1/catalog/products/{id}/search-aliases", CatalogAliasController.class,
          "replaceAliases", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      catalogPrice(HttpMethod.POST, "/api/v1/catalog/price-schedules", "create"),
      catalogPrice(HttpMethod.GET, "/api/v1/catalog/price-schedules", "schedules"),
      catalogPrice(HttpMethod.GET, "/api/v1/catalog/price-schedules/{id}", "schedule"),
      pricing(HttpMethod.GET, "/api/v1/pricing/rules", "rules"),
      pricing(HttpMethod.POST, "/api/v1/pricing/rules", "createRule"),
      pricing(HttpMethod.GET, "/api/v1/pricing/rules/{id}", "rule"),
      pricing(HttpMethod.PUT, "/api/v1/pricing/rules/{id}", "reviseRule"),
      pricing(HttpMethod.GET, "/api/v1/pricing/rules/{id}/history", "history"),
      pricing(HttpMethod.POST, "/api/v1/pricing/evaluations", "evaluate"),
      pricing(HttpMethod.GET, "/api/v1/pricing/evaluations/{id}", "evaluation"),
      new Endpoint(HttpMethod.GET, "/api/v1/settings/branch-region", BranchRegionController.class,
          "read", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/settings/branch-region", BranchRegionController.class,
          "configure", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/inventory/locations", LocationController.class,
          "list", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.GET, "/api/v1/inventory/locations/{id}", LocationController.class,
          "read", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION),
      new Endpoint(HttpMethod.POST, "/api/v1/inventory/locations", LocationController.class,
          "create", AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION));

  public List<Endpoint> endpoints() {
    return endpoints;
  }

  public boolean requiresVerifiedBrowser(HttpServletRequest request) {
    return endpoints.stream().anyMatch(endpoint ->
        endpoint.authentication() == AuthenticationBoundary.VERIFIED_BROWSER && endpoint.matches(request));
  }

  public RequestMatcher[] adapterCsrfMatchers() {
    return endpoints.stream()
        .filter(endpoint -> endpoint.csrf() == CsrfBoundary.SESSION_ADAPTER
            || endpoint.csrf() == CsrfBoundary.VERIFIED_SESSION)
        .map(endpoint -> (RequestMatcher) endpoint::matches)
        .toArray(RequestMatcher[]::new);
  }

  void validate(Map<RequestMappingInfo, HandlerMethod> handlers) {
    var installed = new HashSet<Endpoint>();
    handlers.forEach((mapping, handler) -> {
      for (var path : mapping.getPatternValues()) {
        // Framework error handling is outside the application's API surface.
        if (!path.equals("/api") && !path.startsWith("/api/")) {
          continue;
        }
        var methods = mapping.getMethodsCondition().getMethods();
        if (methods.isEmpty()) {
          throw invalid("An API handler must declare explicit HTTP methods");
        }
        for (var method : methods) {
          var endpoint = endpoints.stream()
              .filter(entry -> entry.path().equals(path) && entry.method().name().equals(method.name()))
              .findFirst().orElseThrow(() -> invalid("An API handler is not registered"));
          if (!endpoint.controller().equals(handler.getBeanType())
              || !endpoint.handlerMethod().equals(handler.getMethod().getName())
              || !installed.add(endpoint)) {
            throw invalid("An API handler does not match its registered boundary");
          }
        }
      }
    });
    if (installed.size() != endpoints.size()) {
      throw invalid("A registered API endpoint has no handler");
    }
  }

  private static Endpoint adapter(HttpMethod method, String path, String handlerMethod) {
    return new Endpoint(method, path, BrowserSessionController.class, handlerMethod,
        AuthenticationBoundary.SESSION_ADAPTER,
        method == HttpMethod.POST ? CsrfBoundary.SESSION_ADAPTER : CsrfBoundary.SPRING_SECURITY);
  }

  private static IllegalStateException invalid(String message) {
    return new IllegalStateException("Installed endpoint registry: " + message);
  }

  private static Endpoint catalog(HttpMethod method, String path, String handlerMethod) {
    return new Endpoint(method, "/api/v1/catalog" + path, CatalogController.class, handlerMethod,
        AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION);
  }

  private static Endpoint catalogPrice(HttpMethod method, String path, String handlerMethod) {
    return new Endpoint(method, path, CatalogPriceController.class, handlerMethod,
        AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION);
  }

  private static Endpoint pricing(HttpMethod method, String path, String handlerMethod) {
    return new Endpoint(method, path, PricingController.class, handlerMethod,
        AuthenticationBoundary.VERIFIED_BROWSER, CsrfBoundary.VERIFIED_SESSION);
  }

  public record Endpoint(
      HttpMethod method,
      String path,
      Class<?> controller,
      String handlerMethod,
      AuthenticationBoundary authentication,
      CsrfBoundary csrf) {

    public Endpoint {
      if (!path.startsWith("/")) {
        throw invalid("An endpoint path must be absolute");
      }
      for (var segment : path.substring(1).split("/", -1)) {
        if (!segment.matches("[A-Za-z0-9_-]+|\\{[A-Za-z][A-Za-z0-9_]*\\}")) {
          throw invalid("An endpoint path permits only literal or whole template segments");
        }
      }
      PathPatternParser.defaultInstance.parse(path);
    }

    public boolean matches(HttpServletRequest request) {
      var contextPath = request.getContextPath();
      var uri = request.getRequestURI();
      if (!method.name().equals(request.getMethod()) || !uri.startsWith(contextPath + "/")) {
        return false;
      }
      try {
        return PathPatternParser.defaultInstance.parse(path)
            .matches(PathContainer.parsePath(uri.substring(contextPath.length())));
      } catch (IllegalArgumentException exception) {
        return false;
      }
    }
  }

  public enum AuthenticationBoundary { SESSION_ADAPTER, VERIFIED_BROWSER }

  public enum CsrfBoundary { SPRING_SECURITY, SESSION_ADAPTER, VERIFIED_SESSION }
}
