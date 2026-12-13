package com.pos.catalog.application;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.application.CatalogLifecycleModels.*;
import com.pos.catalog.infrastructure.*;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.util.*;
import java.time.Instant;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/** Internal reader shared by activation, tax capture and candidate-bound issuance; never invokes readiness owners. */
@Service
public class CatalogReadinessCandidateReader {
  private final CatalogRepository catalog;private final CatalogLifecycleRepository repository;private final CatalogService configuration;private final JsonMapper json;
  public CatalogReadinessCandidateReader(CatalogRepository catalog,CatalogLifecycleRepository repository,CatalogService configuration,JsonMapper json){this.catalog=catalog;this.repository=repository;this.configuration=configuration;this.json=json;}
  public ActivationCandidate read(UUID tenant,Product product, long targetVersion, Instant at) {
    var variants = configuration.activationConfiguration(product);
    if (!repository.skuOwned(tenant,product.id())) throw new CatalogException("SKU_OWNERSHIP_REQUIRED",409);
    var prices = repository.priceFacts(tenant,product.id(),at);
    var priced = prices.stream().map(value -> CatalogLifecycleRepository.key(value.variantId(),value.unitId())).collect(java.util.stream.Collectors.toSet());
    if (priced.size() != prices.size()) throw new CatalogException("AMBIGUOUS_ACTIVE_PRICE",409);
    for (var variant : variants) for (var mapping : variant.saleUnits())
      if (!priced.contains(CatalogLifecycleRepository.key(variant.variant().id(),mapping.unitId()))) throw new CatalogException("ACTIVE_DEFAULT_PRICE_REQUIRED",409);
    return new ActivationCandidate(product,targetVersion,configurationDigest(product,variants,prices),at,
        prices.stream().map(PriceFact::validUntil).filter(java.util.Objects::nonNull).min(Instant::compareTo).orElse(null),
        variants,prices,"CATALOG_ACTIVATION_REVIEW_ONLY");
  }
  @SuppressWarnings("unchecked")
  private String configurationDigest(Product product, List<ConfiguredVariant> variants, List<PriceFact> prices) {
    var parent = new java.util.TreeMap<String,Object>(json.convertValue(product,Map.class));
    parent.remove("status"); parent.remove("version"); parent.remove("variants");
    var snapshots = new java.util.ArrayList<Map<String,Object>>();
    for (var configured : variants) {
      var snapshot = new java.util.TreeMap<String,Object>(json.convertValue(configured,Map.class));
      var identity = (Map<String,Object>)snapshot.get("variant"); identity.remove("status"); identity.remove("version");
      ((Map<String,Object>)snapshot.get("tracking")).remove("historicalUsed");
      for (var mapping : (List<Map<String,Object>>)snapshot.get("saleUnits")) mapping.remove("historicalUsed");
      var codes = configured.barcodes().stream().sorted(java.util.Comparator.comparing(DraftBarcode::canonicalGtin14)).map(value -> {
        var code = new java.util.TreeMap<String,Object>(json.convertValue(value,Map.class)); code.remove("status"); code.remove("id"); return code;
      }).toList();
      snapshot.put("barcodes",codes); snapshots.add(snapshot);
    }
    return LocalCommandExecutor.hashCanonicalPayload("catalog-readiness-config-v1:" + json.writeValueAsString(canonical(Map.of("product",parent,"variants",snapshots,"prices",prices))));
  }
  static Object canonical(Object value) {
    if (value instanceof Map<?,?> map) {
      var result = new java.util.TreeMap<String,Object>(); map.forEach((key,item) -> result.put(key.toString(),canonical(item))); return result;
    }
    if (value instanceof List<?> list) return list.stream().map(CatalogReadinessCandidateReader::canonical).toList();
    return value;
  }
}
