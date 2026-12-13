package com.pos.catalog.infrastructure;

import com.pos.catalog.application.CatalogCursor.Position;
import com.pos.catalog.application.CatalogException;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.dao.DataRetrievalFailureException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/** All lookups and links are tenant-qualified, including historical projections. */
@Repository
public class CatalogRepository {

  public List<PackEdge> packEdges(UUID tenant, UUID variant) {
    var edges = jdbc.sql("select parent_unit_id, child_unit_id, child_count from catalog_variant_pack_edge where tenant_id = ? and variant_id = ? order by position limit 51")
        .params(tenant, variant).query((rs, row) -> new PackEdge(rs.getObject("parent_unit_id", UUID.class),
            rs.getObject("child_unit_id", UUID.class), rs.getBigDecimal("child_count").toPlainString())).list();
    if (edges.size() > 50) throw new DataRetrievalFailureException("Pack hierarchy bound exceeded");
    return edges;
  }

  public void replacePackEdges(UUID tenant, UUID variant, List<PackEdge> edges) {
    jdbc.sql("delete from catalog_variant_pack_edge where tenant_id = ? and variant_id = ?").params(tenant, variant).update();
    for (int position = 0; position < edges.size(); position++) {
      var edge = edges.get(position);
      jdbc.sql("insert into catalog_variant_pack_edge values (?,?,?,?,?,?)")
          .params(tenant, variant, position, edge.parentUnitId(), edge.childUnitId(), new java.math.BigDecimal(edge.childCount())).update();
    }
  }

  public VariantDetails variantDetails(UUID tenant, UUID variant) {
    return jdbc.sql("select manufacturer_part_number, country_of_origin, storage_notes from catalog_variant_descriptive_details where tenant_id = ? and variant_id = ?")
        .params(tenant, variant).query((rs, row) -> new VariantDetails(rs.getString("manufacturer_part_number"),
            rs.getString("country_of_origin"), rs.getString("storage_notes"))).optional().orElse(null);
  }

  public void replaceVariantDetails(UUID tenant, UUID variant, VariantDetails value, boolean exists, Instant now) {
    if (exists) {
      requireUpdated(jdbc.sql("""
          update catalog_variant_descriptive_details
          set manufacturer_part_number = ?, country_of_origin = ?, storage_notes = ?, updated_at = ?
          where tenant_id = ? and variant_id = ?
          """).params(value.manufacturerPartNumber(), value.countryOfOrigin(), value.storageNotes(), time(now), tenant, variant).update());
    } else {
      jdbc.sql("""
          insert into catalog_variant_descriptive_details
            (tenant_id,variant_id,manufacturer_part_number,country_of_origin,storage_notes,created_at,updated_at)
          values (?,?,?,?,?,?,?)
          """).params(tenant, variant, value.manufacturerPartNumber(), value.countryOfOrigin(), value.storageNotes(), time(now), time(now)).update();
    }
  }

  public void updateMasterNames(UUID tenant, Master value, long expected, Instant now) {
    if (value.kind() == Kind.MANUFACTURER) {
      requireUpdated(jdbc.sql("""
          update catalog_manufacturer set legal_name = ?, display_name = ?, version = version + 1, updated_at = ?
          where tenant_id = ? and id = ? and version = ?
          """).params(value.names().get("legal"), value.names().get("display"), time(now), tenant, value.id(), expected).update());
    } else if (value.kind() == Kind.BRAND) {
      requireUpdated(jdbc.sql("""
          update catalog_brand set name = ?, version = version + 1, updated_at = ?
          where tenant_id = ? and id = ? and version = ?
          """).params(value.names().get("en"), time(now), tenant, value.id(), expected).update());
    } else if (value.kind() == Kind.UNIT) {
      requireUpdated(jdbc.sql("""
          update catalog_unit set display_name = ?, version = version + 1, updated_at = ?
          where tenant_id = ? and id = ? and version = ?
          """).params(value.names().get("en"), time(now), tenant, value.id(), expected).update());
    } else throw new IllegalArgumentException("Unsupported master name kind");
  }

  public List<SearchAlias> productSearchAliases(UUID tenant, UUID product) {
    var aliases = jdbc.sql("select locale, display_text from catalog_product_search_alias where tenant_id = ? and product_id = ? order by position limit 21")
        .params(tenant, product).query((rs, row) -> new SearchAlias(rs.getString("locale"), rs.getString("display_text"))).list();
    if (aliases.size() > 20) throw new DataRetrievalFailureException("Catalog alias bound exceeded");
    return aliases;
  }

  public void replaceProductSearchAliases(UUID tenant, UUID product, List<SearchAlias> aliases) {
    jdbc.sql("delete from catalog_product_search_alias where tenant_id = ? and product_id = ?").params(tenant, product).update();
    for (int position = 0; position < aliases.size(); position++) {
      var alias = aliases.get(position);
      jdbc.sql("""
          insert into catalog_product_search_alias
            (tenant_id,product_id,position,locale,display_text,normalized_text,normalization_version)
          values (?,?,?,?,?,?,1)
          """).params(tenant, product, position, alias.locale(), alias.text(),
              com.pos.catalog.domain.CatalogSearchTextV1.normalize(alias.text())).update();
    }
  }

  public void updateMasterStatus(UUID tenant, Kind kind, UUID id, boolean active, long expectedVersion, Instant now) {
    requireUpdated(jdbc.sql("update " + table(kind) + " set active = ?, version = version + 1, updated_at = ? where tenant_id = ? and id = ? and version = ?")
        .params(active, time(now), tenant, id, expectedVersion).update());
  }

  public List<DraftBarcode> draftBarcodes(UUID tenant, UUID variant) {
    return jdbc.sql("""
        select b.*, r.retired_at, p.id as active_period_id,
          exists (select 1 from catalog_identifier_period h where h.tenant_id = b.tenant_id and h.assignment_id = b.id) as was_published
        from catalog_draft_barcode b
        left join catalog_draft_barcode_retirement r on r.tenant_id = b.tenant_id and r.barcode_id = b.id
        left join catalog_identifier_period p on p.tenant_id = b.tenant_id and p.assignment_id = b.id and p.valid_until is null
        where b.tenant_id = ? and b.variant_id = ? order by b.id limit 51
        """)
        .params(tenant, variant).query((rs, row) -> new DraftBarcode(rs.getObject("id", UUID.class),
            variant, rs.getObject("unit_id", UUID.class), rs.getString("symbology"), rs.getString("raw_value"),
            rs.getString("canonical_gtin14"), rs.getBigDecimal("base_factor").stripTrailingZeros().toPlainString(),
            rs.getObject("retired_at") != null ? "RETIRED" : rs.getObject("active_period_id") != null ? "ACTIVE" : rs.getBoolean("was_published") ? "INACTIVE" : "DRAFT")).list();
  }

  public void retireDraftBarcode(UUID tenant, UUID barcode, UUID actor, String reason, Instant now) {
    jdbc.sql("insert into catalog_draft_barcode_retirement (tenant_id,barcode_id,actor_id,retired_at,reason) values (?,?,?,?,?)")
        .params(tenant, barcode, actor, time(now), reason).update();
  }

  public DraftBarcode findDraftBarcode(UUID tenant, String canonical) {
    return jdbc.sql("""
        select b.*, r.retired_at, p.id as active_period_id,
          exists (select 1 from catalog_identifier_period h where h.tenant_id = b.tenant_id and h.assignment_id = b.id) as was_published
        from catalog_draft_barcode b
        left join catalog_draft_barcode_retirement r on r.tenant_id = b.tenant_id and r.barcode_id = b.id
        left join catalog_identifier_period p on p.tenant_id = b.tenant_id and p.assignment_id = b.id and p.valid_until is null
        where b.tenant_id = ? and b.canonical_gtin14 = ?
        """).params(tenant, canonical).query((rs, row) -> new DraftBarcode(rs.getObject("id", UUID.class),
            rs.getObject("variant_id", UUID.class), rs.getObject("unit_id", UUID.class),
            rs.getString("symbology"), rs.getString("raw_value"), rs.getString("canonical_gtin14"),
            rs.getBigDecimal("base_factor").stripTrailingZeros().toPlainString(),
            rs.getObject("retired_at") != null ? "RETIRED" : rs.getObject("active_period_id") != null ? "ACTIVE" : rs.getBoolean("was_published") ? "INACTIVE" : "DRAFT")).optional()
        .orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
  }

  public boolean barcodeReserved(UUID tenant, String canonical) {
    return jdbc.sql("select count(*) from catalog_draft_barcode where tenant_id = ? and canonical_gtin14 = ?")
        .params(tenant, canonical).query(Integer.class).single() != 0;
  }

  public void insertDraftBarcode(UUID tenant, DraftBarcode value, String reason, Instant now) {
    jdbc.sql("""
        insert into catalog_draft_barcode
          (id,tenant_id,variant_id,unit_id,symbology,raw_value,canonical_gtin14,base_factor,reason,created_at)
        values (?,?,?,?,?,?,?,?,?,?)
        """).params(value.id(), tenant, value.variantId(), value.unitId(), value.symbology(), value.rawValue(),
            value.canonicalGtin14(), new java.math.BigDecimal(value.baseFactor()), reason, time(now)).update();
  }

  private final JdbcClient jdbc;
  private final JsonMapper json;

  public CatalogRepository(JdbcClient jdbc, JsonMapper json) { this.jdbc = jdbc; this.json = json; }

  public record Row<T>(T value, Instant at, UUID id) {}

  public record StoredChange(
      UUID id, Instant at, UUID actorId, String action, String reason, Long fromVersion,
      long toVersion, String before, String after) {}

  public Master master(UUID tenant, Kind kind, UUID id) {
    var value = jdbc.sql("select * from " + table(kind) + " where tenant_id = ? and id = ?")
        .params(tenant, id).query((rs, row) -> mapMaster(kind, rs)).optional()
        .orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
    return kind == Kind.CATEGORY ? withPath(value, paths(tenant, List.of(id)).get(id)) : value;
  }

  public List<Row<Master>> masters(UUID tenant, Kind kind, String query, Boolean active,
      UUID parent, int limit, Position position) {
    return masters(tenant, kind, query, active, parent, limit, position, false, null);
  }

  public List<Row<Master>> compatibleBrands(UUID tenant, String query, Boolean active, UUID manufacturer,
      int limit, Position position) {
    return masters(tenant, Kind.BRAND, query, active, null, limit, position, true, manufacturer);
  }

  private List<Row<Master>> masters(UUID tenant, Kind kind, String query, Boolean active,
      UUID parent, int limit, Position position, boolean compatibleBrands, UUID manufacturer) {
    var sql = new StringBuilder("select * from " + table(kind) + " where tenant_id = ? and created_at <= ?");
    var args = new ArrayList<Object>();
    args.add(tenant);
    args.add(time(position.cutoff()));
    if (active != null) { sql.append(" and active = ?"); args.add(active); }
    if (compatibleBrands) {
      sql.append(manufacturer == null ? " and manufacturer_id is null" : " and (manufacturer_id = ? or manufacturer_id is null)");
      if (manufacturer != null) args.add(manufacturer);
    }
    if (kind == Kind.CATEGORY) {
      sql.append(parent == null ? " and parent_id is null" : " and parent_id = ?");
      if (parent != null) { args.add(parent); }
    }
    if (!query.isEmpty()) {
      var field = switch (kind) {
        case MANUFACTURER -> "display_name";
        case BRAND, CATEGORY -> "name";
        case UNIT -> "code";
        default -> throw new IllegalArgumentException("Not a master");
      };
      var pattern = "%" + query.replace("!", "!!").replace("%", "!%") .replace("_", "!_") + "%";
      if (kind == Kind.UNIT) {
        sql.append(" and (lower(code) like ? escape '!' or lower(display_name) like ? escape '!')");
        args.add(pattern); args.add(pattern);
      } else {
        sql.append(" and lower(").append(field).append(") like ? escape '!'");
        args.add(pattern);
      }
    }
    appendPosition(sql, args, "created_at", position);
    sql.append(" order by created_at desc, id desc limit ?");
    args.add(limit);
    var rows = jdbc.sql(sql.toString()).params(args).query((rs, row) ->
        new Row<>(mapMaster(kind, rs), instant(rs, "created_at"), rs.getObject("id", UUID.class))).list();
    if (kind != Kind.CATEGORY || rows.isEmpty()) { return rows; }
    var paths = paths(tenant, rows.stream().map(Row::id).toList());
    return rows.stream().map(row -> new Row<>(withPath(row.value(), paths.get(row.id())), row.at(), row.id())).toList();
  }

  public Product product(UUID tenant, UUID id) {
    var product = jdbc.sql("select * from catalog_product where tenant_id = ? and id = ?")
        .params(tenant, id).query((rs, row) -> {
          var names = new HashMap<String, String>();
          if (rs.getString("name_en") != null) { names.put("en", rs.getString("name_en")); }
          if (rs.getString("name_ur") != null) { names.put("ur", rs.getString("name_ur")); }
          var type = ProductType.valueOf(rs.getString("product_type"));
          return new Product(id, rs.getString("sku"), names, rs.getString("description"),
              rs.getObject("category_id", UUID.class), rs.getObject("manufacturer_id", UUID.class),
              rs.getObject("brand_id", UUID.class), rs.getString("status"), type, rs.getLong("version"),
              Map.of("trackInventory", type == ProductType.STOCKED_GOOD), List.of());
        }).optional().orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
    var variants = jdbc.sql("""
        select * from catalog_variant where tenant_id = ? and product_id = ? order by created_at, id limit 201
        """).params(tenant, id).query((rs, row) -> mapVariant(rs)).list();
    if (variants.size() > 200) { throw new DataRetrievalFailureException("Catalog variant bound exceeded"); }
    return new Product(product.id(), product.sku(), product.names(), product.description(), product.categoryId(),
        product.manufacturerId(), product.brandId(), product.status(), product.type(), product.version(),
        product.inventoryPolicy(), variants);
  }

  public Variant variant(UUID tenant, UUID id) {
    return jdbc.sql("select * from catalog_variant where tenant_id = ? and id = ?")
        .params(tenant, id).query((rs, row) -> mapVariant(rs)).optional()
        .orElseThrow(() -> new CatalogException("NOT_FOUND", 404));
  }

  /** Stock ownership pins semantics through the catalog owner, never by inventory editing catalog tables. */
  public void pinStockSemantics(UUID tenant, com.pos.catalog.application.OpeningStockCatalog.Capture capture) {
    jdbc.sql("""
        insert into catalog_stock_usage (tenant_id,variant_id,base_unit_id,tracking_policy_id)
        select ?,?,?,? where not exists (select 1 from catalog_stock_usage where tenant_id = ? and variant_id = ?)
        """).params(tenant, capture.variantId(), capture.baseUnitId(), capture.trackingPolicyId(), tenant, capture.variantId()).update();
    jdbc.sql("update catalog_tracking_policy set historical_used = true where tenant_id = ? and id = ?")
        .params(tenant, capture.trackingPolicyId()).update();
    jdbc.sql("update catalog_variant_unit set historical_used = true where tenant_id = ? and variant_id = ? and unit_id = ?")
        .params(tenant, capture.variantId(), capture.baseUnitId()).update();
  }

  public boolean combinationExists(UUID tenant, UUID product, String signature) {
    return jdbc.sql("select count(*) from catalog_variant where tenant_id = ? and product_id = ? and attribute_signature = ?")
        .params(tenant, product, signature).query(Integer.class).single() != 0;
  }

  /** Bounded product-wide reads for classification capture; avoids per-variant query fan-out. */
  public List<VariantUnit> classificationMappings(UUID tenant,UUID product) {
    var rows=jdbc.sql("""
        select m.* from catalog_variant_unit m join catalog_variant v on v.tenant_id=m.tenant_id and v.id=m.variant_id
        where v.tenant_id=? and v.product_id=? order by m.variant_id,m.unit_id limit 10001
        """).params(tenant,product).query((r,n)->mapVariantUnit(r)).list();
    if(rows.size()>10000)throw new DataRetrievalFailureException("Classification mapping bound exceeded");return rows;
  }
  public List<TrackingSettings> classificationTracking(UUID tenant,UUID product) {
    var rows=jdbc.sql("""
        select t.* from catalog_tracking_policy t join catalog_variant v on v.tenant_id=t.tenant_id and v.id=t.variant_id
        where v.tenant_id=? and v.product_id=? order by t.variant_id limit 201
        """).params(tenant,product).query((r,n)->new TrackingSettings(r.getObject("id",UUID.class),r.getObject("variant_id",UUID.class),
            BaseKind.valueOf(r.getString("base_kind")),TrackingMode.valueOf(r.getString("tracking_mode")),r.getBoolean("expiry_required"),r.getObject("shelf_life_days",Integer.class),
            r.getInt("minimum_remaining_days"),r.getInt("near_expiry_days"),r.getBoolean("variable_weight"),r.getBoolean("historical_used"),r.getLong("version"))).list();
    if(rows.size()>200)throw new DataRetrievalFailureException("Classification tracking bound exceeded");return rows;
  }
  public List<DraftBarcode> classificationCodes(UUID tenant,UUID product) {
    var rows=jdbc.sql("""
        select b.*,r.retired_at from catalog_draft_barcode b join catalog_variant v on v.tenant_id=b.tenant_id and v.id=b.variant_id
        left join catalog_draft_barcode_retirement r on r.tenant_id=b.tenant_id and r.barcode_id=b.id
        where v.tenant_id=? and v.product_id=? order by b.variant_id,b.canonical_gtin14 limit 10001
        """).params(tenant,product).query((r,n)->new DraftBarcode(r.getObject("id",UUID.class),r.getObject("variant_id",UUID.class),r.getObject("unit_id",UUID.class),
            r.getString("symbology"),r.getString("raw_value"),r.getString("canonical_gtin14"),r.getBigDecimal("base_factor").stripTrailingZeros().toPlainString(),r.getObject("retired_at")==null?"DRAFT":"RETIRED")).list();
    if(rows.size()>10000)throw new DataRetrievalFailureException("Classification code bound exceeded");return rows;
  }
  public List<Master> classificationUnits(UUID tenant,UUID product) {
    var rows=jdbc.sql("""
        select u.* from catalog_unit u join (
          select tenant_id,base_unit_id as unit_id from catalog_variant where tenant_id=? and product_id=?
          union
          select m.tenant_id,m.unit_id from catalog_variant_unit m join catalog_variant v on v.tenant_id=m.tenant_id and v.id=m.variant_id
            where v.tenant_id=? and v.product_id=?
        ) wanted on wanted.tenant_id=u.tenant_id and wanted.unit_id=u.id order by u.id limit 10201
        """).params(tenant,product,tenant,product).query((r,n)->mapMaster(Kind.UNIT,r)).list();
    if(rows.size()>10200)throw new DataRetrievalFailureException("Classification unit bound exceeded");return rows;
  }

  public List<VariantUnit> variantUnits(UUID tenant, UUID variant) {
    var result = jdbc.sql("select * from catalog_variant_unit where tenant_id = ? and variant_id = ? order by unit_id limit 51")
        .params(tenant, variant).query((rs, row) -> mapVariantUnit(rs)).list();
    if (result.size() > 50) { throw new DataRetrievalFailureException("Catalog unit mapping bound exceeded"); }
    return result;
  }

  public void saveVariantUnit(UUID tenant, VariantUnit value, Long expectedVersion, Instant now) {
    if (expectedVersion == null) {
      jdbc.sql("""
          insert into catalog_variant_unit
            (id,tenant_id,variant_id,unit_id,base_factor,sale_allowed,purchase_allowed,whole_pack_only,
             historical_used,version,created_at,updated_at)
          values (?,?,?,?,?,?,?,?,false,0,?,?)
          """).params(value.id(), tenant, value.variantId(), value.unitId(), new java.math.BigDecimal(value.baseFactor()),
              value.saleAllowed(), value.purchaseAllowed(), value.wholePackOnly(), time(now), time(now)).update();
    } else {
      requireUpdated(jdbc.sql("""
          update catalog_variant_unit set base_factor = ?, sale_allowed = ?, purchase_allowed = ?,
            whole_pack_only = ?, version = version + 1, updated_at = ?
          where tenant_id = ? and id = ? and version = ? and historical_used = false
          """).params(new java.math.BigDecimal(value.baseFactor()), value.saleAllowed(), value.purchaseAllowed(),
              value.wholePackOnly(), time(now), tenant, value.id(), expectedVersion).update());
    }
  }

  private static VariantUnit mapVariantUnit(ResultSet rs) throws SQLException {
    return new VariantUnit(rs.getObject("id", UUID.class), rs.getObject("variant_id", UUID.class),
        rs.getObject("unit_id", UUID.class), rs.getBigDecimal("base_factor").stripTrailingZeros().toPlainString(),
        rs.getBoolean("sale_allowed"), rs.getBoolean("purchase_allowed"), rs.getBoolean("whole_pack_only"),
        rs.getBoolean("historical_used"), rs.getLong("version"));
  }

  public TrackingSettings variantTracking(UUID tenant, UUID variant) {
    return jdbc.sql("select * from catalog_tracking_policy where tenant_id = ? and variant_id = ?")
        .params(tenant, variant).query((rs, row) -> new TrackingSettings(
            rs.getObject("id", UUID.class), rs.getObject("variant_id", UUID.class),
            BaseKind.valueOf(rs.getString("base_kind")), TrackingMode.valueOf(rs.getString("tracking_mode")),
            rs.getBoolean("expiry_required"), rs.getObject("shelf_life_days", Integer.class),
            rs.getInt("minimum_remaining_days"), rs.getInt("near_expiry_days"), rs.getBoolean("variable_weight"),
            rs.getBoolean("historical_used"), rs.getLong("version"))).optional().orElse(null);
  }

  /** Loads mapping-unit semantics in one bounded query, avoiding a per-mapping master lookup. */
  public Map<UUID, Master> variantUnitMasters(UUID tenant, UUID variant) {
    var units = jdbc.sql("""
        select u.* from catalog_unit u join catalog_variant_unit m
          on m.tenant_id = u.tenant_id and m.unit_id = u.id
        where m.tenant_id = ? and m.variant_id = ? limit 51
        """).params(tenant, variant).query((rs, row) -> mapMaster(Kind.UNIT, rs)).list();
    if (units.size() > 50) { throw new DataRetrievalFailureException("Catalog unit mapping bound exceeded"); }
    var result = new HashMap<UUID, Master>();
    units.forEach(unit -> result.put(unit.id(), unit));
    return Map.copyOf(result);
  }

  public void saveVariantTracking(UUID tenant, TrackingSettings value, Long expectedVersion, Instant now) {
    if (expectedVersion == null) {
      jdbc.sql("""
          insert into catalog_tracking_policy
            (id,tenant_id,variant_id,base_kind,tracking_mode,expiry_required,shelf_life_days,
             minimum_remaining_days,near_expiry_days,variable_weight,historical_used,version,created_at,updated_at)
          values (?,?,?,?,?,?,?,?,?,?,false,0,?,?)
          """).params(value.id(), tenant, value.variantId(), value.baseKind().name(), value.trackingMode().name(),
              value.expiryRequired(), value.shelfLifeDays(), value.minimumRemainingDays(), value.nearExpiryDays(),
              value.variableWeight(), time(now), time(now)).update();
    } else {
      requireUpdated(jdbc.sql("""
          update catalog_tracking_policy set base_kind = ?, tracking_mode = ?, expiry_required = ?, shelf_life_days = ?,
            minimum_remaining_days = ?, near_expiry_days = ?, variable_weight = ?, version = version + 1, updated_at = ?
          where tenant_id = ? and id = ? and version = ? and historical_used = false
          """).params(value.baseKind().name(), value.trackingMode().name(), value.expiryRequired(), value.shelfLifeDays(),
              value.minimumRemainingDays(), value.nearExpiryDays(), value.variableWeight(), time(now), tenant,
              value.id(), expectedVersion).update());
    }
  }

  public void insertVariant(UUID tenant, Variant value, String normalized, String signature, Instant now) {
    jdbc.sql("""
        insert into catalog_variant
          (id,tenant_id,product_id,sku,normalized_sku,attributes,attribute_signature,base_unit_id,status,version,created_at)
        values (?,?,?,?,?,?,?,?,'DRAFT',0,?)
        """).params(value.id(), tenant, value.productId(), value.sku(), normalized,
            json.writeValueAsString(value.attributes()), signature, value.baseUnitId(), time(now)).update();
    jdbc.sql("insert into catalog_sku_identity (tenant_id,normalized_sku,variant_id) values (?,?,?)")
        .params(tenant, normalized, value.id()).update();
  }

  public void advanceProductVersion(UUID tenant, UUID id, long expected, Instant now) {
    requireUpdated(jdbc.sql("""
        update catalog_product set version = version + 1, updated_at = ?
        where tenant_id = ? and id = ? and version = ? and status = 'DRAFT'
        """).params(time(now), tenant, id, expected).update());
  }

  private Variant mapVariant(ResultSet rs) throws SQLException {
    var attributes = new HashMap<String, String>();
    json.readTree(rs.getString("attributes")).properties()
        .forEach(entry -> attributes.put(entry.getKey(), entry.getValue().asString()));
    return new Variant(rs.getObject("id", UUID.class), rs.getObject("product_id", UUID.class), rs.getString("sku"),
        attributes, rs.getObject("base_unit_id", UUID.class), rs.getString("status"), rs.getLong("version"));
  }

  public void insertMaster(UUID tenant, Master master, Instant now) {
    switch (master.kind()) {
      case MANUFACTURER -> jdbc.sql("""
          insert into catalog_manufacturer
            (id,tenant_id,code,legal_name,display_name,active,version,created_at,updated_at)
          values (?,?,?,?,?,?,0,?,?)
          """).params(master.id(), tenant, master.code(), master.names().get("legal"),
              master.names().get("display"), master.active(), time(now), time(now)).update();
      case BRAND -> jdbc.sql("""
          insert into catalog_brand (id,tenant_id,name,manufacturer_id,active,version,created_at,updated_at)
          values (?,?,?,?,true,0,?,?)
          """).params(master.id(), tenant, master.names().get("en"), master.manufacturerId(), time(now), time(now)).update();
      case CATEGORY -> jdbc.sql("""
          insert into catalog_category (id,tenant_id,name,parent_id,active,version,created_at,updated_at)
          values (?,?,?,?,true,0,?,?)
          """).params(master.id(), tenant, master.names().get("en"), master.parentId(), time(now), time(now)).update();
      case UNIT -> jdbc.sql("""
          insert into catalog_unit
            (id,tenant_id,code,dimension,quantity_precision,fractional_allowed,active,version,created_at,updated_at)
          values (?,?,?,?,?,?,true,0,?,?)
          """).params(master.id(), tenant, master.code(), master.dimension().name(), master.precision(),
              master.fractionalAllowed(), time(now), time(now)).update();
      default -> throw new IllegalArgumentException("Not a master");
    }
  }

  public boolean codeExists(UUID tenant, Kind kind, String code) {
    return jdbc.sql("select count(*) from " + table(kind) + " where tenant_id = ? and code = ?")
        .params(tenant, code).query(Integer.class).single() != 0;
  }

  public boolean skuExists(UUID tenant, String normalized) {
    return jdbc.sql("select count(*) from catalog_sku_identity where tenant_id = ? and normalized_sku = ?")
        .params(tenant, normalized).query(Integer.class).single() != 0;
  }

  public void insertProduct(UUID tenant, Product value, String normalized, Instant now) {
    jdbc.sql("""
        insert into catalog_product
          (id,tenant_id,sku,normalized_sku,name_en,name_ur,description,category_id,manufacturer_id,brand_id,
           status,product_type,version,created_at,updated_at)
        values (?,?,?,?,?,?,?,?,?,?,'DRAFT',?,0,?,?)
        """).params(value.id(), tenant, value.sku(), normalized, value.names().get("en"), value.names().get("ur"),
            value.description(), value.categoryId(), value.manufacturerId(), value.brandId(), value.type().name(),
            time(now), time(now)).update();
    jdbc.sql("insert into catalog_sku_identity (tenant_id,normalized_sku,product_id) values (?,?,?)")
        .params(tenant, normalized, value.id()).update();
  }

  public void updateCategory(UUID tenant, Master value, long expected, Instant now) {
    requireUpdated(jdbc.sql("""
        update catalog_category set name = ?, parent_id = ?, version = version + 1, updated_at = ?
        where tenant_id = ? and id = ? and version = ?
        """).params(value.names().get("en"), value.parentId(), time(now), tenant, value.id(), expected).update());
  }

  public void updateProduct(UUID tenant, Product value, long expected, Instant now) {
    requireUpdated(jdbc.sql("""
        update catalog_product set name_en = ?, name_ur = ?, description = ?, category_id = ?,
          manufacturer_id = ?, brand_id = ?, version = version + 1, updated_at = ?
        where tenant_id = ? and id = ? and version = ? and status = 'DRAFT'
        """).params(value.names().get("en"), value.names().get("ur"), value.description(), value.categoryId(),
            value.manufacturerId(), value.brandId(), time(now), tenant, value.id(), expected).update());
  }

  /** Bounded ancestor query batches all page IDs, avoiding a query per returned category. */
  public Map<UUID, List<UUID>> paths(UUID tenant, List<UUID> ids) {
    var placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
    var params = new ArrayList<Object>();
    params.add(tenant);
    params.addAll(ids);
    params.add(tenant);
    var result = new HashMap<UUID, List<UUID>>();
    jdbc.sql("""
        with recursive ancestors(root_id,id,parent_id,depth) as (
          select id,id,parent_id,1 from catalog_category where tenant_id = ? and id in (
        """ + placeholders + """
          ) union all
          select a.root_id,c.id,c.parent_id,a.depth+1 from ancestors a
          join catalog_category c on c.tenant_id = ? and c.id = a.parent_id where a.depth < 33
        ) select root_id,id,depth from ancestors order by depth desc
        """).params(params).query((rs, row) -> {
          if (rs.getInt("depth") > 32) { throw new CatalogException("CATEGORY_DEPTH_EXCEEDED", 422); }
          result.computeIfAbsent(rs.getObject("root_id", UUID.class), key -> new ArrayList<>())
              .add(rs.getObject("id", UUID.class));
          return rs.getInt("depth");
        }).list();
    return result;
  }

  public int subtreeDepth(UUID tenant, UUID id) {
    return jdbc.sql("""
        with recursive descendants(id,depth) as (
          select id,1 from catalog_category where tenant_id = ? and id = ? union all
          select c.id,d.depth+1 from descendants d join catalog_category c
          on c.tenant_id = ? and c.parent_id = d.id where d.depth < 33
        ) select max(depth) from descendants
        """).params(tenant, id, tenant).query(Integer.class).single();
  }

  public void insertChange(UUID tenant, UUID id, Kind kind, UUID resource, UUID actor, Long from,
      long to, String reason, String before, String after, Instant now, UUID correlation) {
    jdbc.sql("""
        insert into catalog_change
          (id,tenant_id,resource_kind,resource_id,actor_id,action,reason,from_version,to_version,
           before_state,after_state,occurred_at,correlation_id)
        values (?,?,?,?,?,?,?,?,?,?,?,?,?)
        """).params(id, tenant, kind.name(), resource, actor, from == null ? "CREATED" : "UPDATED",
            reason, from, to, before, after, time(now), correlation).update();
  }

  public List<Row<StoredChange>> history(UUID tenant, Kind kind, UUID id, int limit, Position position) {
    var sql = new StringBuilder("select * from catalog_change where tenant_id = ? and resource_kind = ? and resource_id = ? and occurred_at <= ?");
    var args = new ArrayList<Object>(List.of(tenant, kind.name(), id, time(position.cutoff())));
    appendPosition(sql, args, "occurred_at", position);
    sql.append(" order by occurred_at desc, id desc limit ?");
    args.add(limit);
    return jdbc.sql(sql.toString()).params(args).query((rs, row) -> {
      var change = new StoredChange(rs.getObject("id", UUID.class), instant(rs, "occurred_at"),
          rs.getObject("actor_id", UUID.class), rs.getString("action"), rs.getString("reason"),
          rs.getObject("from_version", Long.class), rs.getLong("to_version"),
          rs.getString("before_state"), rs.getString("after_state"));
      return new Row<>(change, change.at(), change.id());
    }).list();
  }

  private static Master mapMaster(Kind kind, ResultSet rs) throws SQLException {
    var names = switch (kind) {
      case MANUFACTURER -> Map.of("legal", rs.getString("legal_name"), "display", rs.getString("display_name"));
      case BRAND, CATEGORY -> Map.of("en", rs.getString("name"));
      case UNIT -> Map.of("en", rs.getString("display_name") == null ? rs.getString("code") : rs.getString("display_name"));
      default -> throw new IllegalArgumentException("Not a master");
    };
    return new Master(rs.getObject("id", UUID.class), kind,
        kind == Kind.MANUFACTURER || kind == Kind.UNIT ? rs.getString("code") : null,
        names, rs.getBoolean("active"), rs.getLong("version"),
        kind == Kind.CATEGORY ? rs.getObject("parent_id", UUID.class) : null, List.of(),
        kind == Kind.BRAND ? rs.getObject("manufacturer_id", UUID.class) : null,
        kind == Kind.UNIT ? Dimension.valueOf(rs.getString("dimension")) : null,
        kind == Kind.UNIT ? rs.getInt("quantity_precision") : null,
        kind == Kind.UNIT ? rs.getBoolean("fractional_allowed") : null);
  }

  private static Master withPath(Master value, List<UUID> path) {
    return new Master(value.id(), value.kind(), value.code(), value.names(), value.active(), value.version(),
        value.parentId(), path, value.manufacturerId(), value.dimension(), value.precision(), value.fractionalAllowed());
  }

  private static void appendPosition(StringBuilder sql, List<Object> args, String column, Position position) {
    if (position.lastAt() != null) {
      sql.append(" and (").append(column).append(" < ? or (").append(column).append(" = ? and id < ?))");
      args.add(time(position.lastAt())); args.add(time(position.lastAt())); args.add(position.lastId());
    }
  }

  private static String table(Kind kind) {
    return switch (kind) {
      case MANUFACTURER -> "catalog_manufacturer";
      case BRAND -> "catalog_brand";
      case CATEGORY -> "catalog_category";
      case UNIT -> "catalog_unit";
      case PRODUCT -> throw new IllegalArgumentException("Not a master");
    };
  }

  private static Instant instant(ResultSet rs, String column) throws SQLException {
    return rs.getObject(column, OffsetDateTime.class).toInstant();
  }

  private static OffsetDateTime time(Instant value) { return value.atOffset(ZoneOffset.UTC); }

  private static void requireUpdated(int rows) {
    if (rows != 1) { throw new CatalogException("VERSION_CONFLICT", 412); }
  }
}
