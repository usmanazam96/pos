package com.pos.catalog.application;

import com.pos.PosApplication;
import com.pos.access.application.BrowserActor;
import com.pos.catalog.application.CatalogLifecycleModels.*;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

abstract class CatalogLifecycleFixture {
  @Autowired protected CatalogService catalog;
  @Autowired protected CatalogLifecycleService lifecycle;
  @Autowired protected CatalogPriceService prices;
  @Autowired protected JdbcClient jdbc;
  @Autowired protected org.springframework.transaction.PlatformTransactionManager transactions;
  protected UUID tenant, user, role, product, variant, unit, category;
  protected BrowserActor actor;
  protected static final String EAN = "4006381333931";
  protected static final List<String> PERMISSIONS = List.of("catalog.readiness.use","catalog.read","catalog.manage","catalog.units.manage","catalog.history.read","barcode.read","barcode.manage");
  @BeforeEach void fixture() {
    tenant = UUID.randomUUID(); user = UUID.randomUUID(); role = UUID.randomUUID();
    jdbc.sql("insert into business(id,name) values (?,'Lifecycle merchant')").param(tenant).update();
    jdbc.sql("insert into app_user(id,username,display_name,password_hash,enabled) values (?,?,'Catalog manager','unused',true)").params(user,user.toString()).update();
    jdbc.sql("insert into app_user_business(user_id,business_id,authorization_epoch) values (?,?,1)").params(user,tenant).update();
    jdbc.sql("insert into access_role(id,business_id,name,active,version) values (?,?,'Catalog lifecycle',true,0)").params(role,tenant).update();
    for (var permission : PERMISSIONS) jdbc.sql("insert into access_role_permission(role_id,permission_code) values (?,?)").params(role,permission).update();
    jdbc.sql("insert into user_role_grant(id,user_id,role_id,scope_kind,branch_id,effective_from,reason,version) values (?,?,?,'ORGANIZATION',null,?,'Lifecycle fixture',0)")
        .params(UUID.randomUUID(),user,role,OffsetDateTime.parse("2020-01-01T00:00:00Z")).update();
    actor = new BrowserActor(user,tenant,null,"Catalog manager",1,List.of(),List.of()); authenticate(actor);
    category = catalog.createCategory(UUID.randomUUID(),new CategoryInput("Lifecycle",null,null)).id();
    unit = catalog.createUnit(UUID.randomUUID(),new UnitInput("EA",Dimension.COUNT,0,false)).id();
    var configured = configured(true,true); product = configured.get(0); variant = configured.get(1);
  }
  protected List<UUID> configured(boolean price, boolean barcode) {
    var key = UUID.randomUUID().toString().substring(0,8);
    var p = catalog.createProduct(UUID.randomUUID(),new ProductInput("PRODUCT-" + key,Map.of("en","Catalog item"),"",category,null,null,ProductType.STOCKED_GOOD)).id();
    var v = catalog.createVariant(p,0,UUID.randomUUID(),new VariantInput("VARIANT-" + key,Map.of(),unit)).id();
    catalog.setVariantUnit(v,unit,1,UUID.randomUUID(),new VariantUnitInput("1",true,true,false,"Base sale unit"));
    catalog.setVariantTracking(v,2,UUID.randomUUID(),new VariantTrackingInput(BaseKind.PIECE,TrackingMode.NONE,false,null,0,30,false,"Untracked fixed quantity"));
    if (barcode) catalog.assignDraftBarcode(v,3,UUID.randomUUID(),new DraftBarcodeInput(unit,EAN,"EAN_13","Reviewed label"));
    if (price) prices.create(UUID.randomUUID(),new CatalogPriceModels.PriceScheduleInput(v,unit,null,"0",false,Instant.parse("2020-01-01T00:00:00Z"),null));
    return List.of(p,v);
  }
  @AfterEach void clear() { SecurityContextHolder.clearContext(); }
  protected static void authenticate(BrowserActor actor) { SecurityContextHolder.getContext().setAuthentication(UsernamePasswordAuthenticationToken.authenticated(actor,null,List.of())); }
  protected long version() { return lifecycle.state(product).version(); }
  protected CatalogModels.MutationResult transition(String action) { return lifecycle.transition(UUID.randomUUID(),product,version(),action,new ReasonInput("Reviewed " + action)); }
  protected int count(String table) { return jdbc.sql("select count(*) from " + table + " where tenant_id = ?").param(tenant).query(Integer.class).single(); }
  protected String sku() { return catalog.variant(variant).sku(); }
  protected Resolution barcode() { return lifecycle.resolve(new ResolveInput(null,EAN,"EAN_13")); }
}
