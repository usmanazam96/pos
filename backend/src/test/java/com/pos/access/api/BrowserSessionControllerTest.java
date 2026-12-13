package com.pos.access.api;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.matchesPattern;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.pos.PosApplication;
import com.pos.access.application.AccessPolicy;
import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.CurrentAccessService;
import jakarta.servlet.http.Cookie;
import java.util.UUID;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.AuthenticationCredentialsNotFoundException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(classes = PosApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
class BrowserSessionControllerTest {

  @Autowired
  private MockMvc mockMvc;

  @Autowired
  private BrowserSessionService browserSessionService;

  @Autowired
  private JdbcClient jdbcClient;

  @Autowired
  private PasswordEncoder passwordEncoder;

  @Autowired
  private CurrentAccessService currentAccessService;

  @Autowired
  private AccessPolicy accessPolicy;

  @BeforeEach
  void resetIdentityData() {
    jdbcClient.sql("delete from outbox_event").update();
    jdbcClient.sql("delete from audit_event").update();
    jdbcClient.sql("delete from audit_stream").update();
    jdbcClient.sql("delete from browser_session").update();
    jdbcClient.sql("delete from user_role_grant").update();
    jdbcClient.sql("delete from access_role_permission").update();
    jdbcClient.sql("delete from access_role").update();
    jdbcClient.sql("delete from access_permission").update();
    jdbcClient.sql("delete from app_user_branch").update();
    jdbcClient.sql("delete from app_user_business").update();
    jdbcClient.sql("delete from branch").update();
    jdbcClient.sql("delete from business").update();
    jdbcClient.sql("delete from app_user").update();
  }

  @Test
  void createsSecurePreSessionAndReturnsCsrfTokenWithoutCaching() throws Exception {
    mockMvc.perform(get("/api/v1/browser/csrf"))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
            matchesPattern("__Host-pos-pre-session=[A-Za-z0-9_-]+;.*"),
            containsString("Path=/"),
            containsString("Max-Age=300"),
            containsString("Secure"),
            containsString("HttpOnly"),
            containsString("SameSite=Lax"))))
        .andExpect(jsonPath("$.csrfToken", matchesPattern("[A-Za-z0-9_-]{43}")))
        .andExpect(jsonPath("$.expiresAt").isString());
  }

  @Test
  void returnsCsrfBoundToAnActiveAuthenticatedSession() throws Exception {
    var session = createAuthenticatedSession();
    var storedIdleExpiry = jdbcClient.sql("select idle_expires_at from browser_session")
        .query(Instant.class)
        .single();

    mockMvc.perform(get("/api/v1/browser/csrf")
            .cookie(new Cookie("__Host-pos-session", session.sessionId())))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
        .andExpect(jsonPath("$.csrfToken").value(session.csrfToken()))
        .andExpect(jsonPath("$.expiresAt").value(storedIdleExpiry.toString()));
  }

  @Test
  void deniesUnmappedRoutes() throws Exception {
    mockMvc.perform(get("/api/v1/unmapped"))
        .andExpect(status().isForbidden());
  }

  @ParameterizedTest
  @CsvSource({
      "HEAD, /api/v1/browser/csrf",
      "OPTIONS, /api/v1/browser/csrf",
      "POST, /api/v1/browser/csrf",
      "GET, /api/v1/browser/login",
      "DELETE, /api/v1/browser/login",
      "POST, /api/v1/browser/context",
      "POST, /api/v1/browser/context-options",
      "GET, /api/v1/browser/context-switch",
      "GET, /api/v1/browser/rotate",
      "GET, /api/v1/browser/logout",
      "HEAD, /api/v1/access/me",
      "GET, /api/v1/access/me/extra",
      "GET, /api/v2/access/me"
  })
  void rejectsUnregisteredMethodsAndPathsEvenWithSpringCsrf(String method, String path) throws Exception {
    mockMvc.perform(request(HttpMethod.valueOf(method), path).with(csrf()))
        .andExpect(status().isForbidden())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
  }

  @Test
  void springCsrfCannotReplaceTheSessionAdaptersOriginAndTokenChecks() throws Exception {
    mockMvc.perform(post("/api/v1/browser/login").with(csrf())
            .contentType("application/json")
            .content("""
                {"username":"operator@example.com","password":"correct-password"}
                """))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
  }

  @Test
  void recoversContextFromActiveAuthenticatedSessionWithoutExtendingExpiry() throws Exception {
    var userId = createUser();
    var preSession = browserSessionService.createPreSession();
    var session = browserSessionService.createAuthenticatedSession(
        preSession.sessionId(),
        new com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser(userId, "Store Operator"));
    var initialIdleExpiry = jdbcClient.sql(
            "select idle_expires_at from browser_session where user_id = ?")
        .param(userId)
        .query(Instant.class)
        .single();

    mockMvc.perform(get("/api/v1/browser/context")
            .cookie(new Cookie("__Host-pos-session", session.sessionId())))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.userId").value(userId.toString()))
        .andExpect(jsonPath("$.displayName").value("Store Operator"))
        .andExpect(jsonPath("$.csrfToken", matchesPattern("[A-Za-z0-9_-]{43}")))
        .andExpect(jsonPath("$.idleExpiresAt").value(initialIdleExpiry.toString()))
        .andExpect(jsonPath("$.absoluteExpiresAt").isString());

    var storedIdleExpiry = jdbcClient.sql(
            "select idle_expires_at from browser_session where user_id = ?")
        .param(userId)
        .query(Instant.class)
        .single();
    assertEquals(initialIdleExpiry, storedIdleExpiry);
  }

  @Test
  void rejectsAndRemovesExpiredAuthenticatedSession() throws Exception {
    var userId = createUser();
    var preSession = browserSessionService.createPreSession();
    var session = browserSessionService.createAuthenticatedSession(
        preSession.sessionId(),
        new com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser(userId, "Store Operator"));
    jdbcClient.sql("update browser_session set idle_expires_at = ? where user_id = ?")
        .params(Instant.parse("2000-01-01T00:00:00Z"), userId)
        .update();

    mockMvc.perform(get("/api/v1/browser/context")
            .cookie(new Cookie("__Host-pos-session", session.sessionId())))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));

    var sessionCount = jdbcClient.sql("select count(*) from browser_session where user_id = ?")
        .param(userId)
        .query(Long.class)
        .single();
    assertEquals(0, sessionCount);
  }

  @Test
  void rotatesAnAuthenticatedSessionAndRejectsReuseOfTheOldSession() throws Exception {
    var session = createAuthenticatedSession();
    var storedAbsoluteExpiry = jdbcClient.sql("select absolute_expires_at from browser_session")
        .query(Instant.class)
        .single();

    var result = mockMvc.perform(post("/api/v1/browser/rotate")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", session.csrfToken()))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("__Host-pos-session=")))
        .andExpect(jsonPath("$.csrfToken", matchesPattern("[A-Za-z0-9_-]{43}")))
        .andExpect(jsonPath("$.absoluteExpiresAt").value(storedAbsoluteExpiry.toString()))
        .andReturn();

    var rotatedCookie = result.getResponse().getCookie("__Host-pos-session");
    assertTrue(rotatedCookie != null && !rotatedCookie.getValue().equals(session.sessionId()));

    mockMvc.perform(post("/api/v1/browser/rotate")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", session.csrfToken()))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("SESSION_ROTATED"));
  }

  @Test
  void rejectsAuthenticatedCommandsWithAnInvalidOriginOrCsrfToken() throws Exception {
    var session = createAuthenticatedSession();

    mockMvc.perform(post("/api/v1/browser/rotate")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://attacker.example")
            .header("X-CSRF-Token", session.csrfToken()))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));

    mockMvc.perform(post("/api/v1/browser/rotate")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", "wrong-token"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  @Test
  void logsOutAndRevokesTheCurrentBrowserSession() throws Exception {
    var session = createAuthenticatedSession();

    mockMvc.perform(post("/api/v1/browser/logout")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", session.csrfToken()))
        .andExpect(status().isNoContent())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(header().string(HttpHeaders.SET_COOKIE, allOf(
            containsString("__Host-pos-session=;"), containsString("Max-Age=0"))));

    mockMvc.perform(get("/api/v1/browser/context")
            .cookie(new Cookie("__Host-pos-session", session.sessionId())))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
  }

  @Test
  void listsOnlyBusinessesAndBranchesAuthorizedForTheCurrentUser() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();

    mockMvc.perform(get("/api/v1/browser/context-options")
            .cookie(new Cookie("__Host-pos-session", session.sessionId())))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.items.length()").value(1))
        .andExpect(jsonPath("$.items[0].businessId").value(membership.businessId().toString()))
        .andExpect(jsonPath("$.items[0].name").value("Main Business"))
        .andExpect(jsonPath("$.items[0].authorizedBranches.length()").value(1))
        .andExpect(jsonPath("$.items[0].authorizedBranches[0].id").value(membership.branchId().toString()))
        .andExpect(jsonPath("$.completeness").value("COMPLETE"));
  }

  @Test
  void switchesToAnAuthorizedContextAndInvalidatesThePreviousSession() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();

    var result = mockMvc.perform(post("/api/v1/browser/context-switch")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", session.csrfToken())
            .contentType("application/json")
            .content("""
                {"targetBusinessId":"%s","branchId":"%s"}
                """.formatted(membership.businessId(), membership.branchId())))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(header().string(HttpHeaders.SET_COOKIE, containsString("__Host-pos-session=")))
        .andExpect(jsonPath("$.businessId").value(membership.businessId().toString()))
        .andExpect(jsonPath("$.activeBranchId").value(membership.branchId().toString()))
        .andExpect(jsonPath("$.authorizedBranches[0].id").value(membership.branchId().toString()))
        .andExpect(jsonPath("$.csrfToken", matchesPattern("[A-Za-z0-9_-]{43}")))
        .andReturn();

    var replacement = result.getResponse().getCookie("__Host-pos-session");
    assertTrue(replacement != null && !replacement.getValue().equals(session.sessionId()));

    mockMvc.perform(get("/api/v1/browser/context")
            .cookie(new Cookie("__Host-pos-session", session.sessionId())))
        .andExpect(status().isUnauthorized());

    mockMvc.perform(get("/api/v1/browser/context")
            .cookie(replacement))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.businessId").value(membership.businessId().toString()))
        .andExpect(jsonPath("$.activeBranchId").value(membership.branchId().toString()));
  }

  @Test
  void auditInsertFailureReturnsSanitizedErrorAndLeavesOriginalSessionUsable() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    jdbcClient.sql("""
            alter table audit_event add constraint ck_test_audit_write_failure
            check (tenant_id <> cast('%s' as uuid))
            """.formatted(membership.businessId())).update();
    try {
      var response = mockMvc.perform(post("/api/v1/browser/context-switch")
              .cookie(new Cookie("__Host-pos-session", session.sessionId()))
              .header(HttpHeaders.ORIGIN, "https://localhost:5173")
              .header("X-CSRF-Token", session.csrfToken())
              .contentType("application/json")
              .content("""
                  {"targetBusinessId":"%s","branchId":"%s"}
                  """.formatted(membership.businessId(), membership.branchId())))
          .andExpect(status().isServiceUnavailable())
          .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
          .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
          .andExpect(jsonPath("$.code").value("AUDIT_UNAVAILABLE"))
          .andExpect(jsonPath("$.status").value(503))
          .andExpect(jsonPath("$.type").value("urn:retail:error:audit-unavailable"))
          .andExpect(jsonPath("$.correlationId").isString())
          .andReturn().getResponse().getContentAsString();
      assertFalse(response.contains("audit_event"));
      assertFalse(response.contains("ck_test_audit_write_failure"));
      assertFalse(response.contains(session.sessionId()));
      assertFalse(response.contains(session.csrfToken()));
      assertTrue(browserSessionService.recoverAuthenticatedSession(session.sessionId()).isPresent());
      assertEquals(1, jdbcClient.sql("select count(*) from browser_session").query(Integer.class).single());
      assertEquals(0, jdbcClient.sql("select count(*) from audit_event").query(Integer.class).single());
      assertEquals(0, jdbcClient.sql("select count(*) from audit_stream").query(Integer.class).single());
    } finally {
      jdbcClient.sql("alter table audit_event drop constraint ck_test_audit_write_failure").update();
    }
    selectWorkspace(session, membership);
    assertEquals(1L, jdbcClient.sql("select sequence_no from audit_event").query(Long.class).single());
  }

  @Test
  void deniesContextSelectionWhenTheBranchIsNotAuthorizedForTheUser() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    var unauthorizedBranchId = UUID.randomUUID();
    jdbcClient.sql("insert into branch (id, business_id, name) values (?, ?, ?)")
        .params(unauthorizedBranchId, membership.businessId(), "Restricted Branch")
        .update();

    mockMvc.perform(post("/api/v1/browser/context-switch")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", session.csrfToken())
            .contentType("application/json")
            .content("""
                {"targetBusinessId":"%s","branchId":"%s"}
                """.formatted(membership.businessId(), unauthorizedBranchId)))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  void derivesCapabilitiesOnlyFromLiveRolesApplicableToTheSelectedScope() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    var otherBranchId = UUID.randomUUID();
    jdbcClient.sql("insert into branch (id, business_id, name) values (?, ?, ?)")
        .params(otherBranchId, membership.businessId(), "Other Store")
        .update();

    grantPermission("settings.read", membership, "ORGANIZATION", null, null, false);
    grantPermission("catalog.read", membership, "BRANCH", membership.branchId(), null, false);
    grantPermission("inventory.read", membership, "BRANCH", otherBranchId, null, false);
    grantPermission("pos.read", membership, "BRANCH", membership.branchId(), Instant.now().minusSeconds(60), false);
    grantPermission("catalog.manage", membership, "BRANCH", membership.branchId(), null, true);

    mockMvc.perform(post("/api/v1/browser/context-switch")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", session.csrfToken())
            .contentType("application/json")
            .content("""
                {"targetBusinessId":"%s","branchId":"%s"}
                """.formatted(membership.businessId(), membership.branchId())))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.capabilities", containsInAnyOrder("settings.read", "catalog.read")));
  }

  @Test
  void rejectsAuthenticatedCommandsWhenTheAuthorizationEpochChanges() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    var switched = mockMvc.perform(post("/api/v1/browser/context-switch")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", session.csrfToken())
            .contentType("application/json")
            .content("""
                {"targetBusinessId":"%s","branchId":"%s"}
                """.formatted(membership.businessId(), membership.branchId())))
        .andExpect(status().isOk())
        .andReturn();
    var replacement = switched.getResponse().getCookie("__Host-pos-session");
    String csrfToken = com.jayway.jsonpath.JsonPath.read(
        switched.getResponse().getContentAsString(), "$.csrfToken");
    jdbcClient.sql("""
            update app_user_business
            set authorization_epoch = authorization_epoch + 1
            where business_id = ?
            """)
        .param(membership.businessId())
        .update();

    mockMvc.perform(post("/api/v1/browser/rotate")
            .cookie(replacement)
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", csrfToken))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
  }

  @Test
  void rejectsLoginWithoutBoundCsrfToken() throws Exception {
    mockMvc.perform(post("/api/v1/browser/login")
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .contentType("application/json")
            .content("""
                {"username":"operator@example.com","password":"incorrect"}
                """))
        .andExpect(status().isForbidden())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  @Test
  void returnsUniformErrorForInvalidCredentialsAfterCsrfValidation() throws Exception {
    var preSession = browserSessionService.createPreSession();

    mockMvc.perform(post("/api/v1/browser/login")
            .cookie(new Cookie("__Host-pos-pre-session", preSession.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", preSession.csrfToken())
            .contentType("application/json")
            .content("""
                {"username":"operator@example.com","password":"incorrect"}
                """))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"));
  }

  @Test
  void authenticatesUserRotatesCookieAndConsumesPreSession() throws Exception {
    var userId = createUser();
    var preSession = browserSessionService.createPreSession();

    mockMvc.perform(post("/api/v1/browser/login")
            .cookie(new Cookie("__Host-pos-pre-session", preSession.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", preSession.csrfToken())
            .contentType("application/json")
            .content("""
                {"username":"operator@example.com","password":"correct-password"}
                """))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(result -> {
          var cookies = result.getResponse().getHeaders(HttpHeaders.SET_COOKIE);
          assertTrue(cookies.stream().anyMatch(value -> value.startsWith("__Host-pos-session=")));
          assertTrue(cookies.stream().anyMatch(value -> value.startsWith("__Host-pos-pre-session=;")));
        })
        .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
        .andExpect(jsonPath("$.context.userId").value(userId.toString()))
        .andExpect(jsonPath("$.context.displayName").value("Store Operator"))
        .andExpect(jsonPath("$.context.csrfToken", matchesPattern("[A-Za-z0-9_-]{43}")));

    mockMvc.perform(post("/api/v1/browser/login")
            .cookie(new Cookie("__Host-pos-pre-session", preSession.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", preSession.csrfToken())
            .contentType("application/json")
            .content("""
                {"username":"operator@example.com","password":"correct-password"}
                """))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("CSRF_INVALID"));
  }

  @Test
  void rejectsCurrentAccessReadWithoutAVerifiedSession() throws Exception {
    mockMvc.perform(get("/api/v1/access/me"))
        .andExpect(status().isUnauthorized())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
  }

  @Test
  void requiresWorkspaceSelectionBeforeCurrentAccessRead() throws Exception {
    var session = createAuthenticatedSession();
    mockMvc.perform(get("/api/v1/access/me")
            .cookie(new Cookie("__Host-pos-session", session.sessionId())))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("CONTEXT_SELECTION_REQUIRED"));
  }

  @Test
  void returnsOnlyCurrentScopedAccessWithoutSessionSecretsOrExtendingExpiry() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    grantPermission("catalog.read", membership, "BRANCH", membership.branchId(), null, false);
    grantPermission("settings.read", membership, "ORGANIZATION", null, null, false);
    grantPermission("catalog.manage", membership, "BRANCH", membership.branchId(), null, true);
    var cookie = selectWorkspace(session, membership);
    var idleExpiry = jdbcClient.sql("select idle_expires_at from browser_session where rotated_at is null")
        .query(Instant.class).single();

    mockMvc.perform(get("/api/v1/access/me").cookie(cookie)
            .header("X-Tenant-Id", UUID.randomUUID().toString()))
        .andExpect(status().isOk())
        .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store"))
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE))
        .andExpect(jsonPath("$.displayName").value("Store Operator"))
        .andExpect(jsonPath("$.authorizedBranches[0].id").value(membership.branchId().toString()))
        .andExpect(jsonPath("$.permissions", containsInAnyOrder("catalog.read", "settings.read")))
        .andExpect(jsonPath("$.authorizationEpoch").value(0))
        .andExpect(jsonPath("$.fieldCapabilities").isEmpty())
        .andExpect(jsonPath("$.csrfToken").doesNotExist())
        .andExpect(jsonPath("$.passwordHash").doesNotExist())
        .andExpect(jsonPath("$.sessionId").doesNotExist());
    assertEquals(idleExpiry, jdbcClient.sql(
            "select idle_expires_at from browser_session where rotated_at is null")
        .query(Instant.class).single());

    jdbcClient.sql("update user_role_grant set revoked_at = ? where scope_kind = 'BRANCH'")
        .param(Instant.now()).update();
    mockMvc.perform(get("/api/v1/access/me").cookie(cookie))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.permissions", containsInAnyOrder("settings.read")));
    mockMvc.perform(get("/api/v1/unmapped").cookie(cookie))
        .andExpect(status().isForbidden());
  }

  @Test
  void deniesCurrentAccessAfterEpochChangeOrDisable() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    var cookie = selectWorkspace(session, membership);
    jdbcClient.sql("update app_user_business set authorization_epoch = authorization_epoch + 1")
        .update();
    mockMvc.perform(get("/api/v1/access/me").cookie(cookie))
        .andExpect(status().isUnauthorized());

    var preSession = browserSessionService.createPreSession();
    var userId = jdbcClient.sql("select id from app_user").query(UUID.class).single();
    var fresh = browserSessionService.createAuthenticatedSession(preSession.sessionId(),
        new com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser(userId, "Store Operator"));
    var freshCookie = selectWorkspace(fresh, membership);
    jdbcClient.sql("update app_user set enabled = false").update();
    mockMvc.perform(get("/api/v1/access/me").cookie(freshCookie))
        .andExpect(status().isUnauthorized());
  }

  @Test
  void deniesCurrentAccessIfSelectedBranchMembershipIsRemoved() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    var cookie = selectWorkspace(session, membership);
    jdbcClient.sql("delete from app_user_branch").update();
    mockMvc.perform(get("/api/v1/access/me").cookie(cookie))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("FORBIDDEN"));
  }

  @Test
  void rejectsRotatedAndExpiredSessionsForCurrentAccess() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    var cookie = selectWorkspace(session, membership);
    mockMvc.perform(get("/api/v1/access/me")
            .cookie(new Cookie("__Host-pos-session", session.sessionId())))
        .andExpect(status().isUnauthorized());
    jdbcClient.sql("update browser_session set idle_expires_at = ? where rotated_at is null")
        .param(Instant.now().minusSeconds(60)).update();
    mockMvc.perform(get("/api/v1/access/me").cookie(cookie))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("SESSION_EXPIRED"));
  }

  @Test
  void currentAccessServiceRequiresAuthenticationOutsideTheController() {
    SecurityContextHolder.clearContext();
    assertThrows(AuthenticationCredentialsNotFoundException.class,
        () -> currentAccessService.currentAccess());
  }

  @Test
  void accessPolicyRequiresAuthenticationOutsideTheController() {
    SecurityContextHolder.clearContext();
    assertThrows(AuthenticationCredentialsNotFoundException.class,
        () -> accessPolicy.require(null, "catalog.read", null));
  }

  @Test
  void rejectsWritesAndDoesNotReuseAuthenticationOnTheNextRequest() throws Exception {
    var session = createAuthenticatedSession();
    var membership = createContextMembership();
    var cookie = selectWorkspace(session, membership);
    mockMvc.perform(get("/api/v1/access/me").cookie(cookie))
        .andExpect(status().isOk())
        .andExpect(header().doesNotExist(HttpHeaders.SET_COOKIE));
    mockMvc.perform(get("/api/v1/access/me"))
        .andExpect(status().isUnauthorized());
    mockMvc.perform(post("/api/v1/access/me").cookie(cookie))
        .andExpect(status().isForbidden());
    mockMvc.perform(post("/api/v1/browser/context").cookie(cookie).with(csrf()))
        .andExpect(status().isForbidden());
    mockMvc.perform(get("/api/v1/access/me/extra").cookie(cookie))
        .andExpect(status().isForbidden());
  }

  private Cookie selectWorkspace(
      BrowserSessionService.AuthenticatedSession session, ContextMembership membership) throws Exception {
    return mockMvc.perform(post("/api/v1/browser/context-switch")
            .cookie(new Cookie("__Host-pos-session", session.sessionId()))
            .header(HttpHeaders.ORIGIN, "https://localhost:5173")
            .header("X-CSRF-Token", session.csrfToken())
            .contentType("application/json")
            .content("""
                {"targetBusinessId":"%s","branchId":"%s"}
                """.formatted(membership.businessId(), membership.branchId())))
        .andExpect(status().isOk())
        .andReturn().getResponse().getCookie("__Host-pos-session");
  }

  private UUID createUser() {
    var userId = UUID.randomUUID();
    jdbcClient.sql("insert into app_user (id, username, display_name, password_hash, enabled) values (?, ?, ?, ?, ?)")
        .params(userId, "operator@example.com", "Store Operator", passwordEncoder.encode("correct-password"), true)
        .update();
    return userId;
  }

  private BrowserSessionService.AuthenticatedSession createAuthenticatedSession() {
    var userId = createUser();
    var preSession = browserSessionService.createPreSession();
    return browserSessionService.createAuthenticatedSession(
        preSession.sessionId(),
        new com.pos.access.application.CredentialAuthenticationService.AuthenticatedUser(userId, "Store Operator"));
  }

  private ContextMembership createContextMembership() {
    var userId = jdbcClient.sql("select id from app_user").query(UUID.class).single();
    var businessId = UUID.randomUUID();
    var branchId = UUID.randomUUID();
    jdbcClient.sql("insert into business (id, name) values (?, ?)")
        .params(businessId, "Main Business")
        .update();
    jdbcClient.sql("insert into branch (id, business_id, name) values (?, ?, ?)")
        .params(branchId, businessId, "Main Store")
        .update();
    jdbcClient.sql("insert into app_user_business (user_id, business_id) values (?, ?)")
        .params(userId, businessId)
        .update();
    jdbcClient.sql("insert into app_user_branch (user_id, branch_id) values (?, ?)")
        .params(userId, branchId)
        .update();
    return new ContextMembership(businessId, branchId);
  }

  private void grantPermission(
      String permissionCode,
      ContextMembership membership,
      String scopeKind,
      UUID branchId,
      Instant effectiveTo,
      boolean revoked) {
    var userId = jdbcClient.sql("select id from app_user").query(UUID.class).single();
    var roleId = UUID.randomUUID();
    jdbcClient.sql("""
            insert into access_permission
              (code, resource, action, risk_level, sensitivity, delegation_class)
            values (?, ?, ?, ?, ?, ?)
            """)
        .params(permissionCode, permissionCode.split("\\.")[0], "READ", "LOW", "INTERNAL", "STANDARD")
        .update();
    jdbcClient.sql("""
            insert into access_role (id, business_id, name, active, version)
            values (?, ?, ?, ?, ?)
            """)
        .params(roleId, membership.businessId(), permissionCode + " role", true, 1)
        .update();
    jdbcClient.sql("insert into access_role_permission (role_id, permission_code) values (?, ?)")
        .params(roleId, permissionCode)
        .update();
    jdbcClient.sql("""
            insert into user_role_grant
              (id, user_id, role_id, scope_kind, branch_id, effective_from, effective_to,
               revoked_at, reason, version)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
            """)
        .params(UUID.randomUUID(), userId, roleId, scopeKind, branchId,
            Instant.now().minusSeconds(120), effectiveTo, revoked ? Instant.now() : null,
            "Test assignment", 1)
        .update();
  }

  private record ContextMembership(UUID businessId, UUID branchId) {
  }
}
