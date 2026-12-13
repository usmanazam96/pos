package com.pos.platform.security;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

import com.pos.hardware.api.HardwareController;
import com.pos.hardware.api.DeviceProfileController;
import com.pos.hardware.application.DeviceProfileService;
import com.pos.hardware.application.HardwareService;
import com.pos.access.api.BrowserSessionController;
import com.pos.tax.api.TaxPolicyController;
import com.pos.tax.api.TaxAssignmentController;
import com.pos.compliance.api.ComplianceClassificationController;
import com.pos.settings.api.BranchContextController;
import com.pos.settings.application.BranchContextService;
import com.pos.compliance.application.ComplianceClassificationService;
import com.pos.tax.application.TaxAssignmentService;
import com.pos.tax.application.TaxPolicyService;
import com.pos.access.api.CurrentAccessController;
import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.CredentialAuthenticationService;
import com.pos.access.application.CurrentAccessService;
import com.pos.catalog.api.CatalogController;
import com.pos.catalog.api.CatalogLifecycleController;
import com.pos.catalog.api.CatalogReadinessController;
import com.pos.catalog.application.CatalogReadinessScopeService;
import com.pos.catalog.application.CatalogReadinessIssuer;
import com.pos.catalog.application.CatalogLifecycleService;
import com.pos.catalog.api.CatalogAliasController;
import com.pos.catalog.api.CatalogMasterNameController;
import com.pos.catalog.api.CatalogBrandController;
import com.pos.catalog.api.CatalogVariantDetailController;
import com.pos.catalog.api.CatalogPackController;
import com.pos.catalog.api.CatalogBarcodeController;
import com.pos.catalog.api.CatalogPriceController;
import com.pos.catalog.application.CatalogPriceService;
import com.pos.catalog.application.CatalogQueryService;
import com.pos.catalog.application.CatalogService;
import com.pos.pricing.api.PricingController;
import com.pos.pricing.application.PricingService;
import com.pos.settings.api.BranchRegionController;
import com.pos.settings.application.BranchRegionService;
import com.pos.inventory.api.LocationController;
import com.pos.inventory.api.OpeningStockController;
import com.pos.inventory.api.OperationalEligibilityController;
import com.pos.pos.api.CashController;
import com.pos.pos.api.CashSaleController;
import com.pos.pos.application.CashSaleService;
import com.pos.pos.application.CashSessionService;
import com.pos.pos.application.CashPreparationService;
import com.pos.inventory.application.OperationalEligibilityService;
import com.pos.inventory.api.OpeningPostingController;
import com.pos.inventory.application.OpeningPostingService;
import com.pos.inventory.application.OpeningStockService;
import com.pos.inventory.application.LocationService;
import java.util.HashMap;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.context.support.StaticWebApplicationContext;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

class InstalledEndpointRegistryTest {

  private final InstalledEndpointRegistry registry = new InstalledEndpointRegistry();
  private Map<RequestMappingInfo, HandlerMethod> handlers;
  private HandlerMethod currentAccess;

  @BeforeEach
  void discoverControllerMappings() {
    try (var context = new StaticWebApplicationContext()) {
      context.getBeanFactory().registerSingleton("deviceProfileController",new DeviceProfileController(mock(DeviceProfileService.class)));
      context.getBeanFactory().registerSingleton("hardwareController",new HardwareController(mock(HardwareService.class)));
      context.getBeanFactory().registerSingleton("catalogReadinessController",new CatalogReadinessController(mock(CatalogReadinessScopeService.class),mock(CatalogReadinessIssuer.class)));
      context.getBeanFactory().registerSingleton("branchContextController",new BranchContextController(mock(BranchContextService.class)));
      context.getBeanFactory().registerSingleton("complianceClassificationController",new ComplianceClassificationController(mock(ComplianceClassificationService.class)));
      context.getBeanFactory().registerSingleton("taxAssignmentController",new TaxAssignmentController(mock(TaxAssignmentService.class)));
      context.getBeanFactory().registerSingleton("browserSessionController", new BrowserSessionController(
          mock(BrowserSessionService.class), mock(CredentialAuthenticationService.class), "https://localhost:5173"));
      context.getBeanFactory().registerSingleton("taxPolicyController",new TaxPolicyController(mock(TaxPolicyService.class)));
      context.getBeanFactory().registerSingleton("currentAccessController",
          new CurrentAccessController(mock(CurrentAccessService.class)));
      context.getBeanFactory().registerSingleton("catalogController",
          new CatalogController(mock(CatalogService.class), mock(CatalogQueryService.class)));
      context.getBeanFactory().registerSingleton("catalogBarcodeController", new CatalogBarcodeController(mock(CatalogService.class)));
      context.getBeanFactory().registerSingleton("catalogAliasController", new CatalogAliasController(mock(CatalogService.class)));
      context.getBeanFactory().registerSingleton("catalogMasterNameController", new CatalogMasterNameController(mock(CatalogService.class)));
      context.getBeanFactory().registerSingleton("catalogBrandController", new CatalogBrandController(mock(CatalogService.class)));
      context.getBeanFactory().registerSingleton("catalogVariantDetailController", new CatalogVariantDetailController(mock(CatalogService.class)));
      context.getBeanFactory().registerSingleton("catalogPackController", new CatalogPackController(mock(CatalogService.class)));
      context.getBeanFactory().registerSingleton("catalogPriceController",
          new CatalogPriceController(mock(CatalogPriceService.class)));
      context.getBeanFactory().registerSingleton("pricingController",
          new PricingController(mock(PricingService.class)));
      context.getBeanFactory().registerSingleton("branchRegionController", new BranchRegionController(mock(BranchRegionService.class)));
      context.getBeanFactory().registerSingleton("locationController", new LocationController(mock(LocationService.class)));
      context.getBeanFactory().registerSingleton("cashSaleController", new CashSaleController(mock(CashSaleService.class)));
      context.getBeanFactory().registerSingleton("cashController", new CashController(mock(CashSessionService.class),mock(CashPreparationService.class)));
      context.getBeanFactory().registerSingleton("operationalEligibilityController", new OperationalEligibilityController(mock(OperationalEligibilityService.class)));
      context.getBeanFactory().registerSingleton("openingStockController", new OpeningStockController(mock(OpeningStockService.class)));
      context.getBeanFactory().registerSingleton("openingPostingController", new OpeningPostingController(mock(OpeningPostingService.class)));
      context.getBeanFactory().registerSingleton("catalogLifecycleController", new CatalogLifecycleController(mock(CatalogLifecycleService.class)));
      context.refresh();
      var mapping = new RequestMappingHandlerMapping();
      mapping.setApplicationContext(context);
      mapping.afterPropertiesSet();
      handlers = new HashMap<>(mapping.getHandlerMethods());
      currentAccess = handlers.values().stream()
          .filter(handler -> handler.getBeanType() == CurrentAccessController.class).findFirst().orElseThrow();
    }
  }

  @Test
  void coversEveryInstalledControllerRouteAndExposesImmutableMetadata() {
    assertEquals(169, handlers.size());
    assertDoesNotThrow(() -> registry.validate(handlers));
    assertThrows(UnsupportedOperationException.class, () -> registry.endpoints().clear());
  }

  @Test
  void refusesUnregisteredRoutesIncludingNewApiVersions() {
    handlers.put(route("/api/v2/access/me", RequestMethod.GET), currentAccess);
    assertThrows(IllegalStateException.class, () -> registry.validate(handlers));
  }

  @Test
  void refusesWildcardPaths() {
    handlers.put(route("/api/v1/access/**", RequestMethod.GET), currentAccess);
    assertThrows(IllegalStateException.class, () -> registry.validate(handlers));
  }

  @Test
  void refusesHandlersWithoutExplicitHttpMethods() {
    handlers.put(RequestMappingInfo.paths("/api/v1/access/me").build(), currentAccess);
    assertThrows(IllegalStateException.class, () -> registry.validate(handlers));
  }

  @Test
  void refusesAdditionalHttpMethodsOnRegisteredPaths() {
    handlers.put(route("/api/v1/access/me", RequestMethod.POST), currentAccess);
    assertThrows(IllegalStateException.class, () -> registry.validate(handlers));
  }

  @Test
  void refusesMissingHandlers() {
    handlers.entrySet().removeIf(entry -> entry.getValue() == currentAccess);
    assertThrows(IllegalStateException.class, () -> registry.validate(handlers));
  }

  @Test
  void refusesSubstitutedControllerMethods() {
    var browserHandler = handlers.values().stream()
        .filter(handler -> handler.getBeanType() == BrowserSessionController.class).findFirst().orElseThrow();
    handlers.replaceAll((mapping, handler) -> handler == currentAccess ? browserHandler : handler);
    assertThrows(IllegalStateException.class, () -> registry.validate(handlers));
  }

  @Test
  void refusesSubstitutedMethodsWithinTheSameController() {
    var contextHandler = handlers.values().stream()
        .filter(handler -> handler.getMethod().getName().equals("context")).findFirst().orElseThrow();
    handlers.replaceAll((mapping, handler) ->
        handler.getMethod().getName().equals("csrf") ? contextHandler : handler);
    assertThrows(IllegalStateException.class, () -> registry.validate(handlers));
  }

  @Test
  void refusesAmbiguousConditionalHandlersForOneBoundary() {
    handlers.put(RequestMappingInfo.paths("/api/v1/access/me")
        .methods(RequestMethod.GET).params("alternate").build(), currentAccess);
    assertThrows(IllegalStateException.class, () -> registry.validate(handlers));
  }

  @Test
  void ignoresFrameworkErrorHandlingOutsideTheApi() {
    handlers.put(RequestMappingInfo.paths("/error").build(), currentAccess);
    assertDoesNotThrow(() -> registry.validate(handlers));
  }

  @Test
  void matchesExactMethodsAndPathsIncludingServletContext() {
    assertTrue(registry.requiresVerifiedBrowser(new MockHttpServletRequest("GET", "/api/v1/access/me")));
    var scoped = new MockHttpServletRequest("GET", "/pos/api/v1/access/me");
    scoped.setContextPath("/pos");
    assertTrue(registry.requiresVerifiedBrowser(scoped));
    for (var path : new String[] {"/api/v1/access/me/", "/api/v1/access/me/extra", "/api/v2/access/me"}) {
      assertFalse(registry.requiresVerifiedBrowser(new MockHttpServletRequest("GET", path)));
    }
    for (var method : new String[] {"HEAD", "OPTIONS", "POST", "PUT", "PATCH", "DELETE"}) {
      assertFalse(registry.requiresVerifiedBrowser(new MockHttpServletRequest(method, "/api/v1/access/me")));
    }
    assertFalse(registry.requiresVerifiedBrowser(new MockHttpServletRequest("GET", "/api/v1/browser/context")));
  }

  @Test
  void csrfExceptionsCoverOnlyTheFourExplicitSessionAdapterWrites() {
    var matchers = registry.adapterCsrfMatchers();
    var adapters = registry.endpoints().stream()
        .filter(endpoint -> endpoint.controller() == BrowserSessionController.class).toList();
    assertEquals(4, adapters.stream()
        .filter(endpoint -> endpoint.csrf() == InstalledEndpointRegistry.CsrfBoundary.SESSION_ADAPTER).count());
    for (var endpoint : adapters) {
      var post = new MockHttpServletRequest("POST", endpoint.path());
      var expected = endpoint.csrf() == InstalledEndpointRegistry.CsrfBoundary.SESSION_ADAPTER;
      assertEquals(expected, java.util.Arrays.stream(matchers).anyMatch(matcher -> matcher.matches(post)));
      var delete = new MockHttpServletRequest("DELETE", endpoint.path());
      assertFalse(java.util.Arrays.stream(matchers).anyMatch(matcher -> matcher.matches(delete)));
    }
  }

  @Test
  void catalogEntriesRequireVerifiedBrowserAndSessionCsrfWithoutPrefixExemptions() {
    var matchers = registry.adapterCsrfMatchers();
    assertEquals(165, matchers.length);
    var catalog = registry.endpoints().stream()
        .filter(endpoint -> endpoint.controller() == CatalogController.class).toList();
    assertEquals(36, catalog.size());
    for (var endpoint : catalog) {
      assertEquals(InstalledEndpointRegistry.AuthenticationBoundary.VERIFIED_BROWSER, endpoint.authentication());
      assertEquals(InstalledEndpointRegistry.CsrfBoundary.VERIFIED_SESSION, endpoint.csrf());
      var path = endpoint.path().replace("{id}", "8ac52a3e-ecf2-4384-8815-60810e326e87")
          .replace("{unitId}", "65af1b41-3924-4a1e-95da-c86f086fb712");
      var request = new MockHttpServletRequest(endpoint.method().name(), path);
      assertTrue(registry.requiresVerifiedBrowser(request));
      assertTrue(java.util.Arrays.stream(matchers).anyMatch(matcher -> matcher.matches(request)));
      for (var suffix : new String[] {"/", "/extra/extra"}) {
        var extra = new MockHttpServletRequest(endpoint.method().name(), path + suffix);
        assertFalse(java.util.Arrays.stream(matchers).anyMatch(matcher -> matcher.matches(extra)));
      }
      var delete = new MockHttpServletRequest("DELETE", path);
      assertFalse(registry.requiresVerifiedBrowser(delete));
      assertFalse(java.util.Arrays.stream(matchers).anyMatch(matcher -> matcher.matches(delete)));
    }
    for (var request : new MockHttpServletRequest[] {
        new MockHttpServletRequest("GET", "/api/v1/access/me"),
        new MockHttpServletRequest("POST", "/api/v1/catalog/products/id/activate/uninstalled"),
        new MockHttpServletRequest("PUT", "/api/v1/catalog/categories/id"),
        new MockHttpServletRequest("POST", "/api/v2/catalog/products")}) {
      assertFalse(java.util.Arrays.stream(matchers).anyMatch(matcher -> matcher.matches(request)));
    }
    assertEquals(InstalledEndpointRegistry.CsrfBoundary.SPRING_SECURITY,
        registry.endpoints().stream().filter(endpoint -> endpoint.path().equals("/api/v1/access/me"))
            .findFirst().orElseThrow().csrf());
  }

  @Test
  void pricingAndCatalogPriceRoutesRequireVerifiedBrowserAndSessionCsrf() {
    var added = registry.endpoints().stream().filter(endpoint ->
        endpoint.controller() == CatalogPriceController.class || endpoint.controller() == PricingController.class).toList();
    assertEquals(10, added.size());
    for (var endpoint : added) {
      assertEquals(InstalledEndpointRegistry.AuthenticationBoundary.VERIFIED_BROWSER, endpoint.authentication());
      assertEquals(InstalledEndpointRegistry.CsrfBoundary.VERIFIED_SESSION, endpoint.csrf());
      var path = endpoint.path().replace("{id}", "8ac52a3e-ecf2-4384-8815-60810e326e87");
      var request = new MockHttpServletRequest(endpoint.method().name(), path);
      assertTrue(registry.requiresVerifiedBrowser(request));
      assertTrue(java.util.Arrays.stream(registry.adapterCsrfMatchers()).anyMatch(matcher -> matcher.matches(request)));
    }
  }

  @Test
  void templateMatchingRequiresOneSegmentAndHonorsServletContext() {
    var scoped = new MockHttpServletRequest("PATCH", "/pos/api/v1/catalog/products/product-id");
    scoped.setContextPath("/pos");
    assertTrue(registry.requiresVerifiedBrowser(scoped));
    for (var path : new String[] {"/api/v1/catalog/products/", "/api/v1/catalog/products//history",
        "/api/v1/catalog/products/id/history/extra", "/api/v1/catalog/products/id/variants"}) {
      assertFalse(registry.requiresVerifiedBrowser(new MockHttpServletRequest("GET", path)));
    }
    for (var path : new String[] {"/api/v1/catalog/*", "/api/v1/catalog/**",
        "/api/v1/catalog/{*rest}", "/api/v1/catalog/{id}/prefix*"}) {
      assertThrows(IllegalStateException.class, () -> new InstalledEndpointRegistry.Endpoint(
          org.springframework.http.HttpMethod.GET, path, CatalogController.class, "product",
          InstalledEndpointRegistry.AuthenticationBoundary.VERIFIED_BROWSER,
          InstalledEndpointRegistry.CsrfBoundary.VERIFIED_SESSION));
    }
  }

  @Test
  void startupValidatorUsesDiscoveredMappingsAndFailsClosed() {
    var mapping = mock(RequestMappingHandlerMapping.class);
    org.mockito.Mockito.when(mapping.getHandlerMethods()).thenReturn(handlers);
    var validator = new InstalledEndpointValidator(registry, mapping);
    assertDoesNotThrow(validator::afterSingletonsInstantiated);
    handlers.put(route("/api/v1/unmapped", RequestMethod.GET), currentAccess);
    assertThrows(IllegalStateException.class, validator::afterSingletonsInstantiated);
  }

  private RequestMappingInfo route(String path, RequestMethod method) {
    return RequestMappingInfo.paths(path).methods(method).build();
  }
}
