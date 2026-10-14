package com.pos.platform.security;

import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.NullMarked;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

@NullMarked
public class BrowserSessionAuthenticationFilter extends OncePerRequestFilter {

  private final BrowserSessionService browserSessionService;
  private final JsonMapper jsonMapper;

  public BrowserSessionAuthenticationFilter(
      BrowserSessionService browserSessionService, JsonMapper jsonMapper) {
    this.browserSessionService = browserSessionService;
    this.jsonMapper = jsonMapper;
  }

  @Override
  protected boolean shouldNotFilter(HttpServletRequest request) {
    // Only installed read routes use this bridge; unsafe routes retain their CSRF boundary.
    return !"GET".equals(request.getMethod())
        || !(request.getContextPath() + "/api/v1/access/me").equals(request.getRequestURI());
  }

  @Override
  protected void doFilterInternal(
      HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
      throws ServletException, IOException {
    var sessionId = Arrays.stream(request.getCookies() == null ? new Cookie[0] : request.getCookies())
        .filter(cookie -> "__Host-pos-session".equals(cookie.getName()))
        .map(Cookie::getValue)
        .findFirst().orElse(null);
    SecurityContextHolder.clearContext();
    BrowserSessionService.RecoveredSession session;
    try {
      var recovered = browserSessionService.recoverAuthenticatedSession(sessionId);
      if (recovered.isEmpty()) {
        problem(response, 401, "SESSION_EXPIRED", "The session is invalid or expired");
        return;
      }
      session = recovered.get();
    } catch (DataAccessException exception) {
      problem(response, 503, "AUTHORIZATION_UNAVAILABLE", "The access service is unavailable");
      return;
    }
    if (session.businessId() == null) {
      problem(response, 409, "CONTEXT_SELECTION_REQUIRED", "Choose an authorized workspace");
      return;
    }
    if (session.activeBranchId() != null && session.authorizedBranches().stream()
        .noneMatch(branch -> branch.id().equals(session.activeBranchId()))) {
      problem(response, 403, "FORBIDDEN", "The workspace is no longer authorized");
      return;
    }

    var actor = new BrowserActor(session.userId(), session.businessId(), session.activeBranchId(),
        session.displayName(), session.authorizationEpoch(), session.authorizedBranches(), session.capabilities());
    var authorities = actor.permissions().stream().map(SimpleGrantedAuthority::new).toList();
    var context = SecurityContextHolder.createEmptyContext();
    context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor, null, authorities));
    SecurityContextHolder.setContext(context);
    try {
      filterChain.doFilter(request, response);
    } finally {
      SecurityContextHolder.clearContext();
    }
  }

  private void problem(HttpServletResponse response, int status, String code, String title) throws IOException {
    response.setStatus(status);
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    response.setContentType(MediaType.APPLICATION_PROBLEM_JSON_VALUE);
    jsonMapper.writeValue(response.getWriter(), new AccessProblem(
        "urn:retail:error:" + code.toLowerCase(java.util.Locale.ROOT).replace('_', '-'),
        status, code, title, UUID.randomUUID(), List.of()));
  }

  private record AccessProblem(
      String type, int status, String code, String title, UUID correlationId, List<Object> fieldErrors) {
  }
}