package com.pos.catalog.application;

import com.pos.access.application.ActiveBranchAccess;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import com.pos.catalog.domain.UnitPrecision;
import com.pos.catalog.infrastructure.CatalogRepository;
import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class OpeningStockCatalogService implements OpeningStockCatalog {
  private final CatalogRepository repository;

  public OpeningStockCatalogService(CatalogRepository repository) { this.repository = repository; }

  @Override
  @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
  public void pin(Capture expected, BigDecimal baseQuantity) {
    if (!capture(expected.variantId(), baseQuantity).equals(expected))
      throw new SetupException("OPENING_CATALOG_CHANGED", 409);
    repository.pinStockSemantics(ActiveBranchAccess.actor().businessId(), expected);
  }

  @Override
  public Capture capture(UUID variantId, BigDecimal baseQuantity) {
    var tenant = ActiveBranchAccess.actor().businessId();
    try {
      var variant = repository.variant(tenant, variantId);
      var product = repository.product(tenant, variant.productId());
      var unit = repository.master(tenant, CatalogModels.Kind.UNIT, variant.baseUnitId());
      var tracking = repository.variantTracking(tenant, variantId);
      if (product.type() != ProductType.STOCKED_GOOD || !unit.active())
        throw new SetupException("OPENING_CATALOG_INELIGIBLE", 409);
      if (tracking == null) throw new SetupException("TRACKING_REQUIRED", 409);
      if (tracking.trackingMode() != TrackingMode.NONE || tracking.expiryRequired() || tracking.variableWeight())
        throw new SetupException("OPENING_TRACKING_UNSUPPORTED", 409);
      new UnitPrecision(unit.precision(), unit.fractionalAllowed()).requireQuantity(baseQuantity);
      return new Capture(variant.id(), product.id(), unit.id(), product.version(), unit.version(),
          tracking.id(), tracking.version(), tracking.baseKind().name());
    } catch (CatalogException failure) {
      throw new SetupException("OPENING_VARIANT_NOT_FOUND", 404);
    } catch (com.pos.catalog.domain.CatalogValidationException failure) {
      throw new SetupException("INVALID_OPENING_QUANTITY", 422);
    }
  }
}
