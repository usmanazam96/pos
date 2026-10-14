package com.pos.platform.security;

import com.pos.access.application.BrowserSessionService;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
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
      HttpSecurity http, BrowserSessionService browserSessionService, JsonMapper jsonMapper) {
    return http
        .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
        .requestCache(cache -> cache.disable())
        .addFilterBefore(new BrowserSessionAuthenticationFilter(browserSessionService, jsonMapper),
            AnonymousAuthenticationFilter.class)
        .csrf(csrf -> csrf.ignoringRequestMatchers(
            "/api/v1/browser/login",
            "/api/v1/browser/rotate",
            "/api/v1/browser/logout",
            "/api/v1/browser/context-switch"))
        .authorizeHttpRequests(authorize -> authorize
            .requestMatchers(
                "/api/v1/browser/csrf",
                "/api/v1/browser/login",
                "/api/v1/browser/context",
                "/api/v1/browser/context-options",
                "/api/v1/browser/context-switch",
                "/api/v1/browser/rotate",
                "/api/v1/browser/logout").permitAll()
            .requestMatchers(HttpMethod.GET, "/api/v1/access/me").authenticated()
            .anyRequest().denyAll())
        .build();
  }
}
