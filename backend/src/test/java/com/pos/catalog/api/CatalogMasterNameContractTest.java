package com.pos.catalog.api;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.catalog.application.CatalogModels.BrandNameInput;
import com.pos.catalog.application.CatalogModels.ManufacturerNamesInput;
import com.pos.catalog.application.CatalogModels.UnitNameInput;
import com.pos.platform.security.InstalledEndpointRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

class CatalogMasterNameContractTest {
  @Test
  void supplementalContractMatchesInstalledRoutesClosedDtosAndMasterPreconditions() throws Exception {
    var document = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()
        .readTree(Files.readString(Path.of("..", "docs", "design", "contracts", "catalog-master-names.openapi.json")));
    var endpoints = new InstalledEndpointRegistry().endpoints().stream()
        .filter(endpoint -> endpoint.controller() == CatalogMasterNameController.class).toList();
    assertEquals(3, endpoints.size()); assertEquals(3, document.path("paths").size());
    for (var endpoint : endpoints) {
      var operation = document.path("paths").path(endpoint.path()).path("patch");
      assertEquals(endpoint.handlerMethod(), operation.path("operationId").asString());
      var headers = new HashSet<String>();
      operation.path("parameters").forEach(parameter -> {
        assertTrue(parameter.path("required").asBoolean());
        if (parameter.path("in").asString().equals("header")) headers.add(parameter.path("name").asString());
      });
      assertEquals(Set.of("Origin", "X-CSRF-Token", "Idempotency-Key", "If-Match"), headers);
      assertTrue(operation.path("responses").has("412")); assertTrue(operation.path("responses").has("428"));
    }
    for (var entry : Map.of("ManufacturerNamesInput", ManufacturerNamesInput.class, "BrandNameInput", BrandNameInput.class,
        "UnitNameInput", UnitNameInput.class).entrySet()) {
      var schema = document.path("components").path("schemas").path(entry.getKey());
      assertFalse(schema.path("additionalProperties").asBoolean());
      var fields = Arrays.stream(entry.getValue().getRecordComponents()).map(component -> component.getName()).collect(Collectors.toSet());
      assertEquals(fields, schema.path("properties").properties().stream().map(property -> property.getKey()).collect(Collectors.toSet()));
      assertEquals(fields.size(), schema.path("required").size());
      schema.path("properties").properties().forEach(property -> {
        assertEquals("string", property.getValue().path("type").asString());
        assertEquals(property.getKey().equals("reason") ? 500 : 200, property.getValue().path("maxLength").asInt());
      });
    }
  }
}
