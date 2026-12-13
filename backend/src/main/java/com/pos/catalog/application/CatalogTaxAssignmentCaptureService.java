package com.pos.catalog.application;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.application.CatalogLifecycleModels.*;
import com.pos.catalog.infrastructure.CatalogRepository;
import com.pos.access.application.ReadinessAccess;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.time.Instant;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.json.JsonMapper;

@Service
public class CatalogTaxAssignmentCaptureService implements TaxAssignmentCatalog {
  private final CatalogRepository catalog;private final CatalogReadinessCandidateReader candidates;private final JsonMapper json;
  public CatalogTaxAssignmentCaptureService(CatalogRepository catalog,CatalogReadinessCandidateReader candidates,JsonMapper json){this.catalog=catalog;this.candidates=candidates;this.json=json;}
  @Override
  @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
  public TaxAssignmentCatalog.Snapshot captureTaxAssignment(UUID id,Instant at) {
    var actor=ReadinessAccess.actor();
    try {
      var product = catalog.product(actor.businessId(),id);
      if (product.status().equals("DISCONTINUED")) throw new CatalogException("INVALID_PRODUCT_STATE",409);
      var candidate = candidates.read(actor.businessId(),product,product.version(),at);
      // Classification also depends on taxonomy owners whose revisions do not advance the product revision.
      var references = new java.util.TreeMap<UUID,Master>(java.util.Comparator.comparing(UUID::toString));
      var category = catalog.master(actor.businessId(),Kind.CATEGORY,product.categoryId());
      references.put(category.id(),category);
      for (var parent : category.pathIds()) references.put(parent,catalog.master(actor.businessId(),Kind.CATEGORY,parent));
      if (product.manufacturerId() != null) references.put(product.manufacturerId(),catalog.master(actor.businessId(),Kind.MANUFACTURER,product.manufacturerId()));
      if (product.brandId() != null) references.put(product.brandId(),catalog.master(actor.businessId(),Kind.BRAND,product.brandId()));
      var digest = LocalCommandExecutor.hashCanonicalPayload("catalog-tax-assignment-v1:" + json.writeValueAsString(CatalogReadinessCandidateReader.canonical(
          Map.of("catalogCandidate",candidate.configurationDigest(),"classificationReferences",json.convertValue(List.copyOf(references.values()),List.class)))));
      return new TaxAssignmentCatalog.Snapshot(id,product.version(),digest,
          candidate.prices().stream().map(PriceFact::taxInclusive).distinct().sorted().toList(),candidate.priceValidUntil());
    } catch (CatalogException e) { throw new com.pos.platform.api.SetupException(e.code(),e.status()); }
      catch (com.pos.catalog.domain.CatalogValidationException e) { throw new com.pos.platform.api.SetupException(e.code(),422); }
  }
}
