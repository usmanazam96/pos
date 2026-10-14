package com.pos.access.application;

import java.time.Clock;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;

@Service
public class AccessPolicyService {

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
        .params(userId, businessId, now, now, activeBranchId)
        .query(String.class)
        .list();
  }

  public static final class BusinessMembershipUnavailableException extends RuntimeException {
  }
}