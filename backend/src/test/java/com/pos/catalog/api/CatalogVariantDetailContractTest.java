package com.pos.catalog.api;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.catalog.application.CatalogModels.*;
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

class CatalogVariantDetailContractTest {
  @Test
  void installedDetailsRoutesMatchClosedDtosAndParentRevisionContract() throws Exception {
    var document = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()
        .readTree(Files.readString(Path.of("..", "docs", "design", "contracts", "catalog-variant-details.openapi.json")));
    var endpoints = new InstalledEndpointRegistry().endpoints().stream()
        .filter(endpoint -> endpoint.controller() == CatalogVariantDetailController.class).toList();
    assertEquals(2, endpoints.size());
    for (var endpoint : endpoints) {
      var operation = document.path("paths").path(endpoint.path()).path(endpoint.method().name().toLowerCase());
      assertEquals(endpoint.handlerMethod(), operation.path("operationId").asString());
      assertTrue(operation.at("/responses/200/headers").has("ETag"));
    }
    for (var entry : Map.of("VariantDetails", VariantDetails.class, "VariantDetailsInput", VariantDetailsInput.class,
        "VariantDetailSnapshot", VariantDetailSnapshot.class).entrySet()) {
      var schema = document.path("components").path("schemas").path(entry.getKey());
      assertFalse(schema.path("additionalProperties").asBoolean());
      assertEquals(Arrays.stream(entry.getValue().getRecordComponents()).map(component -> component.getName()).collect(Collectors.toSet()),
          schema.path("properties").properties().stream().map(property -> property.getKey()).collect(Collectors.toSet()));
    }
    var headers = new HashSet<String>();
    document.path("paths").path(endpoints.getFirst().path()).at("/put/parameters").forEach(parameter -> {
      if (parameter.path("in").asString().equals("header")) { assertTrue(parameter.path("required").asBoolean()); headers.add(parameter.path("name").asString()); }
    });
    assertEquals(Set.of("Origin", "X-CSRF-Token", "Idempotency-Key", "If-Match"), headers);
    assertEquals(2000, document.at("/components/schemas/VariantDetails/properties/storageNotes/maxLength").asInt());
  }
}
