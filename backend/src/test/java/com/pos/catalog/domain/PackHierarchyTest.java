package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PackHierarchyTest {
  private final UUID tenant = UUID.randomUUID(), variant = UUID.randomUUID(), base = UUID.randomUUID(), pack = UUID.randomUUID(), carton = UUID.randomUUID();
  private ConversionPolicy.UnitMapping node(UUID id, String factor) {
    return new ConversionPolicy.UnitMapping(tenant, variant, id, 0, id, base, new UnitPrecision(0, false), new UnitPrecision(0, false), new BigDecimal(factor), true);
  }
  private PackHierarchy.Edge edge(UUID parent, UUID child, String count) { return new PackHierarchy.Edge(parent, child, new BigDecimal(count)); }
  private void failure(String code, Runnable action) { assertEquals(code, assertThrows(CatalogValidationException.class, action::run).code()); }
  @Test void acceptsExactCartonPackPieceAndRedundantConsistentPaths() {
    var units = Map.of(base, node(base,"1"), pack,node(pack,"6"),carton,node(carton,"72"));
    assertDoesNotThrow(() -> PackHierarchy.validate(List.of(edge(carton,pack,"12"),edge(pack,base,"6"),edge(carton,base,"72")),units));
  }
  @Test void rejectsAnExactFactorCycleAndSelfEdge() {
    var units=Map.of(base,node(base,"1"),pack,node(pack,"1"),carton,node(carton,"1"));
    failure("PACK_HIERARCHY_CYCLE", () -> PackHierarchy.validate(List.of(edge(base,pack,"1"),edge(pack,carton,"1"),edge(carton,base,"1")),units));
    failure("PACK_HIERARCHY_CYCLE", () -> PackHierarchy.validate(List.of(edge(base,base,"1")),units));
  }
  @Test void rejectsDuplicatesUnknownNodesAndInconsistentFactors() {
    var units=Map.of(base,node(base,"1"),pack,node(pack,"6")); var edge=edge(pack,base,"6");
    failure("DUPLICATE_PACK_EDGE", () -> PackHierarchy.validate(List.of(edge,edge),units));
    failure("INVALID_PACK_HIERARCHY", () -> PackHierarchy.validate(List.of(edge(carton,base,"6")),units));
    failure("INVALID_CONVERSION", () -> PackHierarchy.validate(List.of(edge(pack,base,"5")),units));
  }
  @Test void rejectsNonpositiveFractionalAndOversizeCountsAndScopeMismatches() {
    var units=Map.of(base,node(base,"1"),pack,node(pack,"6"));
    failure("INVALID_CONVERSION", () -> PackHierarchy.validate(List.of(edge(pack,base,"0")),units));
    failure("EXCESS_QUANTITY_PRECISION", () -> PackHierarchy.validate(List.of(edge(pack,base,"1.5")),units));
    failure("QUANTITY_OUT_OF_RANGE", () -> PackHierarchy.validate(List.of(edge(pack,base,"100000000000000")),units));
    var foreign = new ConversionPolicy.UnitMapping(UUID.randomUUID(),variant,pack,0,pack,base,new UnitPrecision(0,false),new UnitPrecision(0,false),new BigDecimal("6"),true);
    failure("INVALID_CONVERSION", () -> PackHierarchy.validate(List.of(edge(pack,base,"6")),Map.of(base,node(base,"1"),pack,foreign)));
  }
  @Test void boundsTheGraphAndAllowsExplicitClearing() {
    assertDoesNotThrow(() -> PackHierarchy.validate(List.of(),Map.of()));
    failure("INVALID_PACK_HIERARCHY", () -> PackHierarchy.validate(java.util.Collections.nCopies(51,edge(pack,base,"6")),Map.of()));
  }
}
