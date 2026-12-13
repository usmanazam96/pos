package com.pos.access.application;

import com.pos.platform.audit.AuditRecorder;
import com.pos.platform.audit.AuditRecorder.ContextSelection;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class BrowserSessionService {

  public static final Duration PRE_SESSION_LIFETIME = Duration.ofMinutes(5);
  public static final Duration IDLE_SESSION_LIFETIME = Duration.ofMinutes(15);
  public static final Duration ABSOLUTE_SESSION_LIFETIME = Duration.ofHours(12);

  private final SecureRandom secureRandom;
  private final Clock clock;
  private final JdbcClient jdbcClient;
  private final AccessPolicyService accessPolicyService;
  private final AuditRecorder auditRecorder;
  private final Map<String, StoredPreSession> preSessions = new ConcurrentHashMap<>();

  @Autowired
  public BrowserSessionService(
      JdbcClient jdbcClient, AccessPolicyService accessPolicyService, AuditRecorder auditRecorder) {
    this(new SecureRandom(), Clock.systemUTC(), jdbcClient, accessPolicyService, auditRecorder);
  }

  BrowserSessionService(
      SecureRandom secureRandom,
      Clock clock,
      JdbcClient jdbcClient,
      AccessPolicyService accessPolicyService,
      AuditRecorder auditRecorder) {
    this.secureRandom = secureRandom;
    this.clock = clock;
    this.jdbcClient = jdbcClient;
    this.accessPolicyService = accessPolicyService;
    this.auditRecorder = auditRecorder;
  }

  public PreSession createPreSession() {
    var now = clock.instant();
    preSessions.entrySet().removeIf(entry -> !entry.getValue().expiresAt().isAfter(now));

    var sessionId = randomToken();
    var csrfToken = randomToken();
    var expiresAt = now.plus(PRE_SESSION_LIFETIME);
    preSessions.put(digest(sessionId), new StoredPreSession(digest(csrfToken), expiresAt));
    return new PreSession(sessionId, csrfToken, expiresAt);
  }

  public boolean isValidPreSession(String sessionId, String csrfToken) {
    if (sessionId == null || csrfToken == null) {
      return false;
    }

    var stored = preSessions.get(digest(sessionId));
    if (stored == null || !stored.expiresAt().isAfter(clock.instant())) {
      return false;
    }

    return MessageDigest.isEqual(
        stored.csrfTokenDigest().getBytes(java.nio.charset.StandardCharsets.US_ASCII),
        digest(csrfToken).getBytes(java.nio.charset.StandardCharsets.US_ASCII));
  }

  public AuthenticatedSession createAuthenticatedSession(
      String preSessionId, CredentialAuthenticationService.AuthenticatedUser user) {
    if (preSessionId == null || preSessions.remove(digest(preSessionId)) == null) {
      throw new IllegalStateException("The pre-session is no longer available");
    }

    var now = clock.instant();
    var sessionId = randomToken();
    var csrfToken = sessionCsrfToken(sessionId);
    var idleExpiresAt = now.plus(IDLE_SESSION_LIFETIME);
    var absoluteExpiresAt = now.plus(ABSOLUTE_SESSION_LIFETIME);
    jdbcClient.sql("""
            insert into browser_session
              (session_id_digest, user_id, csrf_token_digest, created_at, idle_expires_at, absolute_expires_at)
            values (?, ?, ?, ?, ?, ?)
            """)
        .params(digest(sessionId), user.id(), digest(csrfToken), now.atOffset(ZoneOffset.UTC),
            idleExpiresAt.atOffset(ZoneOffset.UTC), absoluteExpiresAt.atOffset(ZoneOffset.UTC))
        .update();
    return new AuthenticatedSession(sessionId, csrfToken, idleExpiresAt, absoluteExpiresAt);
  }

  public Optional<RecoveredSession> recoverAuthenticatedSession(String sessionId) {
    if (sessionId == null) {
      return Optional.empty();
    }

    var sessionIdDigest = digest(sessionId);
    var storedSession = jdbcClient.sql("""
            select s.user_id, u.display_name, u.enabled, s.idle_expires_at,
                   s.absolute_expires_at, s.rotated_at, s.business_id,
                   s.active_branch_id, s.authorization_epoch,
                   ub.authorization_epoch as current_authorization_epoch
            from browser_session s
            join app_user u on u.id = s.user_id
            left join app_user_business ub
              on ub.user_id = s.user_id and ub.business_id = s.business_id
            where s.session_id_digest = ?
            """)
        .param(sessionIdDigest)
        .query((resultSet, _) -> new StoredAuthenticatedSession(
            resultSet.getObject("user_id", UUID.class),
            resultSet.getString("display_name"),
            resultSet.getBoolean("enabled"),
            readInstant(resultSet, "idle_expires_at"),
            readInstant(resultSet, "absolute_expires_at"),
            readInstant(resultSet, "rotated_at"),
            resultSet.getObject("business_id", UUID.class),
            resultSet.getObject("active_branch_id", UUID.class),
            resultSet.getLong("authorization_epoch"),
            resultSet.getObject("current_authorization_epoch", Long.class)))
        .optional();
    if (storedSession.isEmpty()) {
      return Optional.empty();
    }

    var session = storedSession.get();
    var now = clock.instant();
    if (session.rotatedAt() != null) {
      return Optional.empty();
    }
    if (!session.enabled()
        || !session.idleExpiresAt().isAfter(now)
        || !session.absoluteExpiresAt().isAfter(now)
        || (session.businessId() != null
            && !java.util.Objects.equals(
                session.authorizationEpoch(), session.currentAuthorizationEpoch()))) {
      jdbcClient.sql("delete from browser_session where session_id_digest = ?")
          .param(sessionIdDigest)
          .update();
      return Optional.empty();
    }

    return Optional.of(new RecoveredSession(
        session.userId(), session.displayName(), sessionCsrfToken(sessionId),
        session.idleExpiresAt(), session.absoluteExpiresAt(), session.businessId(),
        session.activeBranchId(), session.authorizationEpoch(),
        authorizedBranches(session.userId(), session.businessId()),
        accessPolicyService.capabilities(
            session.userId(), session.businessId(), session.activeBranchId())));
  }

  public List<BusinessOption> contextOptions(String sessionId) {
    var session = recoverAuthenticatedSession(sessionId)
        .orElseThrow(SessionExpiredException::new);
    var rows = jdbcClient.sql("""
            select b.id as business_id, b.name as business_name,
                   br.id as branch_id, br.name as branch_name
            from app_user_business ub
            join business b on b.id = ub.business_id
            left join branch br on br.business_id = b.id
              and exists (
                select 1 from app_user_branch ubr
                where ubr.user_id = ub.user_id and ubr.branch_id = br.id
              )
            where ub.user_id = ?
            order by b.id, br.id
            """)
        .param(session.userId())
        .query((resultSet, _) -> new ContextOptionRow(
            resultSet.getObject("business_id", UUID.class),
            resultSet.getString("business_name"),
            resultSet.getObject("branch_id", UUID.class),
            resultSet.getString("branch_name")))
        .list();
    var options = new LinkedHashMap<UUID, BusinessOptionBuilder>();
    for (var row : rows) {
      var option = options.computeIfAbsent(
          row.businessId(), id -> new BusinessOptionBuilder(id, row.businessName()));
      if (row.branchId() != null) {
        option.branches().add(new BranchOption(row.branchId(), row.branchName()));
      }
    }
    return options.values().stream()
        .map(option -> new BusinessOption(
            option.businessId(), option.name(), List.copyOf(option.branches())))
        .toList();
  }

  public SessionValidation validateAuthenticatedSession(String sessionId, String csrfToken) {
    if (sessionId == null || csrfToken == null) {
      return SessionValidation.INVALID;
    }

    var storedSession = jdbcClient.sql("""
            select s.csrf_token_digest, s.idle_expires_at, s.absolute_expires_at,
                   s.rotated_at, u.enabled, s.business_id, s.authorization_epoch,
                   ub.authorization_epoch as current_authorization_epoch
            from browser_session s
            join app_user u on u.id = s.user_id
            left join app_user_business ub
              on ub.user_id = s.user_id and ub.business_id = s.business_id
            where s.session_id_digest = ?
            """)
        .param(digest(sessionId))
        .query((resultSet, _) -> new StoredSessionValidation(
            resultSet.getString("csrf_token_digest"),
            readInstant(resultSet, "idle_expires_at"),
            readInstant(resultSet, "absolute_expires_at"),
            readInstant(resultSet, "rotated_at"),
            resultSet.getBoolean("enabled"),
            resultSet.getObject("business_id", UUID.class),
            resultSet.getLong("authorization_epoch"),
            resultSet.getObject("current_authorization_epoch", Long.class)))
        .optional();
    if (storedSession.isEmpty()) {
      return SessionValidation.INVALID;
    }

    var session = storedSession.get();
    if (!MessageDigest.isEqual(
        session.csrfTokenDigest().getBytes(java.nio.charset.StandardCharsets.US_ASCII),
        digest(csrfToken).getBytes(java.nio.charset.StandardCharsets.US_ASCII))) {
      return SessionValidation.INVALID;
    }
    if (session.rotatedAt() != null) {
      return SessionValidation.ROTATED;
    }
    var now = clock.instant();
    if (!session.enabled()
        || !session.idleExpiresAt().isAfter(now)
        || !session.absoluteExpiresAt().isAfter(now)
        || (session.businessId() != null
            && !java.util.Objects.equals(
                session.authorizationEpoch(), session.currentAuthorizationEpoch()))) {
      return SessionValidation.EXPIRED;
    }
    return SessionValidation.ACTIVE;
  }

  @Transactional
  public RotatedSession rotateAuthenticatedSession(String sessionId) {
    var sessionIdDigest = digest(sessionId);
    var current = jdbcClient.sql("""
            select s.user_id, u.display_name, s.absolute_expires_at,
                   s.business_id, s.active_branch_id, s.authorization_epoch
            from browser_session s
            join app_user u on u.id = s.user_id
            where s.session_id_digest = ? and s.rotated_at is null
            """)
        .param(sessionIdDigest)
        .query((resultSet, _) -> new RotationSource(
            resultSet.getObject("user_id", UUID.class),
            resultSet.getString("display_name"),
            readInstant(resultSet, "absolute_expires_at"),
            resultSet.getObject("business_id", UUID.class),
            resultSet.getObject("active_branch_id", UUID.class),
            resultSet.getLong("authorization_epoch")))
        .optional()
        .orElseThrow(SessionRotatedException::new);
    var now = clock.instant();
    var updated = jdbcClient.sql("""
            update browser_session set rotated_at = ?
            where session_id_digest = ? and rotated_at is null
            """)
        .params(now.atOffset(ZoneOffset.UTC), sessionIdDigest)
        .update();
    if (updated != 1) {
      throw new SessionRotatedException();
    }

    var newSessionId = randomToken();
    var newCsrfToken = sessionCsrfToken(newSessionId);
    var idleExpiresAt = now.plus(IDLE_SESSION_LIFETIME);
    if (idleExpiresAt.isAfter(current.absoluteExpiresAt())) {
      idleExpiresAt = current.absoluteExpiresAt();
    }
    jdbcClient.sql("""
            insert into browser_session
              (session_id_digest, user_id, csrf_token_digest, created_at, idle_expires_at,
               absolute_expires_at, business_id, active_branch_id, authorization_epoch)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """)
        .params(digest(newSessionId), current.userId(), digest(newCsrfToken), now.atOffset(ZoneOffset.UTC),
            idleExpiresAt.atOffset(ZoneOffset.UTC), current.absoluteExpiresAt().atOffset(ZoneOffset.UTC), current.businessId(),
            current.activeBranchId(), current.authorizationEpoch())
        .update();
    return new RotatedSession(
        newSessionId, current.userId(), current.displayName(), newCsrfToken,
        idleExpiresAt, current.absoluteExpiresAt(), current.businessId(),
        current.activeBranchId(), current.authorizationEpoch(),
        authorizedBranches(current.userId(), current.businessId()),
        accessPolicyService.capabilities(
            current.userId(), current.businessId(), current.activeBranchId()));
  }

  @Transactional
  public RotatedSession switchContext(String sessionId, UUID businessId, UUID branchId) {
    var sessionIdDigest = digest(sessionId);
    var current = jdbcClient.sql("""
            select s.user_id, u.display_name, s.absolute_expires_at, s.authorization_epoch
            from browser_session s
            join app_user u on u.id = s.user_id
            where s.session_id_digest = ? and s.rotated_at is null and u.enabled = true
            """)
        .param(sessionIdDigest)
        .query((resultSet, _) -> new ContextSwitchSource(
            resultSet.getObject("user_id", UUID.class),
            resultSet.getString("display_name"),
            readInstant(resultSet, "absolute_expires_at"),
            resultSet.getLong("authorization_epoch")))
        .optional()
        .orElseThrow(SessionRotatedException::new);
    if (!hasBusinessMembership(current.userId(), businessId)
        || (branchId != null && !hasBranchMembership(current.userId(), businessId, branchId))) {
      throw new ContextForbiddenException();
    }

    var authorizationEpoch = accessPolicyService.authorizationEpoch(current.userId(), businessId);
    var now = clock.instant();
    var updated = jdbcClient.sql("""
            update browser_session set rotated_at = ?
            where session_id_digest = ? and rotated_at is null
            """)
        .params(now.atOffset(ZoneOffset.UTC), sessionIdDigest)
        .update();
    if (updated != 1) {
      throw new SessionRotatedException();
    }
    var newSessionId = randomToken();
    var newCsrfToken = sessionCsrfToken(newSessionId);
    var idleExpiresAt = now.plus(IDLE_SESSION_LIFETIME);
    if (idleExpiresAt.isAfter(current.absoluteExpiresAt())) {
      idleExpiresAt = current.absoluteExpiresAt();
    }
    jdbcClient.sql("""
            insert into browser_session
              (session_id_digest, user_id, csrf_token_digest, created_at, idle_expires_at,
               absolute_expires_at, business_id, active_branch_id, authorization_epoch)
            values (?, ?, ?, ?, ?, ?, ?, ?, ?)
            """)
        .params(digest(newSessionId), current.userId(), digest(newCsrfToken), now.atOffset(ZoneOffset.UTC),
            idleExpiresAt.atOffset(ZoneOffset.UTC), current.absoluteExpiresAt().atOffset(ZoneOffset.UTC), businessId, branchId,
            authorizationEpoch)
        .update();
    auditRecorder.appendContextSelection(new ContextSelection(
        businessId, branchId, current.userId(), authorizationEpoch, UUID.randomUUID()));
    return new RotatedSession(
        newSessionId, current.userId(), current.displayName(), newCsrfToken,
        idleExpiresAt, current.absoluteExpiresAt(), businessId, branchId,
        authorizationEpoch, authorizedBranches(current.userId(), businessId),
        accessPolicyService.capabilities(current.userId(), businessId, branchId));
  }

  private boolean hasBusinessMembership(UUID userId, UUID businessId) {
    return jdbcClient.sql("""
            select count(*) from app_user_business
            where user_id = ? and business_id = ?
            """)
        .params(userId, businessId)
        .query(Integer.class)
        .single() == 1;
  }

  private boolean hasBranchMembership(UUID userId, UUID businessId, UUID branchId) {
    return jdbcClient.sql("""
            select count(*)
            from app_user_branch ub
            join branch b on b.id = ub.branch_id
            where ub.user_id = ? and ub.branch_id = ? and b.business_id = ?
            """)
        .params(userId, branchId, businessId)
        .query(Integer.class)
        .single() == 1;
  }

  private List<BranchOption> authorizedBranches(UUID userId, UUID businessId) {
    if (businessId == null) {
      return List.of();
    }
    return jdbcClient.sql("""
            select b.id, b.name
            from app_user_branch ub
            join branch b on b.id = ub.branch_id
            where ub.user_id = ? and b.business_id = ?
            order by b.id
            """)
        .params(userId, businessId)
        .query((resultSet, _) -> new BranchOption(
            resultSet.getObject("id", UUID.class), resultSet.getString("name")))
        .list();
  }

  public void revokeAuthenticatedSession(String sessionId) {
    if (sessionId != null) {
      jdbcClient.sql("delete from browser_session where session_id_digest = ?")
          .param(digest(sessionId))
          .update();
    }
  }

  private static Instant readInstant(ResultSet resultSet, String column) throws SQLException {
    var value = resultSet.getObject(column, OffsetDateTime.class);
    return value == null ? null : value.toInstant();
  }

  private static String sessionCsrfToken(String sessionId) {
    return digest("browser-csrf\0" + sessionId);
  }

  private String randomToken() {
    var bytes = new byte[32];
    secureRandom.nextBytes(bytes);
    return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
  }

  private static String digest(String value) {
    try {
      return Base64.getUrlEncoder().withoutPadding()
          .encodeToString(MessageDigest.getInstance("SHA-256").digest(value.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 is unavailable", exception);
    }
  }

  public record PreSession(String sessionId, String csrfToken, Instant expiresAt) {
  }

  public record AuthenticatedSession(
      String sessionId, String csrfToken, Instant idleExpiresAt, Instant absoluteExpiresAt) {
  }

  public record RecoveredSession(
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
  }

  public record RotatedSession(
      String sessionId,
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
  }

  public record BranchOption(UUID id, String name) {
  }

  public record BusinessOption(UUID businessId, String name, List<BranchOption> authorizedBranches) {
  }

  public enum SessionValidation {
    ACTIVE,
    EXPIRED,
    ROTATED,
    INVALID
  }

  public static final class SessionRotatedException extends RuntimeException {
  }

  public static final class SessionExpiredException extends RuntimeException {
  }

  public static final class ContextForbiddenException extends RuntimeException {
  }

  private record StoredPreSession(String csrfTokenDigest, Instant expiresAt) {
  }

  private record StoredAuthenticatedSession(
      UUID userId,
      String displayName,
      boolean enabled,
      Instant idleExpiresAt,
      Instant absoluteExpiresAt,
      Instant rotatedAt,
      UUID businessId,
      UUID activeBranchId,
      long authorizationEpoch,
      Long currentAuthorizationEpoch) {
  }

  private record StoredSessionValidation(
      String csrfTokenDigest,
      Instant idleExpiresAt,
      Instant absoluteExpiresAt,
      Instant rotatedAt,
      boolean enabled,
      UUID businessId,
      long authorizationEpoch,
      Long currentAuthorizationEpoch) {
  }

  private record RotationSource(
      UUID userId,
      String displayName,
      Instant absoluteExpiresAt,
      UUID businessId,
      UUID activeBranchId,
      long authorizationEpoch) {
  }

  private record ContextSwitchSource(
      UUID userId, String displayName, Instant absoluteExpiresAt, long authorizationEpoch) {
  }

  private record ContextOptionRow(
      UUID businessId, String businessName, UUID branchId, String branchName) {
  }

  private record BusinessOptionBuilder(
      UUID businessId, String name, java.util.ArrayList<BranchOption> branches) {

    private BusinessOptionBuilder(UUID businessId, String name) {
      this(businessId, name, new java.util.ArrayList<>());
    }
  }
}
