package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.catalog.application.CatalogTradingReadiness.*;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(classes = PosApplication.class, properties = {
    "spring.datasource.url=jdbc:h2:mem:catalog_closed_owners;MODE=PostgreSQL;DB_CLOSE_DELAY=-1",
    "spring.datasource.username=sa", "spring.datasource.password=", "spring.datasource.driver-class-name=org.h2.Driver",
    "spring.flyway.locations=classpath:db/migration"})
class CatalogLifecycleClosedOwnersTest extends CatalogLifecycleFixture {
  @Autowired TaxOwner tax;
  @Autowired ComplianceOwner compliance;
  @Test void installedProductionOwnersDenyAndCannotManufactureActivationFromCatalogPermissionOrZeroPrice() {
    var candidate = lifecycle.activationCandidate(product);
    assertEquals("CATALOG_ACTIVATION_REVIEW_ONLY",candidate.scope());
    assertEquals(version()+1,candidate.targetVersion());
    assertEquals("READINESS_COVERAGE_REQUIRED",assertThrows(CatalogException.class, () -> transition("ACTIVATE")).code());
    assertEquals("READINESS_COVERAGE_REQUIRED",assertThrows(CatalogException.class,
        () -> new org.springframework.transaction.support.TransactionTemplate(transactions).execute(tx -> compliance.requireReady(new Subject(tenant,product,version()+1,"0".repeat(64),Instant.now())))).code());
    assertEquals("DRAFT",lifecycle.state(product).status()); assertEquals(0,count("catalog_lifecycle_event")); assertEquals(0,count("catalog_identifier_period"));
  }
}
