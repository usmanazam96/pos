package com.pos.catalog.application;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.pos.PosApplication;
import com.pos.pos.application.CashModels;
import com.pos.tax.application.TaxPolicyModels;
import com.pos.compliance.application.ComplianceClassificationModels;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import org.springframework.boot.webmvc.test.autoconfigure.MockMvcPrint;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Full filter/controller/owner acceptance; no mocked owners, grants outside the disposable fixture, or network devices. */
@SpringBootTest(classes = PosApplication.class)
@AutoConfigureMockMvc(print = MockMvcPrint.NONE)
@Testcontainers
class PostgreSqlCashCounterAcceptanceIT extends CashSaleWorkflowContract {
  @Container static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer("postgres:17.6");
  @DynamicPropertySource static void database(DynamicPropertyRegistry properties) {
    properties.add("spring.datasource.url", POSTGRES::getJdbcUrl);
    properties.add("spring.datasource.username", POSTGRES::getUsername);
    properties.add("spring.datasource.password", POSTGRES::getPassword);
  }
  @Autowired MockMvc http;
  @Autowired PasswordEncoder passwords;
  private final JsonMapper json = JsonMapper.builder().build();
  private record Browser(Cookie cookie, String csrf) {}
  private record Prepared(UUID id, String digest) {}

  private JsonNode body(ResultActions action) throws Exception {
    return json.readTree(action.andReturn().getResponse().getContentAsString());
  }
  private Browser login(UUID operator, UUID selectedBranch) throws Exception {
    // Credentials and grants exist only in this suite's disposable, randomly scoped fixture.
    jdbc.sql("update app_user set password_hash=? where id=?").params(passwords.encode("acceptance-only-password"), operator).update();
    SecurityContextHolder.clearContext();
    var csrf = http.perform(get("/api/v1/browser/csrf")).andExpect(status().isOk()).andReturn().getResponse();
    var authenticated = http.perform(MockMvcRequestBuilders.post("/api/v1/browser/login")
        .cookie(csrf.getCookie("__Host-pos-pre-session"))
        .header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", json.readTree(csrf.getContentAsString()).path("csrfToken").asText())
        .contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(java.util.Map.of("username", operator.toString(), "password", "acceptance-only-password"))))
        .andExpect(status().isOk()).andReturn().getResponse();
    var switched = http.perform(MockMvcRequestBuilders.post("/api/v1/browser/context-switch")
        .cookie(authenticated.getCookie("__Host-pos-session"))
        .header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", json.readTree(authenticated.getContentAsString()).path("context").path("csrfToken").asText())
        .contentType(MediaType.APPLICATION_JSON)
        .content(json.writeValueAsString(java.util.Map.of("targetBusinessId", tenant, "branchId", selectedBranch))))
        .andExpect(status().isOk()).andReturn().getResponse();
    return new Browser(switched.getCookie("__Host-pos-session"), json.readTree(switched.getContentAsString()).path("csrfToken").asText());
  }
  private ResultActions read(Browser browser, String path) throws Exception {
    return http.perform(get(path).cookie(browser.cookie()));
  }
  private ResultActions command(Browser browser, String path, UUID key, Object input) throws Exception {
    return http.perform(MockMvcRequestBuilders.post(path).cookie(browser.cookie()).header("Origin", "https://localhost:5173")
        .header("X-CSRF-Token", browser.csrf()).header("Idempotency-Key", key).header("If-Match", "\"0\"")
        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(input)));
  }
  private Prepared prepareHttp(Browser browser, UUID session) throws Exception {
    var response = command(browser, "/api/v1/pos/cash-sessions/" + session + "/preparations", UUID.randomUUID(), saleInput())
        .andExpect(status().isCreated());
    var id = UUID.fromString(body(response).path("id").asText());
    var source = body(read(browser, "/api/v1/pos/cash-preparations/" + id).andExpect(status().isOk()));
    assertEquals(variant.toString(), source.path("facts").path("variantId").asText());
    assertEquals("236.00", source.path("facts").path("tax").path("gross").asText());
    assertEquals("64.00", source.path("facts").path("change").asText());
    return new Prepared(id, source.path("digest").asText());
  }
  private String postPath(Prepared preparation) { return "/api/v1/pos/cash-preparations/" + preparation.id() + "/post"; }
  private Object postingInput(Prepared preparation) { return java.util.Map.of("preparationDigest", preparation.digest(), "reason", "Operator confirmed received cash"); }

  @Test void authenticatedCounterResolvesPreparesPostsAndReadsFrozenReceiptThroughRealOwners() throws Exception {
    prepare(); approveEligibility(); var register = register();
    var browser = login(user, branch);
    read(browser, "/api/v1/access/me").andExpect(status().isOk());
    read(browser, "/api/v1/pos/cash-registers").andExpect(status().isOk());
    var opened = command(browser, "/api/v1/pos/cash-registers/" + register + "/sessions", UUID.randomUUID(), new CashModels.OpenInput("100.00", "Counted acceptance float"))
        .andExpect(status().isCreated());
    var session = UUID.fromString(body(opened).path("id").asText());
    read(browser, "/api/v1/pos/cash-registers/" + register + "/session").andExpect(status().isOk()).andExpect(jsonPath("$.ownerId").value(user.toString()));
    var resolved = http.perform(MockMvcRequestBuilders.post("/api/v1/catalog/identifiers/resolve").cookie(browser.cookie())
        .header("Origin", "https://localhost:5173").header("X-CSRF-Token", browser.csrf())
        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(java.util.Map.of("rawValue", EAN, "symbology", "EAN_13"))))
        .andExpect(status().isOk()).andExpect(jsonPath("$.variantId").value(variant.toString()))
        .andExpect(jsonPath("$.unitId").value(unit.toString()));
    assertEquals("1", body(resolved).path("baseFactor").asText());
    read(browser, "/api/v1/inventory/locations").andExpect(status().isOk());
    var preparation = prepareHttp(browser, session);
    assertEquals(0, count("pos_cash_invoice")); // Preparation is neither posting nor reservation.
    var posted = command(browser, postPath(preparation), UUID.randomUUID(), postingInput(preparation)).andExpect(status().isCreated());
    var invoice = body(posted).path("invoiceId").asText();
    read(browser, "/api/v1/pos/cash-invoices/" + invoice).andExpect(status().isOk()).andExpect(jsonPath("$.preparationDigest").value(preparation.digest()));
    var document = body(read(browser, "/api/v1/pos/cash-invoices/" + invoice + "/receipt")
        .andExpect(status().isOk()).andExpect(header().string("Cache-Control", "no-store"))
        .andExpect(header().string("Vary", "Cookie")));
    assertEquals("236.00", document.path("receipt").path("gross").asText());
    assertEquals("64.00", document.path("receipt").path("change").asText());
    assertEquals(64, document.path("digest").asText().length());
    assertFalse(document.toString().contains("cost"));
    read(browser, "/api/v1/inventory/availability/" + location + "/" + variant).andExpect(status().isOk()).andExpect(jsonPath("$.availableToSell").value("8"));
    assertEquals(1, count("pos_cash_invoice")); assertEquals(1, count("inventory_sale_issue"));
    assertEquals(1, count("pos_cash_sale_movement")); assertEquals(1, count("pos_cash_receipt"));
    as(user, branch); assertEquals("80", stock.valuation(variant).carryingValuePkr());
    assertEquals("336.00", jdbc.sql("select sum(amount) from pos_cash_ledger where tenant_id=? and session_id=?").params(tenant, session).query(java.math.BigDecimal.class).single().setScale(2).toPlainString());
  }

  @Test void discardedPostResponseRecoversOriginalInvoiceAfterStopAndTaxSuspensionAndReceiptReadFailure() throws Exception {
    var session = readySession(); var browser = login(user, branch); var preparation = prepareHttp(browser, session); var key = UUID.randomUUID();
    // Deliberately lose the successful response: the client has no invoice reference until original-command recovery.
    command(browser, postPath(preparation), key, postingInput(preparation)).andExpect(status().isCreated());
    as(user, branch); cash.stop(UUID.randomUUID(), session, 0, new CashModels.Reason("Stop drawer after unknown outcome"));
    as(reviewer, branch); policies.suspend(UUID.randomUUID(), policy, 1, new TaxPolicyModels.Reason("Suspend after committed sale"));
    SecurityContextHolder.clearContext();
    var recovered = body(command(browser, postPath(preparation), key, postingInput(preparation)).andExpect(status().isCreated()));
    var invoice = recovered.path("invoiceId").asText();
    var path = "/api/v1/pos/cash-invoices/" + invoice + "/receipt";
    http.perform(get(path)).andExpect(status().isUnauthorized()); // A failed follow-up read cannot undo the sale.
    var frozen = body(read(browser, path).andExpect(status().isOk()));
    jdbc.sql("update business set name='Later renamed merchant' where id=?").param(tenant).update();
    assertEquals(frozen, body(read(browser, path).andExpect(status().isOk())));
    assertEquals(recovered, body(command(browser, postPath(preparation), key, postingInput(preparation)).andExpect(status().isCreated())));
    command(browser, postPath(preparation), UUID.randomUUID(), postingInput(preparation)).andExpect(status().isConflict());
    assertEquals(1, count("pos_cash_invoice")); assertEquals(1, count("pos_cash_receipt"));
    assertEquals(1, count("inventory_sale_issue")); assertEquals(1, count("pos_cash_sale_movement"));
  }

  @Test void freshCounterCommandsCannotBorrowHistoricalTaxOrApplicableCompliance() throws Exception {
    var session = readySession(); var browser = login(user, branch); var preparation = prepareHttp(browser, session);
    as(reviewer, otherBranch); classifications.withdraw(UUID.randomUUID(), classificationIds.get(otherBranch), 1, new ComplianceClassificationModels.Reason("Reclassify acceptance product"));
    classification(otherBranch, ComplianceClassificationModels.Applicability.APPLICABLE); SecurityContextHolder.clearContext();
    command(browser, postPath(preparation), UUID.randomUUID(), postingInput(preparation)).andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("COMPLIANCE_PROFILE_CONTROLS_REQUIRED"));
    command(browser, "/api/v1/pos/cash-sessions/" + session + "/preparations", UUID.randomUUID(), saleInput()).andExpect(status().isConflict());
    assertEquals(0, count("pos_cash_invoice")); assertEquals(0, count("inventory_sale_issue")); assertEquals(0, count("pos_cash_sale_movement"));
  }

  @Test void csrfBranchOwnershipAndCurrentPostGrantRemainRequiredForOriginalRecovery() throws Exception {
    var session = readySession(); var browser = login(user, branch); var preparation = prepareHttp(browser, session); var key = UUID.randomUUID();
    http.perform(MockMvcRequestBuilders.post(postPath(preparation)).cookie(browser.cookie()).header("Origin", "https://localhost:5173")
        .header("Idempotency-Key", key).header("If-Match", "\"0\"").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(postingInput(preparation))))
        .andExpect(status().isForbidden());
    assertEquals(0, count("pos_cash_invoice"));
    command(browser, postPath(preparation), key, postingInput(preparation)).andExpect(status().isCreated());
    var wrongBranch = login(user, otherBranch);
    command(wrongBranch, postPath(preparation), key, postingInput(preparation)).andExpect(status().isNotFound());
    var otherOperator = login(reviewer, branch);
    command(otherOperator, postPath(preparation), key, postingInput(preparation)).andExpect(status().isForbidden());
    jdbc.sql("delete from access_role_permission where role_id=? and permission_code='pos.cash.sales.post'").param(role).update();
    command(browser, postPath(preparation), key, postingInput(preparation)).andExpect(status().isForbidden());
    read(browser, "/api/v1/pos/cash-preparations/" + preparation.id()).andExpect(status().isOk());
    assertEquals(1, count("pos_cash_invoice")); assertEquals(1, count("inventory_sale_issue"));
  }
}
