package com.pos.catalog.infrastructure;

import com.pos.catalog.application.CatalogException;
import com.pos.catalog.application.CatalogPriceModels.PriceSchedule;
import com.pos.catalog.domain.ConversionPolicy;
import com.pos.catalog.domain.ConversionPolicy.UnitMapping;
import com.pos.catalog.domain.PricePeriod;
import com.pos.catalog.domain.PriceResolver;
import com.pos.catalog.domain.UnitPrecision;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class CatalogPriceRepository {

  private static final UUID RETAIL_TIER = UUID.fromString("00000000-0000-0000-0000-000000000001");
  private final JdbcClient jdbc;

  public CatalogPriceRepository(JdbcClient jdbc) { this.jdbc = jdbc; }

  public Mapping mapping(UUID tenant, UUID variant, UUID unit) {
    var variantInfo = jdbc.sql("select base_unit_id, version from catalog_variant "
        + "where tenant_id = ? and id = ?")
        .params(tenant, variant).query((rs, row) -> new VariantInfo(
            rs.getObject("base_unit_id", UUID.class), rs.getLong("version"))).optional()
        .orElse(null);
    if (variantInfo == null) { throw new CatalogException("NOT_FOUND", 404); }
    var baseUnit = unit(tenant, variantInfo.baseUnit());
    if (variantInfo.baseUnit().equals(unit)) {
      var mapping = new UnitMapping(tenant, variant, variant, variantInfo.version(), unit,
          variantInfo.baseUnit(), baseUnit, baseUnit, BigDecimal.ONE, false);
      return new Mapping(mapping, true);
    }
    var mapping = jdbc.sql("select m.id,m.version,m.base_factor,m.sale_allowed,m.whole_pack_only, "
        + "u.quantity_precision,u.fractional_allowed "
        + "from catalog_variant_unit m join catalog_unit u on u.tenant_id = m.tenant_id and u.id = m.unit_id "
        + "where m.tenant_id = ? and m.variant_id = ? and m.unit_id = ?")
        .params(tenant, variant, unit).query((rs, row) -> {
          var requested = new UnitPrecision(rs.getInt("quantity_precision"), rs.getBoolean("fractional_allowed"));
          var value = new UnitMapping(tenant, variant, rs.getObject("id", UUID.class), rs.getLong("version"),
              unit, variantInfo.baseUnit(), requested, baseUnit, rs.getBigDecimal("base_factor"),
              rs.getBoolean("whole_pack_only"));
          return new Mapping(value, rs.getBoolean("sale_allowed"));
        }).optional().orElse(null);
    if (mapping == null) { throw new CatalogException("INVALID_CONVERSION", 422); }
    return mapping;
  }

  public List<PricePeriod> candidates(UUID tenant, UUID variant, UUID unit, UUID baseUnit,
      UUID branch, Instant at) {
    return jdbc.sql("select * from catalog_price_period where tenant_id = ? and variant_id = ? "
        + "and unit_id in (?,?) and (branch_id is null or branch_id = ?) "
        + "and (valid_until is null or valid_until > ?) order by valid_from,id limit 1025")
        .params(tenant, variant, unit, baseUnit, branch, time(at))
        .query((rs, row) -> mapPeriod(tenant, rs)).list();
  }

  public Optional<PriceResolver.ResolvedPrice> resolve(UUID tenant, UUID variant, UUID unit,
      UUID branch, BigDecimal quantity, Instant at) {
    var mapping = mapping(tenant, variant, unit);
    if (!mapping.saleAllowed()) { throw new CatalogException("UNIT_NOT_SALE_ALLOWED", 422); }
    ConversionPolicy.toBase(tenant, variant, mapping.value(), quantity);
    var periods = candidates(tenant, variant, unit, mapping.value().baseUnitId(), branch, at);
    return PriceResolver.resolve(tenant, variant, branch, RETAIL_TIER, mapping.value(), at, periods);
  }

  public List<PricePeriod> periods(UUID tenant, UUID variant) {
    return jdbc.sql("select * from catalog_price_period where tenant_id = ? and variant_id = ? "
        + "order by valid_from desc,id desc limit 201")
        .params(tenant, variant).query((rs, row) -> mapPeriod(tenant, rs)).list();
  }

  public List<PriceSchedule> schedules(UUID tenant, UUID variant) {
    return jdbc.sql("select * from catalog_price_period where tenant_id = ? and variant_id = ? "
        + "order by valid_from desc,id desc limit 201")
        .params(tenant, variant).query((rs, row) -> mapSchedule(rs)).list();
  }

  public PriceSchedule schedule(UUID tenant, UUID id) {
    return jdbc.sql("select * from catalog_price_period where tenant_id = ? and id = ?")
        .params(tenant, id).query((rs, row) -> mapSchedule(rs)).optional()
        .orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
  }

  public List<PricePeriod> overlappingCandidates(UUID tenant, UUID variant, UUID unit, UUID branch) {
    return jdbc.sql("select * from catalog_price_period where tenant_id = ? and variant_id = ? and unit_id = ? "
        + "and branch_id is not distinct from cast(? as uuid)")
        .params(tenant, variant, unit, branch).query((rs, row) -> mapPeriod(tenant, rs)).list();
  }

  public void insert(UUID tenant, PricePeriod period, Instant now) {
    jdbc.sql("insert into catalog_price_period "
        + "(id,tenant_id,variant_id,unit_id,tier_id,branch_id,version,unit_price,tax_inclusive,valid_from,valid_until,created_at) "
        + "values (?,?,?,?,?,?,?, ?,?,?,?,?)")
        .params(period.priceId(), tenant, period.variantId(), period.unitId(), RETAIL_TIER,
            period.branchId(), period.version(), period.unitPrice(), period.taxInclusive(),
            time(period.validFrom()), period.validUntil() == null ? null : time(period.validUntil()), time(now)).update();
  }

  private UnitPrecision unit(UUID tenant, UUID unit) {
    return jdbc.sql("select quantity_precision,fractional_allowed from catalog_unit where tenant_id = ? and id = ?")
        .params(tenant, unit).query((rs, row) -> new UnitPrecision(rs.getInt("quantity_precision"),
            rs.getBoolean("fractional_allowed"))).optional()
        .orElseThrow(() -> new CatalogException("INVALID_PRICE", 422));
  }

  private static PricePeriod mapPeriod(UUID tenant, ResultSet rs) throws SQLException {
    return new PricePeriod(tenant, rs.getObject("variant_id", UUID.class), rs.getObject("unit_id", UUID.class),
        rs.getObject("tier_id", UUID.class), rs.getObject("branch_id", UUID.class),
        rs.getObject("id", UUID.class), rs.getLong("version"), rs.getBigDecimal("unit_price"),
        rs.getBoolean("tax_inclusive"), instant(rs, "valid_from"),
        rs.getObject("valid_until", OffsetDateTime.class) == null ? null : instant(rs, "valid_until"));
  }

  private static PriceSchedule mapSchedule(ResultSet rs) throws SQLException {
    return new PriceSchedule(rs.getObject("id", UUID.class), rs.getObject("variant_id", UUID.class),
        rs.getObject("unit_id", UUID.class), rs.getObject("branch_id", UUID.class), rs.getLong("version"),
        rs.getBigDecimal("unit_price").stripTrailingZeros().toPlainString(), rs.getBoolean("tax_inclusive"),
        instant(rs, "valid_from"), rs.getObject("valid_until", OffsetDateTime.class) == null
            ? null : instant(rs, "valid_until"), instant(rs, "created_at"));
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    return rs.getObject(column, OffsetDateTime.class).toInstant();
  }

  private static OffsetDateTime time(Instant value) { return value.atOffset(ZoneOffset.UTC); }

  public record Mapping(UnitMapping value, boolean saleAllowed) {}

  private record VariantInfo(UUID baseUnit, long version) {}
}
