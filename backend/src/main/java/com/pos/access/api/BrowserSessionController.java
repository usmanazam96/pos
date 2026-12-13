package com.pos.access.api;

import com.pos.access.application.BrowserSessionService;
import com.pos.access.application.BrowserSessionService.BranchOption;
import com.pos.access.application.BrowserSessionService.SessionValidation;
import com.pos.access.application.CredentialAuthenticationService;
import com.pos.platform.audit.AuditRecorder.AuditUnavailableException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/browser")
public class BrowserSessionController {

  private static final String PRE_SESSION_COOKIE = "__Host-pos-pre-session";
  private static final String SESSION_COOKIE = "__Host-pos-session";

  private final BrowserSessionService browserSessionService;
  private final CredentialAuthenticationService credentialAuthenticationService;
  private final String allowedOrigin;

  public BrowserSessionController(
      BrowserSessionService browserSessionService,
      CredentialAuthenticationService credentialAuthenticationService,
      @Value("${pos.browser.allowed-origin:https://localhost:5173}") String allowedOrigin) {
    this.browserSessionService = browserSessionService;
    this.credentialAuthenticationService = credentialAuthenticationService;
    this.allowedOrigin = allowedOrigin;
  }

  @PostMapping("/login")
  public ResponseEntity<?> login(
      @Valid @RequestBody LoginRequest loginRequest,
      @RequestHeader(value = "Origin", required = false) String origin,
      @RequestHeader(value = "X-CSRF-Token", required = false) String csrfToken,
      HttpServletRequest request) {
    var preSessionId = Arrays.stream(request.getCookies() == null ? new Cookie[0] : request.getCookies())
        .filter(cookie -> PRE_SESSION_COOKIE.equals(cookie.getName()))
        .map(Cookie::getValue)
        .findFirst()
        .orElse(null);

    if (!allowedOrigin.equals(origin) || !browserSessionService.isValidPreSession(preSessionId, csrfToken)) {
      return problem(403, "CSRF_INVALID", "The security token is invalid or expired");
    }

    var user = credentialAuthenticationService.authenticate(loginRequest.username(), loginRequest.password());
    if (user.isEmpty()) {
      return problem(401, "INVALID_CREDENTIALS", "The username or password is invalid");
    }

    var session = browserSessionService.createAuthenticatedSession(preSessionId, user.get());
    var sessionCookie = ResponseCookie.from(SESSION_COOKIE, session.sessionId())
        .httpOnly(true)
        .secure(true)
        .sameSite("Lax")
        .path("/")
        .maxAge(BrowserSessionService.ABSOLUTE_SESSION_LIFETIME)
        .build();
    var expiredPreSessionCookie = ResponseCookie.from(PRE_SESSION_COOKIE, "")
        .httpOnly(true)
        .secure(true)
        .sameSite("Lax")
        .path("/")
        .maxAge(0)
        .build();
    var context = contextResponse(
        user.get().id(), user.get().displayName(), session.csrfToken(),
        session.idleExpiresAt(), session.absoluteExpiresAt(), null, null, 0,
        List.of(), List.of());
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.SET_COOKIE, sessionCookie.toString(), expiredPreSessionCookie.toString())
        .body(new LoginAuthenticatedResponse("AUTHENTICATED", context));
  }

  @GetMapping("/context")
  public ResponseEntity<?> context(HttpServletRequest request) {
    var sessionId = sessionCookieValue(request);
    var session = browserSessionService.recoverAuthenticatedSession(sessionId);
    if (session.isEmpty()) {
      return problem(401, "SESSION_EXPIRED", "The session is invalid or expired");
    }

    var recovered = session.get();
    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .body(contextResponse(
            recovered.userId(), recovered.displayName(), recovered.csrfToken(),
            recovered.idleExpiresAt(), recovered.absoluteExpiresAt(), recovered.businessId(),
            recovered.activeBranchId(), recovered.authorizationEpoch(), recovered.authorizedBranches(),
            recovered.capabilities()));
  }

  @GetMapping("/context-options")
  public ResponseEntity<?> contextOptions(HttpServletRequest request) {
    try {
      var options = browserSessionService.contextOptions(sessionCookieValue(request));
      return ResponseEntity.ok()
          .cacheControl(CacheControl.noStore())
          .body(new ContextOptionsPage(options, null, Instant.now(), "COMPLETE"));
    } catch (BrowserSessionService.SessionExpiredException exception) {
      return problem(401, "SESSION_EXPIRED", "The session is invalid or expired");
    }
  }

  @PostMapping("/context-switch")
  public ResponseEntity<?> contextSwitch(
      @Valid @RequestBody ContextSwitchRequest contextSwitchRequest,
      @RequestHeader(value = "Origin", required = false) String origin,
      @RequestHeader(value = "X-CSRF-Token", required = false) String csrfToken,
      HttpServletRequest request) {
    var sessionId = sessionCookieValue(request);
    var validation = validateAuthenticatedCommand(origin, sessionId, csrfToken);
    if (validation != SessionValidation.ACTIVE) {
      return validationProblem(validation);
    }

    try {
      var switched = browserSessionService.switchContext(
          sessionId, contextSwitchRequest.targetBusinessId(), contextSwitchRequest.branchId());
      var sessionCookie = ResponseCookie.from(SESSION_COOKIE, switched.sessionId())
          .httpOnly(true)
          .secure(true)
          .sameSite("Lax")
          .path("/")
          .maxAge(java.time.Duration.between(Instant.now(), switched.absoluteExpiresAt()))
          .build();
      return ResponseEntity.ok()
          .cacheControl(CacheControl.noStore())
          .header(HttpHeaders.SET_COOKIE, sessionCookie.toString())
          .body(contextResponse(
              switched.userId(), switched.displayName(), switched.csrfToken(),
              switched.idleExpiresAt(), switched.absoluteExpiresAt(), switched.businessId(),
              switched.activeBranchId(), switched.authorizationEpoch(), switched.authorizedBranches(),
              switched.capabilities()));
    } catch (BrowserSessionService.ContextForbiddenException exception) {
      return problem(403, "FORBIDDEN", "The requested context is not available");
    } catch (BrowserSessionService.SessionRotatedException exception) {
      return problem(409, "SESSION_ROTATED", "The session has already been rotated");
    } catch (AuditUnavailableException exception) {
      return problem(503, "AUDIT_UNAVAILABLE", "The context change could not be recorded");
    }
  }

  @PostMapping("/rotate")
  public ResponseEntity<?> rotate(
      @RequestHeader(value = "Origin", required = false) String origin,
      @RequestHeader(value = "X-CSRF-Token", required = false) String csrfToken,
      HttpServletRequest request) {
    var sessionId = sessionCookieValue(request);
    var validation = validateAuthenticatedCommand(origin, sessionId, csrfToken);
    if (validation != SessionValidation.ACTIVE) {
      return validationProblem(validation);
    }

    try {
      var rotated = browserSessionService.rotateAuthenticatedSession(sessionId);
      var sessionCookie = ResponseCookie.from(SESSION_COOKIE, rotated.sessionId())
          .httpOnly(true)
          .secure(true)
          .sameSite("Lax")
          .path("/")
          .maxAge(java.time.Duration.between(Instant.now(), rotated.absoluteExpiresAt()))
          .build();
      return ResponseEntity.ok()
          .cacheControl(CacheControl.noStore())
          .header(HttpHeaders.SET_COOKIE, sessionCookie.toString())
          .body(contextResponse(
              rotated.userId(), rotated.displayName(), rotated.csrfToken(),
              rotated.idleExpiresAt(), rotated.absoluteExpiresAt(), rotated.businessId(),
              rotated.activeBranchId(), rotated.authorizationEpoch(), rotated.authorizedBranches(),
              rotated.capabilities()));
    } catch (BrowserSessionService.SessionRotatedException exception) {
      return problem(409, "SESSION_ROTATED", "The session has already been rotated");
    }
  }

  @PostMapping("/logout")
  public ResponseEntity<?> logout(
      @RequestHeader(value = "Origin", required = false) String origin,
      @RequestHeader(value = "X-CSRF-Token", required = false) String csrfToken,
      HttpServletRequest request) {
    var sessionId = sessionCookieValue(request);
    var validation = validateAuthenticatedCommand(origin, sessionId, csrfToken);
    if (validation != SessionValidation.ACTIVE) {
      return validationProblem(validation);
    }

    browserSessionService.revokeAuthenticatedSession(sessionId);
    var expiredCookie = ResponseCookie.from(SESSION_COOKIE, "")
        .httpOnly(true)
        .secure(true)
        .sameSite("Lax")
        .path("/")
        .maxAge(0)
        .build();
    return ResponseEntity.noContent()
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.SET_COOKIE, expiredCookie.toString())
        .build();
  }

  private SessionValidation validateAuthenticatedCommand(
      String origin, String sessionId, String csrfToken) {
    if (!allowedOrigin.equals(origin)) {
      return SessionValidation.INVALID;
    }
    return browserSessionService.validateAuthenticatedSession(sessionId, csrfToken);
  }

  private static ResponseEntity<ProblemResponse> validationProblem(SessionValidation validation) {
    return switch (validation) {
      case ROTATED -> problem(409, "SESSION_ROTATED", "The session has already been rotated");
      case EXPIRED -> problem(401, "SESSION_EXPIRED", "The session is invalid or expired");
      case INVALID, ACTIVE -> problem(403, "CSRF_INVALID", "The security token is invalid or expired");
    };
  }

  private static String sessionCookieValue(HttpServletRequest request) {
    return Arrays.stream(request.getCookies() == null ? new Cookie[0] : request.getCookies())
        .filter(cookie -> SESSION_COOKIE.equals(cookie.getName()))
        .map(Cookie::getValue)
        .findFirst()
        .orElse(null);
  }

  private static ResponseEntity<ProblemResponse> problem(int status, String code, String title) {
    return ResponseEntity.status(status)
        .cacheControl(CacheControl.noStore())
        .contentType(org.springframework.http.MediaType.APPLICATION_PROBLEM_JSON)
        .body(new ProblemResponse(status, code, title));
  }

  @GetMapping("/csrf")
  public ResponseEntity<CsrfTokenResponse> csrf(HttpServletRequest request) {
    var authenticatedSession = browserSessionService.recoverAuthenticatedSession(sessionCookieValue(request));
    if (authenticatedSession.isPresent()) {
      var session = authenticatedSession.get();
      return ResponseEntity.ok()
          .cacheControl(CacheControl.noStore())
          .body(new CsrfTokenResponse(session.csrfToken(), session.idleExpiresAt()));
    }
    var preSession = browserSessionService.createPreSession();
    var cookie = ResponseCookie.from(PRE_SESSION_COOKIE, preSession.sessionId())
        .httpOnly(true)
        .secure(true)
        .sameSite("Lax")
        .path("/")
        .maxAge(BrowserSessionService.PRE_SESSION_LIFETIME)
        .build();

    return ResponseEntity.ok()
        .cacheControl(CacheControl.noStore())
        .header(HttpHeaders.SET_COOKIE, cookie.toString())
        .body(new CsrfTokenResponse(preSession.csrfToken(), preSession.expiresAt()));
  }

  public record CsrfTokenResponse(String csrfToken, Instant expiresAt) {
  }

  public record LoginRequest(
      @NotBlank @Size(max = 254) String username,
      @NotBlank @Size(max = 4096) String password) {
  }

  public record LoginAuthenticatedResponse(String status, ContextResponse context) {
  }

  public record ContextSwitchRequest(@NotNull UUID targetBusinessId, UUID branchId) {
  }

  public record ContextOptionsPage(
      List<BrowserSessionService.BusinessOption> items,
      String nextCursor,
      Instant asOf,
      String completeness) {
  }

  public record ContextResponse(
      UUID userId,
      UUID businessId,
      String displayName,
      List<BranchOption> authorizedBranches,
      UUID activeBranchId,
      List<String> capabilities,
      List<String> enabledModules,
      long authorizationEpoch,
      String locale,
      String timezone,
      Instant serverTime,
      Instant idleExpiresAt,
      Instant absoluteExpiresAt,
      String authenticationLevel,
      String csrfToken) {
  }

  public record ProblemResponse(String type, int status, String code, String title, UUID correlationId) {

    public ProblemResponse(int status, String code, String title) {
      this("urn:retail:error:" + code.toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
          status, code, title, UUID.randomUUID());
    }
  }

  private static ContextResponse contextResponse(
      UUID userId,
      String displayName,
      String csrfToken,
      Instant idleExpiresAt,
      Instant absoluteExpiresAt,
      UUID businessId,
      UUID activeBranchId,
      long authorizationEpoch,
      List<BranchOption> authorizedBranches,
      List<String> capabilities) {
    return new ContextResponse(
        userId, businessId, displayName, authorizedBranches, activeBranchId,
        capabilities, List.of(), authorizationEpoch, "en-PK", "Asia/Karachi",
        Instant.now(), idleExpiresAt, absoluteExpiresAt, "PASSWORD", csrfToken);
  }
}
