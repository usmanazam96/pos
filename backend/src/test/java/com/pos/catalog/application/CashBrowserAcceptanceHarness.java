package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.PosApplication;
import com.pos.pos.application.CashModels;
import com.pos.tax.application.TaxPolicyModels;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.io.IOException;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.Ordered;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.ContentCachingResponseWrapper;
import org.testcontainers.junit.jupiter.*;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

/** Explicitly selected manual harness. Never included in ordinary Test/IT discovery or production packaging. */
@SpringBootTest(classes = PosApplication.class, webEnvironment = SpringBootTest.WebEnvironment.DEFINED_PORT,
    properties = {"server.address=127.0.0.1", "server.port=8080", "server.ssl.enabled=true", "server.ssl.key-store-type=PKCS12"})
@EnabledIfEnvironmentVariable(named = "POS_BROWSER_ACCEPTANCE", matches = "isolated")
@Import(CashBrowserAcceptanceHarness.FaultConfiguration.class)
@Testcontainers
class CashBrowserAcceptanceHarness extends CashSaleWorkflowContract {
  private static final Path DIRECTORY = Path.of(System.getenv().getOrDefault("POS_BROWSER_ACCEPTANCE_DIRECTORY", ".tools/physical-counter")).toAbsolutePath();
  private static final JsonMapper JSON = JsonMapper.builder().build();
  @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void database(org.springframework.test.context.DynamicPropertyRegistry p) {
    p.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    p.add("spring.datasource.username", POSTGRES::getUsername);
    p.add("spring.datasource.password", POSTGRES::getPassword);
    p.add("server.ssl.key-store", () -> System.getenv("POS_BROWSER_ACCEPTANCE_PFX"));
    p.add("server.ssl.key-store-password", () -> System.getenv("POS_BROWSER_ACCEPTANCE_TLS_PASSWORD"));
  }
  @Autowired PasswordEncoder passwords;
  private static final boolean NEGATIVES = "required".equals(System.getenv("POS_BROWSER_ACCEPTANCE_NEGATIVES"));
  private UUID alternateUnit;
  @Override protected List<UUID> configured(boolean price, boolean barcode) {
    var configured = super.configured(price, barcode);
    if (NEGATIVES) {
      alternateUnit = catalog.createUnit(UUID.randomUUID(), new CatalogModels.UnitInput("ALT", CatalogModels.Dimension.COUNT, 0, false)).id();
      var product = configured.getFirst(); var variant = configured.getLast();
      catalog.setVariantUnit(variant, alternateUnit, catalog.product(product).version(), UUID.randomUUID(), new CatalogModels.VariantUnitInput("1", true, true, false, "Explicit factor-one alternate test unit"));
      catalog.assignDraftBarcode(variant, catalog.product(product).version(), UUID.randomUUID(), new CatalogModels.DraftBarcodeInput(alternateUnit, "012345678905", "UPC_A", "Explicit alternate test label before activation"));
      if (price) prices.create(UUID.randomUUID(), new CatalogPriceModels.PriceScheduleInput(variant, alternateUnit, null, "100", false, FROM, null));
    }
    return configured;
  }

  @Test void holdForPhysicalBrowser() throws Exception {
    prepare(); var stockReview = approveEligibility().id(); var register = register();
    jdbc.sql("update branch set name=? where id=?").params("Counter acceptance", branch).update();
    jdbc.sql("update branch set name=? where id=?").params("Coverage only", otherBranch).update();
    jdbc.sql("update app_user set password_hash=? where id=?").params(passwords.encode("local-browser-acceptance-only"), reviewer).update();
    jdbc.sql("update app_user set password_hash=? where id=?").params(passwords.encode("local-browser-acceptance-only"), user).update();
    Files.createDirectories(DIRECTORY);
    for (var name : List.of("fault-post.once", "fault-receipt.once", "freeze.once", "freeze.done", "finish", "post-evidence.json", "receipt-evidence.json", "result.json")) {
      if (Files.exists(DIRECTORY.resolve(name))) throw new IllegalStateException("Use a fresh acceptance directory; retained evidence must not be overwritten");
    }
    Files.writeString(DIRECTORY.resolve("manifest.json"), JSON.writeValueAsString(Map.of(
        "scope", "DISPOSABLE_BROWSER_ACCEPTANCE_ONLY", "url", "https://localhost:5173/app/pos", "username", user.toString(),
        "businessId", tenant.toString(), "branchId", branch.toString(), "registerId", register.toString(), "locationId", location.toString(),
        "variantId", variant.toString(), "barcode", EAN, "baseUnitId", unit.toString())));
    if (NEGATIVES) Files.writeString(DIRECTORY.resolve("negative-manifest.json"), JSON.writeValueAsString(Map.of("otherOperator", reviewer.toString(), "alternateBarcode", "012345678905", "alternateSymbology", "UPC_A", "alternateUnitId", alternateUnit.toString())));
    SecurityContextHolder.clearContext();
    var deadline = Instant.now().plus(Duration.ofMinutes(45));
    while (!Files.exists(DIRECTORY.resolve("finish"))) {
      if (Instant.now().isAfter(deadline)) throw new AssertionError("Physical acceptance timed out; no passed result recorded");
      if (Files.exists(DIRECTORY.resolve("freeze.once")) && !Files.exists(DIRECTORY.resolve("freeze.done"))) {
        var invoice = JSON.readTree(Files.readString(DIRECTORY.resolve("post-evidence.json"))).path("invoiceId").asText();
        as(user, branch); var session = sales.get(UUID.fromString(invoice)).sessionId();
        cash.stop(UUID.randomUUID(), session, 0, new CashModels.Reason("Physical acceptance unknown-outcome stop"));
        as(reviewer, branch); policies.suspend(UUID.randomUUID(), policy, 1, new TaxPolicyModels.Reason("Physical acceptance suspend after committed sale"));
        SecurityContextHolder.clearContext(); Files.writeString(DIRECTORY.resolve("freeze.done"), "STOPPED_AND_TAX_SUSPENDED");
      }
      if (NEGATIVES) {
        if (Files.exists(DIRECTORY.resolve("withdraw-stock.once")) && !Files.exists(DIRECTORY.resolve("withdraw-stock.done"))) {
          assertEquals(0, count("pos_cash_invoice")); as(reviewer, branch);
          eligibility.transition(UUID.randomUUID(), stockReview, 1, new com.pos.inventory.application.OperationalEligibilityModels.Reason("Physical withdrawn-stock negative"), false);
          SecurityContextHolder.clearContext(); Files.writeString(DIRECTORY.resolve("withdraw-stock.done"), "WITHDRAWN_NO_SALE");
        }
        if (Files.exists(DIRECTORY.resolve("restore-stock.once")) && !Files.exists(DIRECTORY.resolve("restore-stock.done"))) {
          assertTrue(Files.exists(DIRECTORY.resolve("withdraw-stock.done"))); assertEquals(0, count("pos_cash_invoice")); as(user, branch); stockReview = approveEligibility().id();
          SecurityContextHolder.clearContext(); Files.writeString(DIRECTORY.resolve("restore-stock.done"), "NEW_INDEPENDENTLY_APPROVED_SOURCE");
        }
        if (Files.exists(DIRECTORY.resolve("applicable.once")) && !Files.exists(DIRECTORY.resolve("applicable.done"))) {
          assertEquals(0, count("pos_cash_invoice")); as(reviewer, otherBranch);
          classifications.withdraw(UUID.randomUUID(), classificationIds.get(otherBranch), 1, new com.pos.compliance.application.ComplianceClassificationModels.Reason("Physical applicability negative"));
          classificationIds.put(otherBranch, classification(otherBranch, com.pos.compliance.application.ComplianceClassificationModels.Applicability.APPLICABLE));
          SecurityContextHolder.clearContext(); Files.writeString(DIRECTORY.resolve("applicable.done"), "APPLICABLE_NO_PROFILE_CONTROLS_NO_SALE");
        }
        if (Files.exists(DIRECTORY.resolve("restore-compliance.once")) && !Files.exists(DIRECTORY.resolve("restore-compliance.done"))) {
          assertTrue(Files.exists(DIRECTORY.resolve("applicable.done"))); assertEquals(0, count("pos_cash_invoice")); as(reviewer, otherBranch);
          classifications.withdraw(UUID.randomUUID(), classificationIds.get(otherBranch), 1, new com.pos.compliance.application.ComplianceClassificationModels.Reason("Complete isolated negative case"));
          classificationIds.put(otherBranch, classification(otherBranch, com.pos.compliance.application.ComplianceClassificationModels.Applicability.NOT_APPLICABLE));
          as(user, null); issue(CatalogReadinessModels.Intent.CURRENT);
          SecurityContextHolder.clearContext(); Files.writeString(DIRECTORY.resolve("restore-compliance.done"), "NEW_REVIEW_AND_CURRENT_CANDIDATE_BOUND_DECISIONS");
        }
      }
      Thread.sleep(500);
    }
    if (NEGATIVES) for (var marker : List.of("withdraw-stock.done", "restore-stock.done", "applicable.done", "restore-compliance.done", "negative-ui-observations.json")) assertTrue(Files.exists(DIRECTORY.resolve(marker)), marker);
    as(user, branch);
    assertEquals(1, count("pos_cash_invoice")); assertEquals(1, count("inventory_sale_issue"));
    assertEquals(1, count("inventory_sale_cost_event")); assertEquals(1, count("pos_cash_sale_movement")); assertEquals(1, count("pos_cash_receipt"));
    assertEquals("8", stock.balance(location, variant).onHand()); assertEquals("80", stock.valuation(variant).carryingValuePkr());
    assertEquals("336.00", jdbc.sql("select sum(amount) from pos_cash_ledger where tenant_id=?").param(tenant).query(java.math.BigDecimal.class).single().setScale(2).toPlainString());
    var evidence = JSON.readTree(Files.readString(DIRECTORY.resolve("post-evidence.json")));
    var receipt = sales.receipt(UUID.fromString(evidence.path("invoiceId").asText()));
    assertEquals("236.00", receipt.receipt().gross()); assertEquals("64.00", receipt.receipt().change());
    assertTrue(Files.exists(DIRECTORY.resolve("receipt-evidence.json"))); assertTrue(Files.exists(DIRECTORY.resolve("freeze.done")));
    Files.writeString(DIRECTORY.resolve("result.json"), JSON.writeValueAsString(Map.of("status", "RECONCILIATION_PASSED", "invoiceId", receipt.receipt().invoiceId().toString(), "receiptDigest", receipt.digest(), "stockRemaining", "8", "carryingValue", "80", "drawer", "336.00")));
  }

  @TestConfiguration(proxyBeanMethods = false) static class FaultConfiguration {
    @Bean FilterRegistrationBean<OncePerRequestFilter> acceptanceFaultFilter() {
      var filter = new OncePerRequestFilter() {
        @Override protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain) throws ServletException, IOException {
          var post = request.getMethod().equals("POST") && request.getRequestURI().matches("/api/v1/pos/cash-preparations/[0-9a-f-]+/post");
          var receipt = request.getMethod().equals("GET") && request.getRequestURI().matches("/api/v1/pos/cash-invoices/[0-9a-f-]+/receipt");
          var marker = DIRECTORY.resolve(post ? "fault-post.once" : "fault-receipt.once");
          if ((!post && !receipt) || !Files.exists(marker)) { chain.doFilter(request, response); return; }
          var wrapper = new ContentCachingResponseWrapper(response); chain.doFilter(request, wrapper);
          if ((post && wrapper.getStatus() == 201) || (receipt && wrapper.getStatus() == 200)) {
            if (Files.deleteIfExists(marker)) {
              var facts = JSON.readTree(wrapper.getContentAsByteArray());
              var captured = post ? Map.of("invoiceId", facts.path("invoiceId").asText(), "commandKey", request.getHeader("Idempotency-Key"), "source", request.getRequestURI()) : Map.of("invoiceId", facts.path("receipt").path("invoiceId").asText(), "digest", facts.path("digest").asText());
              Files.writeString(DIRECTORY.resolve(post ? "post-evidence.json" : "receipt-evidence.json"), JSON.writeValueAsString(captured));
              wrapper.resetBuffer(); wrapper.setStatus(503); wrapper.setContentType("application/json");
              wrapper.getWriter().write("{\"code\":\"CONTROLLED_ACCEPTANCE_RESPONSE_LOST\"}");
            }
          }
          wrapper.copyBodyToResponse();
        }
      };
      var registration = new FilterRegistrationBean<OncePerRequestFilter>(filter); registration.setOrder(Ordered.LOWEST_PRECEDENCE); return registration;
    }
  }
}
