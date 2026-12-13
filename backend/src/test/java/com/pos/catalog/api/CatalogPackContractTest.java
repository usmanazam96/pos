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

class CatalogPackContractTest {
  @Test void installedGraphRoutesMatchClosedDtosBoundsAndParentPreconditions() throws Exception {
    var document=JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build().readTree(Files.readString(Path.of("..","docs","design","contracts","catalog-pack-hierarchy.openapi.json")));
    var endpoints=new InstalledEndpointRegistry().endpoints().stream().filter(endpoint->endpoint.controller()==CatalogPackController.class).toList();
    assertEquals(2,endpoints.size());
    for(var endpoint:endpoints) assertEquals(endpoint.handlerMethod(),document.path("paths").path(endpoint.path()).path(endpoint.method().name().toLowerCase()).path("operationId").asString());
    for(var entry:Map.of("PackEdge",PackEdge.class,"PackHierarchyInput",PackHierarchyInput.class,"PackUnit",PackUnit.class,"VariantPackHierarchy",VariantPackHierarchy.class).entrySet()) {
      var schema=document.path("components").path("schemas").path(entry.getKey());assertFalse(schema.path("additionalProperties").asBoolean());
      assertEquals(Arrays.stream(entry.getValue().getRecordComponents()).map(component->component.getName()).collect(Collectors.toSet()),schema.path("properties").properties().stream().map(property->property.getKey()).collect(Collectors.toSet()));
    }
    var headers=new HashSet<String>();
    document.path("paths").path(endpoints.getFirst().path()).at("/put/parameters").forEach(parameter->{if(parameter.path("in").asString().equals("header")){assertTrue(parameter.path("required").asBoolean());headers.add(parameter.path("name").asString());}});
    assertEquals(Set.of("Origin","X-CSRF-Token","Idempotency-Key","If-Match"),headers);
    assertEquals(50,document.at("/components/schemas/PackHierarchyInput/properties/edges/maxItems").asInt());
    assertEquals(51,document.at("/components/schemas/VariantPackHierarchy/properties/units/maxItems").asInt());
  }
}
