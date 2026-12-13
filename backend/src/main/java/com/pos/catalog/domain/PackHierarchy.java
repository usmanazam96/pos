package com.pos.catalog.domain;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Advisory unit relationships; direct base factors remain authoritative. */
public final class PackHierarchy {
  private PackHierarchy() {}
  public record Edge(UUID parent, UUID child, BigDecimal count) {}

  public static void validate(List<Edge> edges, Map<UUID, ConversionPolicy.UnitMapping> units) {
    if (edges == null || edges.size() > 50 || units == null) throw invalid();
    var pairs = new HashSet<List<UUID>>();
    var graph = new HashMap<UUID, Set<UUID>>();
    for (var edge : edges) {
      if (edge == null || edge.parent() == null || edge.child() == null || edge.count() == null) throw invalid();
      if (!pairs.add(List.of(edge.parent(), edge.child()))) throw new CatalogValidationException("DUPLICATE_PACK_EDGE");
      if (!units.containsKey(edge.parent()) || !units.containsKey(edge.child())) throw invalid();
      new UnitPrecision(0, false).requireQuantity(edge.count());
      graph.computeIfAbsent(edge.parent(), ignored -> new HashSet<>()).add(edge.child());
    }
    var visited = new HashSet<UUID>(); var visiting = new HashSet<UUID>();
    for (var node : graph.keySet()) visit(node, graph, visited, visiting);
    for (var edge : edges) ConversionPolicy.requirePackEdge(units.get(edge.parent()), units.get(edge.child()), edge.count());
  }

  private static void visit(UUID node, Map<UUID, Set<UUID>> graph, Set<UUID> visited, Set<UUID> visiting) {
    if (visited.contains(node)) return;
    if (!visiting.add(node)) throw new CatalogValidationException("PACK_HIERARCHY_CYCLE");
    for (var child : graph.getOrDefault(node, Set.of())) visit(child, graph, visited, visiting);
    visiting.remove(node); visited.add(node);
  }
  private static CatalogValidationException invalid() { return new CatalogValidationException("INVALID_PACK_HIERARCHY"); }
}
