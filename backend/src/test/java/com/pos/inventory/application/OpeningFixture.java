package com.pos.inventory.application;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.access.application.BrowserSessionService.BranchOption;
import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.application.CatalogService;
import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import com.pos.inventory.application.OpeningStockModels.*;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor.IdempotencyConflictException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.support.TransactionTemplate;

/** Shared H2/PostgreSQL scenarios exercise real owners, policy, evidence and command receipts. */
abstract class OpeningFixture extends OperationalIdentityFixture {
  @Autowired protected OpeningStockService openings;
  @Autowired protected CatalogService catalog;
  protected UUID variant;
  protected UUID location;
  protected BrowserActor reviewer;
  protected int initialEvidence;

  @BeforeEach void openingFixture() {
    for (var permission : List.of("inventory.adjust.post", "inventory.adjust.approve", "inventory.cost.read"))
      jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(identity.role(), permission).update();
    var catalogRole = UUID.randomUUID();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Catalog fixture',true,0)").params(catalogRole,identity.tenant()).update();
    for (var permission : List.of("catalog.read", "catalog.manage", "catalog.units.manage", "catalog.history.read"))
      jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(catalogRole,permission).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Catalog fixture',0)")
        .params(UUID.randomUUID(),identity.user(),catalogRole,OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    regions.configure(UUID.randomUUID(), region()); location = locations.create(UUID.randomUUID(), location("OPENING")).id();
    var category = catalog.createCategory(UUID.randomUUID(), new CategoryInput("Opening", null, null));
    var product = catalog.createProduct(UUID.randomUUID(), new ProductInput("OPEN", Map.of("en", "Opening item"), "",
        category.id(), null, null, ProductType.STOCKED_GOOD));
    var unit = catalog.createUnit(UUID.randomUUID(), new UnitInput("EA", Dimension.COUNT, 0, false));
    variant = catalog.createVariant(product.id(), 0, UUID.randomUUID(), new VariantInput("OPEN-ONE", Map.of(), unit.id())).id();
    catalog.setVariantTracking(variant, 1, UUID.randomUUID(), tracking(TrackingMode.NONE));
    reviewer = reviewer(); initialEvidence = count("audit_event");
  }
  protected VariantTrackingInput tracking(TrackingMode mode) {
    return new VariantTrackingInput(BaseKind.PIECE, mode, false, null, 0, 30, false, "Opening policy");
  }
  protected Input input() { return new Input(location, variant, "10", "123.12345678", "COUNT-SHEET-1", "Opening count"); }
  protected ApprovalInput review() { return new ApprovalInput("Count and source value independently checked"); }
  protected BrowserActor reviewer() {
    var user = UUID.randomUUID();
    jdbc.sql("insert into app_user(id,username,display_name,password_hash,enabled) values (?,?,'Reviewer','unused',true)")
        .params(user, user.toString()).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user, identity.tenant()).update();
    jdbc.sql("insert into app_user_branch(user_id,branch_id) values (?,?)").params(user, identity.branch()).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'BRANCH',?,?,'Review',0)")
        .params(UUID.randomUUID(), user, identity.role(), identity.branch(), OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    return new BrowserActor(user, identity.tenant(), identity.branch(), "Reviewer", 1,
        List.of(new BranchOption(identity.branch(), "Main")), List.of());
  }
}
