package com.pos.catalog.application;

import com.pos.access.application.ActiveBranchAccess;
import com.pos.catalog.application.CatalogModels.*;
import com.pos.catalog.infrastructure.CatalogRepository;
import com.pos.platform.api.SetupException;
import com.pos.platform.idempotency.LocalCommandExecutor;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
import tools.jackson.databind.json.JsonMapper;

/** Captures incomplete/tracked configurations too: classification must be possible before trading readiness. */
@Service
public class ComplianceClassificationCatalogService implements ComplianceClassificationCatalog {
  private final CatalogRepository repository;private final JsonMapper json;
  public ComplianceClassificationCatalogService(CatalogRepository repository,JsonMapper json){this.repository=repository;this.json=json;}
  @Override
  @Transactional(propagation=Propagation.MANDATORY)
  public Snapshot captureClassification(UUID id){
    var tenant=com.pos.access.application.ReadinessAccess.actor().businessId();
    try{
      var product=repository.product(tenant,id);
      if(product.status().equals("DISCONTINUED"))throw new SetupException("COMPLIANCE_PRODUCT_DISCONTINUED",409);
      var parent=map(product);parent.remove("status");parent.remove("version");parent.remove("variants");
      var refs=new TreeMap<String,Object>();var category=repository.master(tenant,Kind.CATEGORY,product.categoryId());put(refs,category);
      for(var ancestor:category.pathIds())put(refs,repository.master(tenant,Kind.CATEGORY,ancestor));
      if(product.manufacturerId()!=null)put(refs,repository.master(tenant,Kind.MANUFACTURER,product.manufacturerId()));
      if(product.brandId()!=null)put(refs,repository.master(tenant,Kind.BRAND,product.brandId()));
      var trackingByVariant=repository.classificationTracking(tenant,id).stream().collect(java.util.stream.Collectors.toMap(TrackingSettings::variantId,value->value));
      var mappingsByVariant=repository.classificationMappings(tenant,id).stream().collect(java.util.stream.Collectors.groupingBy(VariantUnit::variantId));
      var codesByVariant=repository.classificationCodes(tenant,id).stream().collect(java.util.stream.Collectors.groupingBy(DraftBarcode::variantId));
      if(mappingsByVariant.values().stream().anyMatch(rows->rows.size()>50)||codesByVariant.values().stream().anyMatch(rows->rows.size()>50))
        throw new org.springframework.dao.DataRetrievalFailureException("Classification per-variant bound exceeded");
      repository.classificationUnits(tenant,id).forEach(unit->put(refs,unit));
      var variants=new ArrayList<Object>();
      for(var variant:product.variants().stream().sorted(Comparator.comparing(v->v.id().toString())).toList()){
        var identity=map(variant);identity.remove("status");identity.remove("version");
        var tracking=trackingByVariant.get(variant.id());var trackingFacts=tracking==null?null:map(tracking);
        if(trackingFacts!=null)trackingFacts.remove("historicalUsed");
        var mappings=mappingsByVariant.getOrDefault(variant.id(),List.of()).stream().sorted(Comparator.comparing(m->m.unitId().toString())).map(value->{var facts=map(value);facts.remove("historicalUsed");return facts;}).toList();
        var codes=codesByVariant.getOrDefault(variant.id(),List.of()).stream().sorted(Comparator.comparing(DraftBarcode::canonicalGtin14)).map(value->{
          var facts=map(value);facts.remove("status");facts.put("retired",value.status().equals("RETIRED"));return facts;
        }).toList();
        var facts=new TreeMap<String,Object>();facts.put("identity",identity);facts.put("tracking",trackingFacts);facts.put("mappings",mappings);facts.put("codes",codes);variants.add(facts);
      }
      var digest=LocalCommandExecutor.hashCanonicalPayload("compliance-classification-catalog-v1:"+json.writeValueAsString(canonical(Map.of("product",parent,"variants",variants,"references",refs))));
      return new Snapshot(id,product.version(),digest);
    }catch(CatalogException e){throw new SetupException(e.code(),e.status());}
  }
  private void put(Map<String,Object> refs,Master master){refs.put(master.kind().name()+":"+master.id(),map(master));}
  @SuppressWarnings("unchecked") private Map<String,Object> map(Object value){return new TreeMap<>(json.convertValue(value,Map.class));}
  private static Object canonical(Object value){
    if(value instanceof Map<?,?> map){var result=new TreeMap<String,Object>();map.forEach((key,item)->result.put(key.toString(),canonical(item)));return result;}
    if(value instanceof List<?> list)return list.stream().map(ComplianceClassificationCatalogService::canonical).toList();return value;
  }
}
