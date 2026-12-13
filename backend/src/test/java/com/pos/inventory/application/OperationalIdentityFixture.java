package com.pos.inventory.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.access.application.BrowserActor;
import com.pos.access.application.BrowserSessionService.BranchOption;
import com.pos.inventory.application.LocationModels.Input;
import com.pos.inventory.application.LocationModels.Type;
import com.pos.settings.application.BranchRegionModels;
import com.pos.settings.application.BranchRegionService;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

/** Runs against both portable H2 migrations and real PostgreSQL constraints. */
abstract class OperationalIdentityFixture {
  @Autowired protected JdbcClient jdbc;
  @Autowired protected BranchRegionService regions;
  @Autowired protected LocationService locations;
  @Autowired protected org.springframework.transaction.PlatformTransactionManager transactionManager;
  protected Identity identity;
  protected static final List<String> PERMISSIONS = List.of("settings.read", "settings.regional.manage", "inventory.read", "inventory.locations.manage");
  @BeforeEach void seed() { identity = identity(); authenticate(identity.actor()); }
  @AfterEach void clearContext() { SecurityContextHolder.clearContext(); }
  protected BranchRegionModels.Input region() { return new BranchRegionModels.Input("Asia/Karachi", "Initial branch policy"); }
  protected Input location(String code) { return new Input(code, "Main stock", Type.SELLABLE, "Initial stock location"); }

  protected void assertCounts(int regionCount, int locationCount, int evidence) {
    assertEquals(regionCount, count("branch_region")); assertEquals(locationCount, count("inventory_location"));
    assertEquals(evidence, count("audit_event")); assertEquals(evidence, count("outbox_event")); assertEquals(evidence, count("command_receipt"));
  }
  protected int count(String table) {
    return jdbc.sql("select count(*) from " + table + " where tenant_id = ?").param(identity.tenant()).query(Integer.class).single();
  }
  protected Identity identity() {
    var tenant = UUID.randomUUID(); var user = UUID.randomUUID(); var branch = UUID.randomUUID(); var role = UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Setup business')").param(tenant).update();
    jdbc.sql("insert into app_user(id,username,display_name,password_hash,enabled) values (?,?,'Setup operator','unused',true)").params(user, user.toString()).update();
    jdbc.sql("insert into branch(id,business_id,name) values (?,?,'Main')").params(branch,tenant).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user,tenant).update();
    jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user,branch).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Setup',true,0)").params(role,tenant).update();
    for (var permission : PERMISSIONS) jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'BRANCH',?,?,'Test',0)")
        .params(UUID.randomUUID(),user,role,branch,OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    return new Identity(tenant,user,branch,role,new BrowserActor(user,tenant,branch,"Setup operator",1,List.of(new BranchOption(branch,"Main")),List.of()));
  }
  protected static void authenticate(BrowserActor actor) {
    SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor,null,List.of()));
  }
  protected <T> T asActor(BrowserActor actor, Supplier<T> work) { authenticate(actor); try { return work.get(); } finally { SecurityContextHolder.clearContext(); } }
  protected record Identity(UUID tenant, UUID user, UUID branch, UUID role, BrowserActor actor) {}
}
