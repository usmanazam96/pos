package com.pos.catalog.api;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.platform.security.InstalledEndpointRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

class CatalogBrandContractTest {
  @Test
  void compatibleReadContractMatchesInstalledHandlerClosedFiltersAndBoundedPage() throws Exception {
    var document = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()
        .readTree(Files.readString(Path.of("..", "docs", "design", "contracts", "catalog-compatible-brands.openapi.json")));
    var endpoints = new InstalledEndpointRegistry().endpoints().stream()
        .filter(endpoint -> endpoint.controller() == CatalogBrandController.class).toList();
    assertEquals(1, endpoints.size()); assertEquals(1, document.path("paths").size());
    var endpoint = endpoints.getFirst();
    var operation = document.path("paths").path(endpoint.path()).path("get");
    assertEquals(endpoint.handlerMethod(), operation.path("operationId").asString());
    assertFalse(operation.has("requestBody"));
    assertEquals(Set.of("manufacturerId", "q", "active", "limit", "cursor"),
        operation.path("parameters").valueStream().map(parameter -> parameter.path("name").asString()).collect(Collectors.toSet()));
    operation.path("parameters").forEach(parameter -> {
      assertEquals("query", parameter.path("in").asString()); assertFalse(parameter.path("required").asBoolean());
      if (parameter.path("name").asString().equals("limit")) assertEquals(200, parameter.at("/schema/maximum").asInt());
    });
    assertTrue(operation.path("responses").path("200").path("$ref").asString().endsWith("/MasterPage"));
  }
}
