package com.pos.platform.security;

import com.pos.access.application.BrowserSessionService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;
import tools.jackson.databind.json.JsonMapper;

@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder(12);
  }

  @Bean
  SecurityFilterChain securityFilterChain(
      HttpSecurity http, BrowserSessionService browserSessionService, JsonMapper jsonMapper,
      InstalledEndpointRegistry registry,
      @Value("${pos.browser.allowed-origin:https://localhost:5173}") String allowedOrigin) {
    return http
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(cache -> cache.disable())
        .addFilterBefore(new BrowserSessionAuthenticationFilter(browserSessionService, jsonMapper, registry, allowedOrigin),
            AnonymousAuthenticationFilter.class)
        .csrf(csrf -> csrf.ignoringRequestMatchers(registry.adapterCsrfMatchers()))
        .authorizeHttpRequests(authorize -> {
          for (var endpoint : registry.endpoints()) {
            var rule = authorize.requestMatchers(endpoint::matches);
            if (endpoint.authentication() == InstalledEndpointRegistry.AuthenticationBoundary.SESSION_ADAPTER) {
              rule.permitAll();
            } else {
              rule.authenticated();
            }
          }
          authorize.anyRequest().denyAll();
        })
        .build();
  }
}
