package com.pos.catalog.infrastructure;

import com.pos.catalog.application.CatalogException;
import com.pos.catalog.application.CatalogLifecycleModels.IdentifierPeriod;
import com.pos.catalog.application.CatalogLifecycleModels.PriceFact;
import com.pos.catalog.application.CatalogModels.DraftBarcode;
import com.pos.catalog.application.CatalogModels.Product;
import com.pos.catalog.application.CatalogTradingReadiness.Proof;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CatalogLifecycleRepository {
  private final JdbcClient jdbc;
  public CatalogLifecycleRepository(JdbcClient jdbc) { this.jdbc = jdbc; }
  public Instant nextInstant(UUID tenant, UUID product) {
    var now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MICROS);
    var previous = jdbc.sql("select max(occurred_at) from catalog_lifecycle_event where tenant_id = ? and product_id = ?")
        .params(tenant,product).query((rs,row) -> rs.getObject(1,OffsetDateTime.class)).optional().orElse(null);
    return previous != null && !now.isAfter(previous.toInstant()) ? previous.toInstant().plusNanos(1000) : now;
  }
  public java.util.List<PriceFact> priceFacts(UUID tenant, UUID product, Instant at) {
    var result = jdbc.sql("""
        select p.* from catalog_price_period p join catalog_variant v on v.tenant_id = p.tenant_id and v.id = p.variant_id
        where p.tenant_id = ? and v.product_id = ? and p.branch_id is null
          and p.tier_id = '00000000-0000-0000-0000-000000000001' and p.valid_from <= ?
          and (p.valid_until is null or p.valid_until > ?) order by p.id limit 10001
        """).params(tenant,product,time(at),time(at)).query((rs,row) -> new PriceFact(rs.getObject("id",UUID.class),
            rs.getObject("variant_id",UUID.class),rs.getObject("unit_id",UUID.class),rs.getLong("version"),
            rs.getBigDecimal("unit_price").stripTrailingZeros().toPlainString(),rs.getBoolean("tax_inclusive"),
            rs.getObject("valid_from",OffsetDateTime.class).toInstant(),rs.getObject("valid_until",OffsetDateTime.class) == null ? null : rs.getObject("valid_until",OffsetDateTime.class).toInstant())).list();
    if (result.size() > 10000) throw new CatalogException("ACTIVATION_SCOPE_TOO_LARGE",409); return result;
  }
  public static String key(UUID variant, UUID unit) { return variant + ":" + unit; }
  public void updateProduct(UUID tenant, Product before, String status, boolean variants, Instant at) {
    if (jdbc.sql("update catalog_product set status = ?,version = version + 1,updated_at = ? where tenant_id = ? and id = ? and version = ? and status = ?")
        .params(status,time(at),tenant,before.id(),before.version(),before.status()).update() != 1) throw new CatalogException("VERSION_MISMATCH",412);
    if (variants) jdbc.sql("update catalog_variant set status = ?,version = version + 1 where tenant_id = ? and product_id = ?")
        .params(status,tenant,before.id()).update();
  }
  public void event(UUID tenant, UUID id, Product before, UUID actor, String action, String status, String reason, Instant at, Proof tax, Proof compliance) {
    jdbc.sql("""
        insert into catalog_lifecycle_event(id,tenant_id,product_id,actor_id,action,from_status,to_status,from_version,to_version,
          reason,occurred_at,configuration_digest,tax_decision_id,tax_decision_version,compliance_decision_id,compliance_decision_version)
        values (?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)
        """).params(id,tenant,before.id(),actor,action,before.status(),status,before.version(),before.version()+1,reason,time(at),
            tax == null ? null : tax.configurationDigest(),tax == null ? null : tax.decisionId(),tax == null ? null : tax.decisionVersion(),
            compliance == null ? null : compliance.decisionId(),compliance == null ? null : compliance.decisionVersion()).update();
  }
  public void publish(UUID tenant, UUID product, DraftBarcode barcode, UUID event, Instant at) {
    jdbc.sql("""
        insert into catalog_identifier_period(id,tenant_id,product_id,variant_id,assignment_id,unit_id,canonical_gtin14,base_factor,
          valid_from,valid_until,opened_by,closed_by) values (?,?,?,?,?,?,?,?,?,null,?,null)
        """).params(UUID.randomUUID(),tenant,product,barcode.variantId(),barcode.id(),barcode.unitId(),barcode.canonicalGtin14(),
            new java.math.BigDecimal(barcode.baseFactor()),time(at),event).update();
  }
  public void closeProduct(UUID tenant, UUID product, UUID event, Instant at) {
    jdbc.sql("update catalog_identifier_period set valid_until = ?,closed_by = ? where tenant_id = ? and product_id = ? and valid_until is null")
        .params(time(at),event,tenant,product).update();
  }
  public void closeAssignment(UUID tenant, UUID assignment, UUID event, Instant at) {
    jdbc.sql("update catalog_identifier_period set valid_until = ?,closed_by = ? where tenant_id = ? and assignment_id = ? and valid_until is null")
        .params(time(at),event,tenant,assignment).update();
  }
  public IdentifierPeriod period(UUID tenant, UUID id) {
    return jdbc.sql("select * from catalog_identifier_period where tenant_id = ? and id = ?").params(tenant,id)
        .query((rs,row) -> new IdentifierPeriod(id,rs.getObject("product_id",UUID.class),rs.getObject("variant_id",UUID.class),
            rs.getObject("assignment_id",UUID.class),rs.getObject("unit_id",UUID.class),rs.getString("canonical_gtin14"),
            rs.getBigDecimal("base_factor").stripTrailingZeros().toPlainString(),rs.getObject("valid_from",OffsetDateTime.class).toInstant(),
            rs.getObject("valid_until",OffsetDateTime.class) == null ? null : rs.getObject("valid_until",OffsetDateTime.class).toInstant()))
        .optional().orElseThrow(() -> new CatalogException("NOT_FOUND",404));
  }
  public IdentifierPeriod resolveBarcode(UUID tenant, String canonical, Instant at) {
    var ids = jdbc.sql("select id from catalog_identifier_period where tenant_id = ? and canonical_gtin14 = ? and valid_from <= ? and (valid_until is null or valid_until > ?) limit 2")
        .params(tenant,canonical,time(at),time(at)).query(UUID.class).list();
    if (ids.size() != 1) throw new CatalogException(ids.isEmpty() ? "UNKNOWN_IDENTIFIER" : "AMBIGUOUS_IDENTIFIER",ids.isEmpty() ? 404 : 409);
    return period(tenant,ids.getFirst());
  }
  public IdentifierPeriod inspectBarcode(UUID tenant, String canonical) {
    var id = jdbc.sql("select id from catalog_identifier_period where tenant_id = ? and canonical_gtin14 = ? order by valid_from desc,id desc limit 1")
        .params(tenant,canonical).query(UUID.class).optional().orElseThrow(() -> new CatalogException("UNKNOWN_IDENTIFIER",404));
    return period(tenant,id);
  }
  public UUID resolveSku(UUID tenant, String normalized) {
    return jdbc.sql("select variant_id from catalog_sku_identity where tenant_id = ? and normalized_sku = ? and variant_id is not null")
        .params(tenant,normalized).query(UUID.class).optional().orElseThrow(() -> new CatalogException("UNKNOWN_IDENTIFIER",404));
  }
  public boolean skuOwned(UUID tenant, UUID product) {
    if (jdbc.sql("""
        select count(*) from catalog_product p join catalog_sku_identity s
          on s.tenant_id = p.tenant_id and s.product_id = p.id and s.normalized_sku = p.normalized_sku
        where p.tenant_id = ? and p.id = ?
        """).params(tenant,product).query(Integer.class).single() != 1) return false;
    return jdbc.sql("""
        select count(*) from catalog_variant v left join catalog_sku_identity s
          on s.tenant_id = v.tenant_id and s.variant_id = v.id and s.normalized_sku = v.normalized_sku
        where v.tenant_id = ? and v.product_id = ? and s.variant_id is null
        """).params(tenant,product).query(Integer.class).single() == 0;
  }
  private static OffsetDateTime time(Instant instant) { return instant.atOffset(ZoneOffset.UTC); }
}
