package com.pos.platform.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.pos.access.application.BrowserSessionService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.context.SecurityContextHolder;
import tools.jackson.databind.json.JsonMapper;

class BrowserSessionAuthenticationFilterTest {

  @Test
  void failsClosedWithoutLeakingStorageErrors() throws Exception {
    var sessionService = mock(BrowserSessionService.class);
    when(sessionService.recoverAuthenticatedSession("opaque-session"))
        .thenThrow(new DataAccessResourceFailureException("Private database connection details"));
    var jsonMapper = JsonMapper.builder().build();
    var filter = new BrowserSessionAuthenticationFilter(sessionService, jsonMapper,
        new InstalledEndpointRegistry());
    var request = new MockHttpServletRequest("GET", "/api/v1/access/me");
    request.setCookies(new Cookie("__Host-pos-session", "opaque-session"));
    var response = new MockHttpServletResponse();
    var chain = mock(FilterChain.class);

    filter.doFilter(request, response, chain);

    assertEquals(503, response.getStatus());
    assertEquals("no-store", response.getHeader(HttpHeaders.CACHE_CONTROL));
    var body = jsonMapper.readTree(response.getContentAsString());
    assertEquals("AUTHORIZATION_UNAVAILABLE", body.get("code").asString());
    assertFalse(response.getContentAsString().contains("Private database"));
    assertNull(SecurityContextHolder.getContext().getAuthentication());
    verifyNoInteractions(chain);
  }
}