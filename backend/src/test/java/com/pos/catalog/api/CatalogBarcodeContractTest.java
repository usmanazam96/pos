package com.pos.catalog.api;

import static org.junit.jupiter.api.Assertions.*;

import com.pos.catalog.application.CatalogModels.RetireDraftBarcodeInput;
import com.pos.catalog.application.CatalogModels.DraftBarcodeLookup;
import com.pos.platform.security.InstalledEndpointRegistry;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

class CatalogBarcodeContractTest {
  @Test
  void lookupIsAClosedStatelessReadWithCsrfAndNoWritePreconditionOrReplayKey() throws Exception {
    var document = JsonMapper.builder().build().readTree(Files.readString(Path.of("..", "docs", "design", "contracts", "catalog-draft-barcodes.openapi.json")));
    var operation = document.path("paths").path("/api/v1/catalog/barcodes/lookup").path("post");
    var headers = new HashSet<String>();
    operation.path("parameters").forEach(parameter -> {
      assertEquals("header", parameter.path("in").asString());
      assertTrue(parameter.path("required").asBoolean());
      headers.add(parameter.path("name").asString());
    });
    assertEquals(Set.of("Origin", "X-CSRF-Token"), headers);
    assertFalse(operation.path("responses").path("200").path("headers").has("ETag"));
    var schema = document.at("/components/schemas/DraftBarcodeLookup");
    assertFalse(schema.path("additionalProperties").asBoolean());
    assertEquals(Arrays.stream(DraftBarcodeLookup.class.getRecordComponents()).map(component -> component.getName()).collect(Collectors.toSet()),
        schema.path("properties").properties().stream().map(entry -> entry.getKey()).collect(Collectors.toSet()));
  }
  @Test
  void supplementalContractDescribesEveryInstalledBarcodeRoute() throws Exception {
    var document = JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build()
        .readTree(Files.readString(Path.of("..", "docs", "design", "contracts", "catalog-draft-barcodes.openapi.json")));
    var endpoints = new InstalledEndpointRegistry().endpoints().stream()
        .filter(endpoint -> endpoint.controller() == CatalogBarcodeController.class).toList();
    assertEquals(5, endpoints.size());
    var described = new HashSet<String>();
    document.path("paths").properties().forEach(path -> path.getValue().properties().forEach(method -> {
      if (Set.of("get", "post").contains(method.getKey())) described.add(method.getKey() + " " + path.getKey());
    }));
    assertEquals(endpoints.stream().map(endpoint -> endpoint.method().name().toLowerCase() + " " + endpoint.path())
        .collect(Collectors.toSet()), described);
    for (var endpoint : endpoints) {
      var operation = document.path("paths").path(endpoint.path()).path(endpoint.method().name().toLowerCase());
      assertEquals(endpoint.handlerMethod(), operation.path("operationId").asString());
      assertTrue(operation.path("responses").has("200"));
    }
  }

  @Test
  void retirementHasClosedReasonInputReviewedPreconditionAndBothReadStates() throws Exception {
    var document = JsonMapper.builder().build().readTree(Files.readString(Path.of("..", "docs", "design", "contracts", "catalog-draft-barcodes.openapi.json")));
    var schema = document.at("/components/schemas/RetireDraftBarcodeInput");
    assertFalse(schema.path("additionalProperties").asBoolean());
    assertEquals(Arrays.stream(RetireDraftBarcodeInput.class.getRecordComponents()).map(component -> component.getName()).collect(Collectors.toSet()),
        schema.path("properties").properties().stream().map(entry -> entry.getKey()).collect(Collectors.toSet()));
    assertEquals("reason", schema.path("required").get(0).asString());
    var status = document.at("/components/schemas/DraftBarcode/properties/status/enum");
    var states = new HashSet<String>();
    status.forEach(value -> states.add(value.asString()));
    assertEquals(Set.of("DRAFT", "ACTIVE", "INACTIVE", "RETIRED"), states);
    var retire = document.path("paths").path("/api/v1/catalog/variants/{id}/barcodes/{barcodeId}/retire").path("post");
    var headers = new HashSet<String>();
    retire.path("parameters").forEach(parameter -> {
      if (parameter.path("in").asString().equals("header")) {
        assertTrue(parameter.path("required").asBoolean());
        headers.add(parameter.path("name").asString());
      }
    });
    assertEquals(Set.of("Origin", "X-CSRF-Token", "Idempotency-Key", "If-Match"), headers);
  }
}
