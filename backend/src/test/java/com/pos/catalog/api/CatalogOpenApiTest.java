package com.pos.catalog.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.pos.catalog.application.CatalogModels.ActorRef;
import com.pos.catalog.application.CatalogModels.BrandInput;
import com.pos.catalog.application.CatalogModels.CategoryInput;
import com.pos.catalog.application.CatalogModels.Change;
import com.pos.catalog.application.CatalogModels.ConversionPreview;
import com.pos.catalog.application.CatalogModels.Dimension;
import com.pos.catalog.application.CatalogModels.HistoryEntry;
import com.pos.catalog.application.CatalogModels.ManufacturerInput;
import com.pos.catalog.application.CatalogModels.Master;
import com.pos.catalog.application.CatalogModels.MutationResult;
import com.pos.catalog.application.CatalogModels.Page;
import com.pos.catalog.application.CatalogModels.Product;
import com.pos.catalog.application.CatalogModels.ProductInput;
import com.pos.catalog.application.CatalogModels.ProductMetadata;
import com.pos.catalog.application.CatalogModels.TrackingSettings;
import com.pos.catalog.application.CatalogModels.UnitInput;
import com.pos.catalog.application.CatalogModels.Variant;
import com.pos.catalog.application.CatalogModels.VariantInput;
import com.pos.catalog.application.CatalogModels.VariantTracking;
import com.pos.catalog.application.CatalogModels.VariantTrackingInput;
import com.pos.catalog.application.CatalogModels.VariantUnit;
import com.pos.catalog.application.CatalogModels.VariantUnitInput;
import com.pos.catalog.application.CatalogModels.VariantUnits;
import com.pos.catalog.application.CatalogSearchModels.MatchType;
import com.pos.catalog.application.CatalogSearchModels.ProductDiscoveryItem;
import com.pos.catalog.application.CatalogSearchModels.ProductDiscoveryPage;
import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.ProductType;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import com.pos.platform.security.InstalledEndpointRegistry;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class CatalogOpenApiTest {

  @Test
  void masterStatusInputAllowsOnlyAnExplicitBooleanAndRequiredReason() throws IOException {
    var json = JsonMapper.builder().build();
    var contract = json.readTree(Files.readString(Path.of("..", "docs", "design", "contracts", "catalog-workspace.openapi.json")));
    var input = contract.at("/components/schemas/MasterStatusInput");
    assertFalse(input.path("additionalProperties").asBoolean());
    assertEquals(Set.of("active", "reason"), propertyNames(input.path("properties")));
    assertEquals(Set.of("active", "reason"), textValues(input.path("required")));
    assertEquals("boolean", input.at("/properties/active/type").asString());
    assertFalse(input.at("/properties/active").has("default"));
    assertEquals("#/components/schemas/Reason", input.at("/properties/reason/$ref").asString());
  }

  private static final Set<String> HTTP_METHODS = Set.of(
      "get", "put", "post", "delete", "options", "head", "patch", "trace");
  private JsonNode document;

  @BeforeEach
  void readContractFromBackendBasedir() throws IOException {
    var path = Path.of("..", "docs", "design", "contracts", "catalog-workspace.openapi.json");
    var json = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build();
    document = json.readTree(Files.readString(path));
  }

  @Test
  void describesExactlyTheInstalledCatalogRoutesWithUniqueOperationIds() {
    assertEquals("3.1.0", document.path("openapi").asString());
    var registered = new InstalledEndpointRegistry().endpoints().stream()
        .filter(endpoint -> endpoint.controller() == CatalogController.class)
        .collect(Collectors.toMap(endpoint -> endpoint.method().name() + " " + endpoint.path(),
            InstalledEndpointRegistry.Endpoint::handlerMethod));
    var described = new HashSet<String>();
    var operationIds = new HashSet<String>();
    for (var route : routes()) {
      var key = route.method().toUpperCase(Locale.ROOT) + " " + route.path();
      assertTrue(described.add(key), key);
      var operationId = route.operation().path("operationId").asString();
      assertFalse(operationId.isBlank(), key);
      assertTrue(operationIds.add(operationId), operationId);
      assertEquals(registered.get(key), operationId, key);
    }
    assertEquals(36, registered.size());
    assertEquals(registered.keySet(), described);
    assertEquals(7L, routes().stream().filter(route -> route.method().equals("post")).count());
    assertEquals(6L, routes().stream().filter(route -> route.method().equals("patch")).count());
    assertEquals(2L, routes().stream().filter(route -> route.method().equals("put")).count());
    assertEquals(21L, routes().stream().filter(route -> route.method().equals("get")).count());
    var overview = document.at("/info/description").asString();
    assertTrue(overview.contains("36 installed CatalogController routes"));
    assertTrue(overview.contains("7 POST, 6 PATCH, 2 PUT, 21 GET"));
    assertEquals("products", document.at("/paths/~1api~1v1~1catalog~1products/get/operationId").asString());
    assertEquals("createVariant", document.at("/paths/~1api~1v1~1catalog~1products~1{id}~1variants/post/operationId").asString());
    assertEquals("variant", document.at("/paths/~1api~1v1~1catalog~1variants~1{id}/get/operationId").asString());
    assertEquals(Set.of("parameters", "get"),
        propertyNames(document.path("paths").path("/api/v1/catalog/variants/{id}")));
    assertEquals("variantUnits", document.at("/paths/~1api~1v1~1catalog~1variants~1{id}~1units/get/operationId").asString());
    assertEquals("setVariantUnit", document.at("/paths/~1api~1v1~1catalog~1variants~1{id}~1units~1{unitId}/put/operationId").asString());
    assertEquals("previewConversion", document.at("/paths/~1api~1v1~1catalog~1variants~1{id}~1units~1{unitId}~1conversion/get/operationId").asString());
    assertEquals(Set.of("parameters", "get"),
        propertyNames(document.path("paths").path("/api/v1/catalog/variants/{id}/units")));
    assertEquals(Set.of("parameters", "put"),
        propertyNames(document.path("paths").path("/api/v1/catalog/variants/{id}/units/{unitId}")));
    assertEquals(Set.of("parameters", "get"),
        propertyNames(document.path("paths").path("/api/v1/catalog/variants/{id}/units/{unitId}/conversion")));
    assertEquals(Set.of("parameters", "get", "put"),
        propertyNames(document.path("paths").path("/api/v1/catalog/variants/{id}/tracking-policy")));
    assertEquals("variantTracking", document.at("/paths/~1api~1v1~1catalog~1variants~1{id}~1tracking-policy/get/operationId").asString());
    assertEquals("setVariantTracking", document.at("/paths/~1api~1v1~1catalog~1variants~1{id}~1tracking-policy/put/operationId").asString());
    assertFalse(document.path("paths").has("/api/v1/catalog/variants/{id}/history"));
  }

  @Test
  void everyReferenceIsLocalAndResolvesIncludingSchemaReferences() {
    var references = new HashSet<String>();
    collectReferences(document, references);
    assertFalse(references.isEmpty());
    assertTrue(references.stream().anyMatch(ref -> ref.startsWith("#/components/schemas/")));
    for (var reference : references) {
      assertTrue(reference.startsWith("#/components/"), reference);
      var target = document.at(reference.substring(1));
      assertFalse(target.isMissingNode(), reference);
      assertTrue(target.isObject(), reference);
      resolve(target);
    }
  }

  @Test
  void discoveryContractIsClosedBoundedAndUsesReadSpecificThrottleErrors() {
    var route = routes().stream().filter(value -> value.method().equals("get")
        && value.path().equals("/api/v1/catalog/products")).findFirst().orElseThrow();
    assertEquals("products", route.operation().path("operationId").asString());
    var parameters = parameters(route);
    assertEquals(Set.of("query:q", "query:context", "query:status", "query:categoryId", "query:manufacturerId",
        "query:brandId", "query:limit", "query:cursor"), parameters.keySet());
    assertEquals(128, parameters.get("query:q").at("/schema/maxLength").asInt());
    assertEquals("CATALOG", parameters.get("query:context").at("/schema/default").asString());
    assertEquals("DRAFT", parameters.get("query:status").at("/schema/default").asString());
    assertEquals(20, parameters.get("query:limit").at("/schema/default").asInt());
    assertEquals(100, parameters.get("query:limit").at("/schema/maximum").asInt());
    assertEquals(4096, parameters.get("query:cursor").at("/schema/maxLength").asInt());
    assertEquals(Set.of("200", "400", "401", "403", "404", "429", "503"), propertyNames(route.operation().path("responses")));
    assertEquals(1, route.operation().at("/responses/429/headers/Retry-After/schema/minimum").asInt());
    assertTrue(route.operation().at("/responses/503/description").asString().contains("not an unknown command outcome"));
  }

  @Test
  void cookieSecurityAndUnsafeHeadersCannotBeOmittedOrReplacedByOperationIds() {
    var scheme = document.at("/components/securitySchemes/browserSession");
    assertEquals("apiKey", scheme.path("type").asString());
    assertEquals("cookie", scheme.path("in").asString());
    assertEquals("__Host-pos-session", scheme.path("name").asString());
    for (var route : routes()) {
      var security = route.operation().has("security")
          ? route.operation().path("security") : document.path("security");
      assertEquals(1, security.size(), route.path());
      assertEquals(Set.of("browserSession"), propertyNames(security.get(0)));
      assertTrue(security.get(0).path("browserSession").isArray());
      assertEquals(0, security.get(0).path("browserSession").size());

      var parameters = parameters(route);
      var expected = new HashSet<String>();
      if (!route.method().equals("get")) {
        expected.addAll(Set.of("header:Origin", "header:X-CSRF-Token"));
        if (!route.operation().path("operationId").asString().equals("validateBarcode")) {
          expected.add("header:Idempotency-Key");
        }
      }
      if (route.method().equals("patch") || route.method().equals("put")
          || route.operation().path("operationId").asString().equals("createVariant")) {
        expected.add("header:If-Match");
      }
      var headers = parameters.keySet().stream().filter(key -> key.startsWith("header:"))
          .collect(Collectors.toSet());
      assertEquals(expected, headers, route.path());
      expected.forEach(key -> assertTrue(parameters.get(key).path("required").asBoolean(), key));
      assertFalse(parameters.containsKey("header:Operation-Id"));

      var expectedPaths = new HashSet<String>();
      for (var name : List.of("id", "unitId")) {
        if (route.path().contains("{" + name + "}")) {
          expectedPaths.add("path:" + name);
          var id = parameters.get("path:" + name);
          assertTrue(id.path("required").asBoolean());
          assertEquals(schema("Uuid"), resolve(id.path("schema")));
          assertEquals("uuid", resolve(id.path("schema")).path("format").asString());
        }
      }
      assertEquals(expectedPaths, parameters.keySet().stream().filter(key -> key.startsWith("path:"))
          .collect(Collectors.toSet()), route.path());
    }
    var key = resolve(document.at("/components/parameters/IdempotencyKey/schema"));
    assertEquals("uuid", key.path("format").asString());
    var pattern = document.at("/components/parameters/IfMatch/schema/pattern").asString();
    for (var valid : List.of("\"0\"", "\"001\"", "\"9223372036854775807\"")) {
      assertTrue(valid.matches(pattern), valid);
    }
    for (var invalid : List.of("0", "*", "W/\"0\"", "\"-1\"", "\"+1\"", " \"0\"", "\"1\",\"2\"")) {
      assertFalse(invalid.matches(pattern), invalid);
    }
  }

  @Test
  void documentsOnlySupportedQueryParametersAndTheirBounds() {
    for (var route : routes()) {
      Set<String> expected = Set.of();
      if (route.operation().path("operationId").asString().equals("previewConversion")) {
        expected = Set.of("query:quantity");
      } else if (route.operation().path("operationId").asString().equals("previewUnitConversion")) {
        expected = Set.of("query:fromUnitId", "query:toUnitId", "query:quantity");
      } else if (route.method().equals("get") && route.path().endsWith("/history")) {
        expected = Set.of("query:limit", "query:cursor");
      } else if (route.operation().path("operationId").asString().equals("products")) {
        expected = Set.of("query:q", "query:context", "query:status", "query:categoryId", "query:manufacturerId",
            "query:brandId", "query:limit", "query:cursor");
      } else if (route.method().equals("get") && !route.path().contains("{id}")) {
        expected = route.path().endsWith("/categories")
            ? Set.of("query:q", "query:active", "query:parentId", "query:limit", "query:cursor")
            : Set.of("query:q", "query:active", "query:limit", "query:cursor");
      }
      var queries = parameters(route).entrySet().stream()
          .filter(entry -> entry.getKey().startsWith("query:"))
          .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));
      assertEquals(expected, queries.keySet(), route.path());
      queries.values().forEach(query -> assertEquals(
          Set.of("previewConversion", "previewUnitConversion").contains(route.operation().path("operationId").asString()),
          query.path("required").asBoolean(), route.path()));
    }
    var limit = document.at("/components/parameters/Limit/schema");
    assertEquals(50, limit.path("default").asInt());
    assertEquals(1, limit.path("minimum").asInt());
    assertEquals(200, limit.path("maximum").asInt());
    assertEquals(128, document.at("/components/parameters/Q/schema/maxLength").asInt());
    assertEquals("boolean", document.at("/components/parameters/Active/schema/type").asString());
    assertEquals(1600, document.at("/components/parameters/Cursor/schema/maxLength").asInt());
    var cursor = document.at("/components/parameters/Cursor/description").asString();
    for (var binding : List.of("tenant", "user", "epoch", "resource", "filters", "limit", "high-water",
        "30 minutes", "restart", "INVALID_CURSOR", "not an MVCC snapshot")) {
      assertTrue(cursor.contains(binding), binding);
    }
  }

  @Test
  void inputSchemasMatchRecordsAndPreserveReplacementAndPrimitiveDefaultRules() {
    recordSchema("ManufacturerInput", ManufacturerInput.class, Set.of("code", "legalName", "displayName"));
    recordSchema("BrandInput", BrandInput.class, Set.of("name"));
    recordSchema("CategoryInput", CategoryInput.class, Set.of("name"));
    recordSchema("CategoryReplacement", CategoryInput.class, Set.of("name", "reason"));
    recordSchema("UnitInput", UnitInput.class, Set.of("code", "dimension"));
    recordSchema("ProductInput", ProductInput.class, Set.of("sku", "names", "categoryId", "type"));
    recordSchema("ProductMetadata", ProductMetadata.class, Set.of("names", "categoryId", "reason"));
    recordSchema("VariantInput", VariantInput.class, Set.of("sku", "attributes", "baseUnitId"));
    recordSchema("VariantUnitInput", VariantUnitInput.class,
        Set.of("baseFactor", "saleAllowed", "purchaseAllowed", "wholePackOnly", "reason"));
    assertEquals(Set.of("sku", "attributes", "baseUnitId"), recordFields(VariantInput.class));
    assertEquals("null", schema("CategoryInput").at("/properties/reason/type").asString());
    assertFalse(schema("ManufacturerInput").at("/properties/active/default").asBoolean());
    assertEquals(0, schema("UnitInput").at("/properties/precision/default").asInt());
    assertFalse(schema("UnitInput").at("/properties/fractionalAllowed/default").asBoolean());
    assertEquals(6, schema("UnitInput").at("/properties/precision/maximum").asInt());
    assertEquals(0, schema("UnitInput").at("/properties/precision/minimum").asInt());
    for (var name : List.of("CategoryInput", "CategoryReplacement")) {
      assertNullableUuid(schema(name).at("/properties/parentId"));
    }
    for (var name : List.of("ProductInput", "ProductMetadata")) {
      assertNullableUuid(schema(name).at("/properties/manufacturerId"));
      assertNullableUuid(schema(name).at("/properties/brandId"));
      assertFalse(schema(name).path("properties").has("status"));
      assertFalse(schema(name).path("properties").has("variants"));
      assertFalse(schema(name).path("properties").has("inventoryPolicy"));
    }
    assertFalse(schema("ProductInput").path("properties").has("reason"));
    assertFalse(schema("ProductMetadata").path("properties").has("sku"));
    assertFalse(schema("ProductMetadata").path("properties").has("type"));
    assertEquals(enumNames(ProductType.values()), textValues(schema("ProductType").path("enum")));
    assertEquals(enumNames(Dimension.values()), textValues(schema("Dimension").path("enum")));

    var names = schema("ProductNames");
    assertEquals(Set.of("en", "ur"), propertyNames(names.path("properties")));
    assertEquals(1, names.path("minProperties").asInt());
    assertEquals(2, names.path("maxProperties").asInt());
    assertFalse(names.path("additionalProperties").asBoolean());
    for (var language : List.of("en", "ur")) {
      var name = resolve(names.path("properties").path(language));
      assertEquals(1, name.path("minLength").asInt());
      assertEquals(200, name.path("maxLength").asInt());
    }
  }

  @Test
  void variantIdentityRequiresSeparateSkuActiveUnitAndClosedOptionalAttributes() {
    var input = schema("VariantInput");
    assertEquals(schema("Identity"), resolve(input.at("/properties/sku")));
    assertEquals(schema("Uuid"), resolve(input.at("/properties/baseUnitId")));
    assertEquals(schema("VariantAttributes"), resolve(input.at("/properties/attributes")));
    for (var field : List.of("sku", "attributes", "baseUnitId")) {
      assertFalse(input.path("properties").path(field).has("default"), field);
      assertFalse(resolve(input.path("properties").path(field)).has("default"), field);
    }
    for (var field : List.of("trackInventory", "tracking", "inventoryPolicy", "saleEnabled",
        "purchaseEnabled", "conversions", "prices", "active", "status", "reason")) {
      assertFalse(input.path("properties").has(field), field);
    }
    var attributes = schema("VariantAttributes");
    assertEquals("object", attributes.path("type").asString());
    assertTrue(attributes.has("additionalProperties"));
    assertFalse(attributes.path("additionalProperties").asBoolean());
    assertEquals(Set.of("size", "color", "material", "model", "capacity"),
        propertyNames(attributes.path("properties")));
    assertEquals(0, attributes.path("minProperties").asInt());
    assertEquals(5, attributes.path("maxProperties").asInt());
    assertEquals(0, attributes.path("required").size());
    assertFalse(attributes.has("default"));
    for (var property : attributes.path("properties").properties()) {
      var value = resolve(property.getValue());
      assertEquals(schema("VariantAttributeValue"), value);
      assertEquals("string", value.path("type").asString());
      assertEquals(1, value.path("minLength").asInt());
      assertEquals(100, value.path("maxLength").asInt());
      assertFalse(value.has("default"));
    }
    for (var rule : List.of("nonnull", "case-sensitive", "{}", "SHA-256", "Locale.ROOT", "NFC",
        "VARIANT_COMBINATION_CONFLICT", "INVALID_VARIANT_ATTRIBUTES")) {
      assertTrue(attributes.path("description").asString().contains(rule), rule);
    }
    for (var rule : List.of("nonblank", "UTF-16", "Unicode whitespace", "Display case")) {
      assertTrue(schema("VariantAttributeValue").path("description").asString().contains(rule), rule);
    }
    assertTrue(input.at("/properties/sku/description").asString().contains("Cannot alias the parent product SKU"));
    assertTrue(input.at("/properties/baseUnitId/description").asString().contains("INACTIVE_BASE_UNIT"));
  }

  @Test
  void mappingInputRequiresExplicitBooleansAndExactDecimalStringsWithoutDefaults() {
    var input = schema("VariantUnitInput");
    assertEquals("object", input.path("type").asString());
    assertEquals(Set.of("baseFactor", "saleAllowed", "purchaseAllowed", "wholePackOnly", "reason"),
        recordFields(VariantUnitInput.class));
    var types = Arrays.stream(VariantUnitInput.class.getRecordComponents())
        .collect(Collectors.toMap(component -> component.getName(), component -> component.getType()));
    assertEquals(Map.of("baseFactor", String.class, "saleAllowed", Boolean.class,
        "purchaseAllowed", Boolean.class, "wholePackOnly", Boolean.class, "reason", String.class), types);
    for (var property : input.path("properties").properties()) {
      assertFalse(property.getValue().has("default"), property.getKey());
      assertFalse(resolve(property.getValue()).has("default"), property.getKey());
    }
    for (var field : List.of("saleAllowed", "purchaseAllowed", "wholePackOnly")) {
      assertEquals("boolean", input.path("properties").path(field).path("type").asString(), field);
      assertFalse(input.path("properties").path(field).has("const"), field);
    }
    assertEquals(schema("Reason"), resolve(input.at("/properties/reason")));
    assertEquals("string", schema("Reason").path("type").asString());
    assertEquals(1, schema("Reason").path("minLength").asInt());
    assertEquals(500, schema("Reason").path("maxLength").asInt());
    assertTrue(schema("Reason").path("description").asString().contains("NFC"));
    assertTrue(schema("Reason").path("description").asString().contains("Unicode whitespace trimmed"));
    var factor = resolve(input.at("/properties/baseFactor"));
    assertEquals(schema("BaseFactorInput"), factor);
    assertEquals("string", factor.path("type").asString());
    assertEquals(1, factor.path("minLength").asInt());
    assertEquals(25, factor.path("maxLength").asInt());
    assertEquals("^[0-9]{1,16}(\\.[0-9]{1,8})?$", factor.path("pattern").asString());
    assertEquals("^0+(\\.0+)?$", factor.at("/not/pattern").asString());
    for (var zero : List.of("0", "00", "0.00000000", "000.00")) {
      assertTrue(zero.matches(factor.at("/not/pattern").asString()), zero);
    }
    for (var valid : List.of("1", "6.00", "0006.00000000", "0.00000001", "9999999999999999.99999999")) {
      assertTrue(valid.matches(factor.path("pattern").asString()), valid);
      assertFalse(valid.matches(factor.at("/not/pattern").asString()), valid);
    }
    for (var invalid : List.of("", " 6", "6 ", "+6", "-6", "6e0", ".6", "6.",
        "1.000000000", "10000000000000000", "６", "1\n")) {
      assertFalse(invalid.matches(factor.path("pattern").asString()), invalid);
    }
    for (var rule : List.of("strictly positive", "NUMERIC(24,8)", "numeric JSON", "6.00", "6")) {
      assertTrue(factor.path("description").asString().contains(rule), rule);
    }
    var quantity = resolve(document.at("/components/parameters/Quantity/schema"));
    assertEquals(schema("ConversionQuantityInput"), quantity);
    assertEquals("string", quantity.path("type").asString());
    assertEquals(1, quantity.path("minLength").asInt());
    assertEquals(21, quantity.path("maxLength").asInt());
    assertFalse(quantity.has("default"));
    assertEquals("^[0-9]{1,14}(\\.[0-9]{1,6})?$", quantity.path("pattern").asString());
    for (var valid : List.of("0", "0.000000", "2.00", "0.000001", "99999999999999.999999")) {
      assertTrue(valid.matches(quantity.path("pattern").asString()), valid);
    }
    for (var invalid : List.of("", " 2", "2 ", "+2", "-2", "2e0", ".2", "2.",
        "1.0000001", "100000000000000", "２", "2\n")) {
      assertFalse(invalid.matches(quantity.path("pattern").asString()), invalid);
    }
    var query = document.at("/components/parameters/Quantity/description").asString();
    for (var rule : List.of("Exactly one", "400 INVALID_QUERY", "422 INVALID_CONVERSION", "zero", "without rounding")) {
      assertTrue(query.contains(rule), rule);
    }
  }

  @Test
  void mappingAndPreviewProjectionsAreClosedWithSeparateParentAndMappingRevisions() {
    var fields = Map.of("VariantUnit", Set.of("id", "variantId", "unitId", "baseFactor", "saleAllowed",
            "purchaseAllowed", "wholePackOnly", "historicalUsed", "version"),
        "VariantUnits", Set.of("variantId", "productId", "version", "items"),
        "ConversionPreview", Set.of("variantId", "productId", "version", "mappingId", "mappingVersion",
            "unitId", "baseUnitId", "quantity", "baseFactor", "baseQuantity"));
    for (var entry : Map.of("VariantUnit", VariantUnit.class, "VariantUnits", VariantUnits.class,
        "ConversionPreview", ConversionPreview.class).entrySet()) {
      recordSchema(entry.getKey(), entry.getValue(), fields.get(entry.getKey()));
      assertEquals(fields.get(entry.getKey()), recordFields(entry.getValue()));
      assertEquals("object", schema(entry.getKey()).path("type").asString());
      for (var component : entry.getValue().getRecordComponents()) {
        var expectedType = switch (component.getName()) {
          case "version", "mappingVersion" -> long.class;
          case "saleAllowed", "purchaseAllowed", "wholePackOnly", "historicalUsed" -> boolean.class;
          case "baseFactor", "quantity", "baseQuantity" -> String.class;
          case "items" -> List.class;
          default -> UUID.class;
        };
        assertEquals(expectedType, component.getType(), component.getName());
      }
      for (var property : schema(entry.getKey()).path("properties").properties()) {
        var name = property.getKey();
        if (name.equals("id") || name.endsWith("Id")) {
          assertEquals(schema("Uuid"), resolve(property.getValue()), name);
        } else if (name.equals("version") || name.equals("mappingVersion")) {
          assertEquals(schema("Version"), resolve(property.getValue()), name);
          assertFalse(property.getValue().has("const"), name);
        }
      }
    }
    for (var field : List.of("saleAllowed", "purchaseAllowed", "wholePackOnly", "historicalUsed")) {
      var property = schema("VariantUnit").path("properties").path(field);
      assertEquals("boolean", property.path("type").asString(), field);
      assertFalse(property.has("const"), field);
    }
    assertEquals(50, schema("VariantUnits").at("/properties/items/maxItems").asInt());
    assertEquals(schema("VariantUnit"), resolve(schema("VariantUnits").at("/properties/items/items")));
    assertEquals(schema("CanonicalBaseFactor"), resolve(schema("VariantUnit").at("/properties/baseFactor")));
    assertEquals(schema("CanonicalBaseFactor"), resolve(schema("ConversionPreview").at("/properties/baseFactor")));
    for (var field : List.of("quantity", "baseQuantity")) {
      assertEquals(schema("CanonicalQuantity"), resolve(schema("ConversionPreview").path("properties").path(field)));
    }
    for (var name : List.of("CanonicalBaseFactor", "CanonicalQuantity")) {
      var decimal = schema(name);
      assertEquals("string", decimal.path("type").asString());
      assertEquals("0", decimal.at("/not/const").asString());
      for (var valid : List.of("1", "6", "0.01", "12.3456")) {
        assertTrue(valid.matches(decimal.path("pattern").asString()), valid);
      }
      for (var invalid : List.of("6.00", "06", "1e1", "+1", " 1", ".1", "1.", "-1")) {
        assertFalse(invalid.matches(decimal.path("pattern").asString()), invalid);
      }
    }
    assertTrue(schema("VariantUnits").at("/properties/version/description").asString().contains("Parent product revision"));
    assertTrue(schema("ConversionPreview").at("/properties/version/description").asString().contains("Parent product revision"));
    assertTrue(schema("VariantUnit").at("/properties/version/description").asString().contains("Mapping revision"));
    assertTrue(schema("ConversionPreview").at("/properties/mappingVersion/description").asString().contains("Mapping revision"));
  }

  @Test
  void mappingRoutesPreserveParentEtagsPermissionsReplayAndExactErrorContracts() {
    for (var route : routes().stream().filter(route -> route.path().contains("/variants/{id}/units")).toList()) {
      var operation = route.operation().path("operationId").asString();
      var expected = switch (operation) {
        case "variantUnits" -> Set.of("200", "400", "401", "403", "404", "409", "503");
        case "setVariantUnit" -> Set.of("200", "400", "401", "403", "404", "409", "412", "422", "428", "503");
        case "previewConversion" -> Set.of("200", "400", "401", "403", "404", "409", "422", "503");
        default -> throw new AssertionError(operation);
      };
      assertEquals(expected, propertyNames(route.operation().path("responses")), operation);
      var success = response(route, "200");
      assertEquals(Set.of("application/json"), propertyNames(success.path("content")), operation);
      assertEquals(Set.of("Cache-Control", "Vary", "ETag"), propertyNames(success.path("headers")), operation);
      for (var header : success.path("headers").properties()) {
        assertTrue(resolve(header.getValue()).path("required").asBoolean(), header.getKey());
      }
      assertEquals(schema("CatalogProblem"), resolve(response(route, "404").at("/content/application~1json/schema")));
      assertEquals("#/components/headers/ETag", success.at("/headers/ETag/$ref").asString());
      assertFalse(resolve(success.at("/headers/ETag")).path("schema").has("const"));
      var description = route.operation().path("description").asString();
      assertTrue(description.contains("parent product revision"), operation);
      if (operation.equals("setVariantUnit")) {
        assertEquals(Set.of("application/json"), propertyNames(route.operation().path("requestBody").path("content")));
        assertEquals(schema("VariantUnitInput"), resolve(route.operation().at("/requestBody/content/application~1json/schema")));
        for (var rule : List.of("catalog.manage", "catalog.units.manage", "initial execution", "receipt replay",
            "Both parent and variant must be DRAFT", "same-key replay", "original parent If-Match",
            "original 200 result and ETag after later changes", "variant and unit IDs", "6.00 and 6",
            "no Location", "Reload the collection", "unitMapping")) {
          assertTrue(description.contains(rule), rule);
        }
        for (var code : List.of("HISTORICAL_UNIT_IN_USE", "UNIT_MAPPING_LIMIT_REACHED",
            "INVALID_PRODUCT_STATE", "IDEMPOTENCY_PAYLOAD_MISMATCH")) {
          assertTrue(response(route, "409").path("description").asString().contains(code), code);
        }
        var result = success.path("description").asString();
        for (var rule : List.of("Always 200", "parent product UUID", "expected parent revision + 1", "DRAFT", "No Location")) {
          assertTrue(result.contains(rule), rule);
        }
      } else {
        assertTrue(description.contains("catalog.read"), operation);
        assertTrue(description.contains("verified browser tenant"), operation);
        assertTrue(description.contains("REPEATABLE READ"), operation);
        assertTrue(description.contains("unit-master state"), operation);
      }
      if (!operation.equals("variantUnits")) {
        var invalid = response(route, "422");
        assertEquals(Set.of("application/json"), propertyNames(invalid.path("content")));
        assertEquals(schema("CatalogProblem"), resolve(invalid.at("/content/application~1json/schema")));
        assertEquals("no-store", resolve(invalid.at("/headers/Cache-Control")).at("/schema/const").asString());
        assertEquals("Cookie", resolve(invalid.at("/headers/Vary")).at("/schema/const").asString());
        for (var code : List.of("INACTIVE_UNIT", "INVALID_CONVERSION", "EXCESS_QUANTITY_PRECISION", "QUANTITY_OUT_OF_RANGE")) {
          assertTrue(invalid.path("description").asString().contains(code), code);
        }
        if (operation.equals("setVariantUnit")) {
          assertTrue(invalid.path("description").asString().contains("INCOMPATIBLE_DIMENSION"));
        }
      }
      if (operation.equals("variantUnits")) {
        for (var rule : List.of("No query parameters", "at most 50", "unitId ascending", "never truncated", "no implicit base mapping")) {
          assertTrue(description.contains(rule), rule);
        }
      } else if (operation.equals("previewConversion")) {
        for (var rule : List.of("exactly one required quantity", "no others or duplicates", "400 INVALID_QUERY",
            "zero gives 422 INVALID_CONVERSION", "without rounding", "Writes no audit, history, outbox or receipts")) {
          assertTrue(description.contains(rule), rule);
        }
      }
    }
    var match = document.at("/components/parameters/IfMatch/description").asString();
    assertTrue(match.contains("PUT /api/v1/catalog/variants/{id}/units/{unitId}"));
    assertTrue(match.contains("parent product version"));
  }

  @Test
  void mappingHistoryKeepsSingleBeforeAndAfterProjectionsInsteadOfGrowingArrays() {
    var constraint = schema("Change").at("/allOf/0");
    assertEquals("unitMapping", constraint.at("/if/properties/field/const").asString());
    var before = constraint.at("/then/properties/before/oneOf");
    assertEquals(2, before.size());
    assertEquals(schema("VariantUnit"), resolve(before.get(0)));
    assertEquals("null", before.get(1).path("type").asString());
    assertEquals(schema("VariantUnit"), resolve(constraint.at("/then/properties/after")));
    assertTrue(schema("HistoryEntry").at("/properties/safeReason/description").asString().contains("normalized caller reason"));
    var history = document.at("/paths/~1api~1v1~1catalog~1products~1{id}~1history/get/description").asString();
    for (var rule : List.of("exactly version and unitMapping", "previous VariantUnit projection", "after the new projection",
        "caller-supplied normalized safeReason", "never captures arrays", "no variant history route")) {
      assertTrue(history.contains(rule), rule);
    }
  }

  @Test
  void trackingSchemasMatchClosedRecordsWithExplicitTypesNullablePolicyAndBoundedDays() {
    recordSchema("VariantTrackingInput", VariantTrackingInput.class,
        Set.of("baseKind", "trackingMode", "expiryRequired", "minimumRemainingDays", "nearExpiryDays", "variableWeight", "reason"));
    recordSchema("TrackingSettings", TrackingSettings.class, recordFields(TrackingSettings.class));
    recordSchema("VariantTracking", VariantTracking.class, recordFields(VariantTracking.class));
    assertEquals(enumNames(BaseKind.values()), textValues(schema("BaseKind").path("enum")));
    assertEquals(enumNames(TrackingMode.values()), textValues(schema("TrackingMode").path("enum")));
    assertEquals("string", schema("BaseKind").path("type").asString());
    assertEquals("string", schema("TrackingMode").path("type").asString());
    for (var name : List.of("VariantTrackingInput", "TrackingSettings")) {
      var properties = schema(name).path("properties");
      assertEquals(schema("BaseKind"), resolve(properties.path("baseKind")));
      assertEquals(schema("TrackingMode"), resolve(properties.path("trackingMode")));
      for (var field : List.of("expiryRequired", "variableWeight")) {
        assertEquals("boolean", properties.path(field).path("type").asString());
      }
      for (var field : List.of("minimumRemainingDays", "nearExpiryDays")) {
        var days = resolve(properties.path(field));
        assertEquals("integer", days.path("type").asString());
        assertEquals(0, days.path("minimum").asInt());
        assertEquals(Integer.MAX_VALUE, days.path("maximum").asInt());
        assertTrue(days.path("description").asString().contains("Strict JSON integer token"));
      }
      var shelf = resolve(properties.path("shelfLifeDays"));
      assertEquals(Set.of("integer", "null"), textValues(shelf.path("type")));
      assertEquals(1, shelf.path("minimum").asInt());
      assertEquals(Integer.MAX_VALUE, shelf.path("maximum").asInt());
      for (var property : properties.properties()) {
        assertFalse(property.getValue().has("default"));
        assertFalse(resolve(property.getValue()).has("default"));
      }
    }
    assertEquals(schema("Reason"), resolve(schema("VariantTrackingInput").at("/properties/reason")));
    var policy = schema("VariantTracking").at("/properties/policy/oneOf");
    assertEquals(2, policy.size()); assertEquals(schema("TrackingSettings"), resolve(policy.get(0)));
    assertEquals("null", policy.get(1).path("type").asString());
    assertEquals(schema("Version"), resolve(schema("VariantTracking").at("/properties/version")));
    assertEquals(schema("Version"), resolve(schema("TrackingSettings").at("/properties/version")));
    assertFalse(schema("TrackingSettings").at("/properties/version").has("const"));
    assertEquals("boolean", schema("TrackingSettings").at("/properties/historicalUsed/type").asString());
    assertEquals(BaseKind.class, VariantTrackingInput.class.getRecordComponents()[0].getType());
    assertEquals(TrackingMode.class, VariantTrackingInput.class.getRecordComponents()[1].getType());
    for (var field : List.of("shelfLifeDays", "minimumRemainingDays", "nearExpiryDays")) {
      assertEquals(Integer.class, Arrays.stream(VariantTrackingInput.class.getRecordComponents())
          .filter(component -> component.getName().equals(field)).findFirst().orElseThrow().getType());
    }
  }

  @Test
  void trackingRoutesUseParentRevisionsLivePermissionsAndBoundedHistory() {
    var path = document.path("paths").path("/api/v1/catalog/variants/{id}/tracking-policy");
    var read = path.path("get"); var write = path.path("put");
    for (var rule : List.of("catalog.read", "No query parameters", "REPEATABLE READ", "policy is null", "parent product revision")) {
      assertTrue(read.path("description").asString().contains(rule), rule);
    }
    assertEquals(Set.of("200", "400", "401", "403", "404", "409", "503"), propertyNames(read.path("responses")));
    assertEquals(Set.of("200", "400", "401", "403", "404", "409", "412", "422", "428", "503"), propertyNames(write.path("responses")));
    assertEquals(schema("VariantTrackingInput"), resolve(write.at("/requestBody/content/application~1json/schema")));
    for (var rule : List.of("catalog.manage", "catalog.units.manage is not required", "parent product revision", "DRAFT",
        "COUNT", "PIECE", "PACK", "Serial mappings", "integer factors", "even when disabled", "TRACKING_MIGRATION_REQUIRED",
        "version 0", "preserve ID", "same-key replay", "exactly version and trackingPolicy", "no Location")) {
      assertTrue(write.path("description").asString().contains(rule), rule);
    }
    var conflict = resolve(write.at("/responses/409"));
    for (var code : List.of("TRACKING_MIGRATION_REQUIRED", "INVALID_PRODUCT_STATE", "IDEMPOTENCY_PAYLOAD_MISMATCH")) {
      assertTrue(conflict.path("description").asString().contains(code), code);
    }
    var invalid = resolve(write.at("/responses/422"));
    for (var code : List.of("INVALID_TRACKING_POLICY", "INACTIVE_UNIT", "INCOMPATIBLE_DIMENSION")) {
      assertTrue(invalid.path("description").asString().contains(code), code);
    }
    var history = schema("Change").at("/allOf/1");
    assertEquals("trackingPolicy", history.at("/if/properties/field/const").asString());
    assertEquals(schema("TrackingSettings"), resolve(history.at("/then/properties/before/oneOf/0")));
    assertEquals("null", history.at("/then/properties/before/oneOf/1/type").asString());
    assertEquals(schema("TrackingSettings"), resolve(history.at("/then/properties/after")));
    assertTrue(document.at("/components/parameters/IfMatch/description").asString().contains("tracking-policy"));
    assertTrue(document.at("/paths/~1api~1v1~1catalog~1products~1{id}~1history/get/description").asString().contains("trackingPolicy"));
  }

  @Test
  void outputSchemasUseActualPageHistoryAndProjectionFields() {
    for (var entry : Map.ofEntries(Map.entry("Master", Master.class), Map.entry("Product", Product.class),
        Map.entry("ProductDiscoveryItem", ProductDiscoveryItem.class),
        Map.entry("ProductDiscoveryPage", ProductDiscoveryPage.class), Map.entry("MutationResult", MutationResult.class),
        Map.entry("MasterPage", Page.class), Map.entry("HistoryPage", Page.class),
        Map.entry("HistoryEntry", HistoryEntry.class), Map.entry("Change", Change.class),
        Map.entry("ActorRef", ActorRef.class), Map.entry("CatalogProblem", CatalogExceptionHandler.Problem.class),
        Map.entry("Variant", Variant.class)).entrySet()) {
      recordSchema(entry.getKey(), entry.getValue(), recordFields(entry.getValue()));
    }
    assertEquals(Set.of("legal", "display"), propertyNames(schema("ManufacturerNames").path("properties")));
    assertEquals(Set.of("en"), propertyNames(schema("EnglishNames").path("properties")));
    assertEquals(Set.of("READY", "DRAFT"), textValues(schema("MutationResult").at("/properties/status/enum")));
    assertEquals(Set.of("DRAFT", "ACTIVE", "INACTIVE", "DISCONTINUED"), textValues(schema("Product").at("/properties/status/enum")));
    assertEquals(Set.of("EXACT_PRODUCT_SKU", "EXACT_VARIANT_SKU", "EXACT_NAME", "EXACT_ALIAS", "ALIAS_PREFIX", "EXACT_PART_NUMBER", "PART_NUMBER_PREFIX", "NAME_PREFIX", "NAME_SUBSTRING",
        "NAME_FUZZY", "BROWSE"), textValues(schema("ProductDiscoveryItem").at("/properties/matchType/enum")));
    assertEquals("DRAFT", schema("ProductDiscoveryItem").at("/properties/status/const").asString());
    assertEquals(1, schema("ProductDiscoveryItem").at("/properties/variants/maxItems").asInt());
    assertEquals(100, schema("ProductDiscoveryPage").at("/properties/items/maxItems").asInt());
    assertEquals(200, schema("Product").at("/properties/variants/maxItems").asInt());
    assertEquals("#/components/schemas/Variant", schema("Product").at("/properties/variants/items/$ref").asString());
    assertEquals(schema("Variant"), resolve(schema("Product").at("/properties/variants/items")));
    assertEquals(Set.of("id", "productId", "sku", "attributes", "baseUnitId", "status", "version"),
        recordFields(Variant.class));
    assertEquals(Set.of("DRAFT", "ACTIVE", "INACTIVE", "DISCONTINUED"), textValues(schema("Variant").at("/properties/status/enum")));
    assertTrue(schema("Variant").at("/properties/version").has("const"));
    assertEquals(0, schema("Variant").at("/properties/version/const").asInt());
    for (var field : List.of("id", "productId", "baseUnitId")) {
      assertEquals(schema("Uuid"), resolve(schema("Variant").path("properties").path(field)));
    }
    assertEquals(schema("VariantAttributes"), resolve(schema("Variant").at("/properties/attributes")));
    assertEquals(Set.of("trackInventory"), propertyNames(schema("Product").at("/properties/inventoryPolicy/properties")));
    assertEquals("USER", schema("ActorRef").at("/properties/sourceType/const").asString());
    assertFalse(schema("ActorRef").at("/properties/readable/const").asBoolean());
    assertEquals(Set.of("CREATED", "UPDATED"), textValues(schema("HistoryEntry").at("/properties/action/enum")));
    for (var name : List.of("MasterPage", "HistoryPage")) {
      var page = schema(name);
      assertEquals("COMPLETE", page.at("/properties/completeness/const").asString());
      assertEquals("date-time", page.at("/properties/asOf/format").asString());
      assertEquals(Set.of("string", "null"), textValues(page.at("/properties/nextCursor/type")));
      assertEquals(200, page.at("/properties/items/maxItems").asInt());
      var item = resolve(page.at("/properties/items/items"));
      assertEquals(schema(name.equals("MasterPage") ? "Master" : "HistoryEntry"), item);
    }
  }

  @Test
  void successResponsesHaveTheCorrectBodiesCacheHeadersEtagsAndLocations() {
    for (var route : routes()) {
      var validation = route.operation().path("operationId").asString().equals("validateBarcode");
      var create = route.method().equals("post") && !validation;
      var update = route.method().equals("patch") || route.method().equals("put");
      var detail = route.method().equals("get") && route.path().endsWith("/{id}");
      var mappingRead = Set.of("variantUnits", "previewConversion", "previewUnitConversion", "variantTracking", "reviewVariantSetup")
          .contains(route.operation().path("operationId").asString());
      var response = response(route, create ? "201" : "200");
      var headers = response.path("headers");
      assertEquals("no-store", resolve(headers.path("Cache-Control")).at("/schema/const").asString());
      assertEquals("Cookie", resolve(headers.path("Vary")).at("/schema/const").asString());
      assertEquals(create || update || detail || mappingRead, headers.has("ETag"), route.path());
      assertEquals(create, headers.has("Location"), route.path());
      if (create || route.operation().path("operationId").asString().equals("variant")) {
        assertEquals("\"0\"", resolve(headers.path("ETag")).at("/schema/const").asString());
      }
      var body = resolve(response.at("/content/application~1json/schema"));
      if (create || update) {
        assertTrue(route.operation().path("requestBody").path("required").asBoolean());
        var input = resolve(route.operation().at("/requestBody/content/application~1json/schema"));
        assertTrue(input.has("additionalProperties"));
        assertFalse(input.path("additionalProperties").asBoolean());
        assertEquals(schema("MutationResult"), body);
      } else if (validation) {
        assertTrue(route.operation().path("requestBody").path("required").asBoolean());
        assertEquals(schema("BarcodeValidationInput"), resolve(route.operation().at("/requestBody/content/application~1json/schema")));
        assertEquals(schema("BarcodeValidationResult"), body);
      } else {
        assertFalse(route.operation().has("requestBody"));
        var expected = switch (route.operation().path("operationId").asString()) {
          case "variantUnits" -> "VariantUnits";
          case "previewConversion" -> "ConversionPreview";
          case "previewUnitConversion" -> "UnitConversionPreview";
          case "reviewVariantSetup" -> "VariantSetupReview";
          case "variantTracking" -> "VariantTracking";
          case "products" -> "ProductDiscoveryPage";
          default -> route.path().endsWith("/history") ? "HistoryPage"
              : detail ? (route.path().contains("/products/") ? "Product"
                  : route.path().contains("/variants/") ? "Variant" : "Master") : "MasterPage";
        };
        assertEquals(schema(expected), body);
      }
    }
    var location = document.at("/components/headers/Location/schema/pattern").asString();
    var id = "12345678-1234-1234-1234-123456789abc";
    for (var collection : List.of("manufacturers", "brands", "categories", "units", "products", "variants")) {
      assertTrue(("/api/v1/catalog/" + collection + "/" + id).matches(location), collection);
    }
    assertFalse(("/api/v1/catalog/products/" + id + "/variants").matches(location));
    assertFalse(("/api/v1/catalog/variants/" + id + "/history").matches(location));
  }

  @Test
  void errorResponsesDistinguishCatalogAndBrowserMediaTypesAndPreconditions() {
    assertEquals(Set.of("code", "message", "fieldErrors", "correlationId", "retryable"),
        propertyNames(schema("CatalogProblem").path("properties")));
    assertEquals(Set.of("type", "status", "code", "title", "correlationId", "fieldErrors"),
        propertyNames(schema("BrowserProblem").path("properties")));
    for (var route : routes()) {
      for (var status : List.of("400", "401", "403")) {
        var response = response(route, status);
        assertEquals("no-store", resolve(response.at("/headers/Cache-Control")).at("/schema/const").asString());
      }
      assertEquals(schema("CatalogProblem"), resolve(response(route, "400").at("/content/application~1json/schema")));
      assertEquals(Set.of("application/problem+json"), propertyNames(response(route, "401").path("content")));
      assertEquals(schema("BrowserProblem"), resolve(response(route, "401").at("/content/application~1problem+json/schema")));
      var forbidden = response(route, "403");
      assertEquals(Set.of("application/json", "application/problem+json"), propertyNames(forbidden.path("content")));
      assertEquals(schema("CatalogProblem"), resolve(forbidden.at("/content/application~1json/schema")));
      assertEquals(schema("BrowserProblem"), resolve(forbidden.at("/content/application~1problem+json/schema")));
      var unavailable = response(route, "503");
      assertEquals("no-store", resolve(unavailable.at("/headers/Cache-Control")).at("/schema/const").asString());
      if (route.operation().path("operationId").asString().equals("products")) {
        assertEquals(Set.of("application/json"), propertyNames(unavailable.path("content")));
        assertEquals(schema("CatalogProblem"), resolve(unavailable.at("/content/application~1json/schema")));
        assertTrue(unavailable.path("description").asString().contains("not an unknown command outcome"));
        assertTrue(textValues(schema("CatalogProblem").at("/allOf/0/if/properties/code/enum"))
            .contains("CATALOG_SEARCH_UNAVAILABLE"));
        assertFalse(route.operation().path("responses").has("409"));
        var throttled = response(route, "429");
        assertEquals("no-store", resolve(throttled.at("/headers/Cache-Control")).at("/schema/const").asString());
        assertEquals("integer", throttled.at("/headers/Retry-After/schema/type").asString());
        assertEquals(schema("CatalogProblem"), resolve(throttled.at("/content/application~1json/schema")));
      } else {
        assertEquals(Set.of("application/json", "application/problem+json"), propertyNames(unavailable.path("content")));
        assertEquals(schema("CatalogProblem"), resolve(unavailable.at("/content/application~1json/schema")));
        assertEquals(schema("BrowserProblem"), resolve(unavailable.at("/content/application~1problem+json/schema")));
        var conflict = response(route, "409");
        assertEquals(schema("BrowserProblem"), resolve(conflict.at("/content/application~1problem+json/schema")));
        if (route.method().equals("get") || route.operation().path("operationId").asString().equals("validateBarcode")) {
          assertEquals(Set.of("application/problem+json"), propertyNames(conflict.path("content")));
        } else {
          assertEquals(Set.of("application/json", "application/problem+json"), propertyNames(conflict.path("content")));
          assertEquals(schema("CatalogProblem"), resolve(conflict.at("/content/application~1json/schema")));
        }
      }
      var precondition = route.method().equals("patch") || route.method().equals("put")
          || route.operation().path("operationId").asString().equals("createVariant");
      assertEquals(precondition, route.operation().path("responses").has("412"));
      assertEquals(precondition, route.operation().path("responses").has("428"));
      if (precondition) {
        for (var status : List.of("412", "428")) {
          assertEquals(schema("CatalogProblem"), resolve(response(route, status).at("/content/application~1json/schema")));
          assertEquals("no-store", resolve(response(route, status).at("/headers/Cache-Control")).at("/schema/const").asString());
          assertEquals("Cookie", resolve(response(route, status).at("/headers/Vary")).at("/schema/const").asString());
        }
      }
      if (!route.method().equals("get")) {
        assertEquals(schema("CatalogProblem"), resolve(response(route, "422").at("/content/application~1json/schema")));
      }
    }
    var codes = textValues(schema("CatalogProblem").at("/properties/code/enum"));
    assertTrue(codes.containsAll(Set.of("INVALID_QUERY", "INVALID_REQUEST", "NOT_FOUND", "VERSION_CONFLICT",
        "PRECONDITION_REQUIRED", "INVALID_PRECONDITION", "IDEMPOTENCY_PAYLOAD_MISMATCH", "CATALOG_UNAVAILABLE",
        "CATALOG_SEARCH_UNAVAILABLE", "CATALOG_SEARCH_THROTTLED",
        "SKU_CONFLICT", "VARIANT_COMBINATION_CONFLICT", "VARIANT_LIMIT_REACHED", "INVALID_PRODUCT_STATE",
        "INVALID_VARIANT_ATTRIBUTES", "INACTIVE_BASE_UNIT", "INACTIVE_UNIT", "HISTORICAL_UNIT_IN_USE",
        "UNIT_MAPPING_LIMIT_REACHED", "INVALID_CONVERSION", "INCOMPATIBLE_DIMENSION",
        "EXCESS_QUANTITY_PRECISION", "QUANTITY_OUT_OF_RANGE", "INVALID_TRACKING_POLICY", "TRACKING_MIGRATION_REQUIRED")));
    var variantCreate = routes().stream()
        .filter(route -> route.operation().path("operationId").asString().equals("createVariant"))
        .findFirst().orElseThrow();
    assertEquals(schema("VariantInput"), resolve(variantCreate.operation().at("/requestBody/content/application~1json/schema")));
    assertEquals(schema("CatalogProblem"), resolve(response(variantCreate, "404").at("/content/application~1json/schema")));
    for (var code : List.of("SKU_CONFLICT", "VARIANT_COMBINATION_CONFLICT", "VARIANT_LIMIT_REACHED", "INVALID_PRODUCT_STATE")) {
      assertTrue(response(variantCreate, "409").path("description").asString().contains(code), code);
    }
    for (var code : List.of("INVALID_VARIANT_ATTRIBUTES", "INACTIVE_BASE_UNIT")) {
      assertTrue(response(variantCreate, "422").path("description").asString().contains(code), code);
    }
    assertEquals(0, schema("CatalogProblem").at("/properties/fieldErrors/maxItems").asInt());
    assertTrue(schema("CatalogProblem").at("/allOf/0/then/properties/retryable/const").asBoolean());
    assertFalse(schema("CatalogProblem").at("/allOf/0/else/properties/retryable/const").asBoolean());
  }

  private List<Route> routes() {
    var routes = new ArrayList<Route>();
    for (var path : document.path("paths").properties()) {
      for (var operation : path.getValue().properties()) {
        if (HTTP_METHODS.contains(operation.getKey())) {
          routes.add(new Route(path.getKey(), operation.getKey(), path.getValue(), operation.getValue()));
        }
      }
    }
    return routes;
  }

  private Map<String, JsonNode> parameters(Route route) {
    var parameters = new HashMap<String, JsonNode>();
    for (var owner : List.of(route.pathItem(), route.operation())) {
      for (var value : owner.path("parameters")) {
        var parameter = resolve(value);
        var key = parameter.path("in").asString() + ":" + parameter.path("name").asString();
        assertFalse(parameters.containsKey(key), key);
        parameters.put(key, parameter);
      }
    }
    return parameters;
  }

  private void collectReferences(JsonNode node, Set<String> references) {
    if (node.isObject()) {
      for (var property : node.properties()) {
        if (property.getKey().equals("$ref")) {
          references.add(property.getValue().asString());
        } else {
          collectReferences(property.getValue(), references);
        }
      }
    } else if (node.isArray()) {
      node.forEach(value -> collectReferences(value, references));
    }
  }

  private JsonNode resolve(JsonNode node) {
    var visited = new HashSet<String>();
    while (node.has("$ref")) {
      var reference = node.path("$ref").asString();
      assertTrue(reference.startsWith("#/components/"), reference);
      assertTrue(visited.add(reference), "Cyclic reference alias: " + reference);
      node = document.at(reference.substring(1));
    }
    assertTrue(node.isObject(), "Expected a resolved object: " + node);
    return node;
  }

  private JsonNode schema(String name) {
    return resolve(document.path("components").path("schemas").path(name));
  }

  private JsonNode response(Route route, String status) {
    return resolve(route.operation().path("responses").path(status));
  }

  private void recordSchema(String name, Class<?> record, Set<String> required) {
    var schema = schema(name);
    assertEquals(recordFields(record), propertyNames(schema.path("properties")), name);
    assertEquals(required, textValues(schema.path("required")), name);
    assertTrue(schema.has("additionalProperties"), name);
    assertFalse(schema.path("additionalProperties").asBoolean(), name);
  }

  private void assertNullableUuid(JsonNode node) {
    var choices = resolve(node).path("oneOf");
    assertEquals(2, choices.size());
    assertEquals(schema("Uuid"), resolve(choices.get(0)));
    assertEquals("null", choices.get(1).path("type").asString());
  }

  private Set<String> recordFields(Class<?> record) {
    return Arrays.stream(record.getRecordComponents()).map(component -> component.getName()).collect(Collectors.toSet());
  }

  private Set<String> enumNames(Enum<?>[] values) {
    return Arrays.stream(values).map(Enum::name).collect(Collectors.toSet());
  }

  private Set<String> propertyNames(JsonNode node) {
    assertTrue(node.isObject(), "Expected an object: " + node);
    return node.properties().stream().map(Map.Entry::getKey).collect(Collectors.toSet());
  }

  private Set<String> textValues(JsonNode node) {
    assertTrue(node.isArray(), "Expected an array: " + node);
    var values = new HashSet<String>();
    node.forEach(value -> assertTrue(values.add(value.asString()), "Duplicate array value: " + value));
    return values;
  }

  private record Route(String path, String method, JsonNode pathItem, JsonNode operation) {}
}
