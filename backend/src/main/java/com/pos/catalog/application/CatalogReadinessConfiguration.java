package com.pos.catalog.application;
import com.pos.catalog.application.CatalogTradingReadiness.*;
import com.pos.tax.application.TaxCatalogReadinessService;
import com.pos.compliance.application.ComplianceCatalogReadinessService;
import org.springframework.context.annotation.*;

/** Real live-owner bindings. Missing scope, approvals, evidence or profile controls continue to deny. */
@Configuration
public class CatalogReadinessConfiguration {
  @Bean TaxOwner catalogTaxOwner(TaxCatalogReadinessService service){return service::requireReady;}
  @Bean ComplianceOwner catalogComplianceOwner(ComplianceCatalogReadinessService service){return service::requireReady;}
}
