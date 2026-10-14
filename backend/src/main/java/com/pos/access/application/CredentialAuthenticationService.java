package com.pos.access.application;

import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class CredentialAuthenticationService {

  private final JdbcClient jdbcClient;
  private final PasswordEncoder passwordEncoder;
  private final String dummyPasswordHash;

  public CredentialAuthenticationService(JdbcClient jdbcClient, PasswordEncoder passwordEncoder) {
    this.jdbcClient = jdbcClient;
    this.passwordEncoder = passwordEncoder;
    this.dummyPasswordHash = passwordEncoder.encode("timing-only-password");
  }

  public Optional<AuthenticatedUser> authenticate(String username, String password) {
    var user = jdbcClient.sql("""
            select id, display_name, password_hash
            from app_user
            where lower(username) = lower(:username) and enabled = true
            """)
        .param("username", username.strip())
        .query((resultSet, rowNumber) -> new StoredUser(
            resultSet.getObject("id", UUID.class),
            resultSet.getString("display_name"),
            resultSet.getString("password_hash")))
        .optional();

    var passwordHash = user.map(StoredUser::passwordHash).orElse(dummyPasswordHash);
    if (!passwordEncoder.matches(password, passwordHash) || user.isEmpty()) {
      return Optional.empty();
    }

    return Optional.of(new AuthenticatedUser(user.get().id(), user.get().displayName()));
  }

  public record AuthenticatedUser(UUID id, String displayName) {
  }

  private record StoredUser(UUID id, String displayName, String passwordHash) {
  }
}
