package com.pos.access.application;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;

@Service
public class AccessPolicyService implements AccessPolicy {

  private final JdbcClient jdbcClient;
  private final Clock clock;

  @Autowired
  public AccessPolicyService(JdbcClient jdbcClient) {
    this(jdbcClient, Clock.systemUTC());
  }

  AccessPolicyService(JdbcClient jdbcClient, Clock clock) {
    this.jdbcClient = jdbcClient;
    this.clock = clock;
  }

  @Override
  @PreAuthorize("isAuthenticated()")
  public AccessDecision require(BrowserActor actor, String permission, ResourceContext resourceContext) {
    var authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()
        || !(authentication.getPrincipal() instanceof BrowserActor verifiedActor)
        || !verifiedActor.equals(actor) || actor.businessId() == null
        || permission == null || permission.isBlank() || resourceContext == null
        || !actor.businessId().equals(resourceContext.businessId())
        || resourceContext.sensitivity() != ResourceContext.Sensitivity.INTERNAL
        || (resourceContext.ownershipPolicy() == ResourceContext.OwnershipPolicy.SELF
            && !actor.userId().equals(resourceContext.ownerId()))) {
      throw denied();
    }
    try {
      requireLiveIdentity(actor);
      if (resourceContext.scopeKind() == ResourceContext.ScopeKind.BRANCH) {
        requireBranchMembership(actor, resourceContext.branchId());
      }
      var now = clock.instant();
      var grantIds = jdbcClient.sql("""
              select g.id
              from user_role_grant g
              join access_role r on r.id = g.role_id
              join access_role_permission rp on rp.role_id = r.id
              join access_permission p on p.code = rp.permission_code
              where g.user_id = ? and r.business_id = ? and r.active = true
                and p.code = ? and p.resource = ? and p.action = ?
                and p.sensitivity = 'INTERNAL' and p.risk_level = 'LOW'
                and g.revoked_at is null and g.effective_from <= ?
                and (g.effective_to is null or g.effective_to > ?)
                and ((g.scope_kind = 'ORGANIZATION' and g.branch_id is null)
                  or (? = 'BRANCH' and g.scope_kind = 'BRANCH' and g.branch_id = ?))
              order by g.id
              """)
          .params(actor.userId(), actor.businessId(), permission, resourceContext.resourceType(),
              resourceContext.action(), now.atOffset(ZoneOffset.UTC), now.atOffset(ZoneOffset.UTC),
              resourceContext.scopeKind().name(), resourceContext.branchId())
          .query(UUID.class)
          .list();
      if (grantIds.isEmpty()) {
        throw denied();
      }
      return new AccessDecision(true, UUID.randomUUID(), 1, grantIds, Set.of(), null);
    } catch (DataAccessException exception) {
      throw new AuthorizationUnavailableException();
    }
  }

  private void requireLiveIdentity(BrowserActor actor) {
    var epoch = jdbcClient.sql("""
            select m.authorization_epoch
            from app_user_business m join app_user u on u.id = m.user_id
            where m.user_id = ? and m.business_id = ? and u.enabled = true
            """)
        .params(actor.userId(), actor.businessId())
        .query(Long.class)
        .optional();
    if (epoch.isEmpty() || epoch.get() != actor.authorizationEpoch()) {
      throw denied();
    }
    if (actor.activeBranchId() != null) {
      requireBranchMembership(actor, actor.activeBranchId());
    }
  }

  private void requireBranchMembership(BrowserActor actor, UUID branchId) {
    var membership = jdbcClient.sql("""
            select b.id from branch b join app_user_branch m on m.branch_id = b.id
            where m.user_id = ? and b.business_id = ? and b.id = ?
            """)
        .params(actor.userId(), actor.businessId(), branchId)
        .query(UUID.class)
        .optional();
    if (membership.isEmpty()) {
      throw denied();
    }
  }

  private static AccessDeniedException denied() {
    return new AccessDeniedException("The action is not authorized");
  }

  public long authorizationEpoch(UUID userId, UUID businessId) {
    return jdbcClient.sql("""
            select authorization_epoch
            from app_user_business
            where user_id = ? and business_id = ?
            """)
        .params(userId, businessId)
        .query(Long.class)
        .optional()
        .orElseThrow(BusinessMembershipUnavailableException::new);
  }

  public List<String> capabilities(UUID userId, UUID businessId, UUID activeBranchId) {
    if (businessId == null) {
      return List.of();
    }
    var now = clock.instant();
    return jdbcClient.sql("""
            select distinct p.code
            from user_role_grant g
            join access_role r on r.id = g.role_id
            join access_role_permission rp on rp.role_id = r.id
            join access_permission p on p.code = rp.permission_code
            where g.user_id = ?
              and r.business_id = ?
              and r.active = true
              and g.revoked_at is null
              and g.effective_from <= ?
              and (g.effective_to is null or g.effective_to > ?)
              and ((g.scope_kind = 'ORGANIZATION' and g.branch_id is null)
                or (g.scope_kind = 'BRANCH' and g.branch_id = ?))
            order by p.code
            """)
        .params(userId, businessId, now.atOffset(ZoneOffset.UTC), now.atOffset(ZoneOffset.UTC), activeBranchId)
        .query(String.class)
        .list();
  }

  public static final class BusinessMembershipUnavailableException extends RuntimeException {
  }

  public static final class AuthorizationUnavailableException extends RuntimeException {

    public AuthorizationUnavailableException() {
      super("The access service is unavailable");
    }
  }
}