package com.pos.catalog.application;
import com.pos.access.application.*;
import com.pos.catalog.infrastructure.CatalogRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class CatalogReceiptLabelsService implements CatalogReceiptLabels {
 private final CatalogRepository repository;private final AccessPolicy access;
 public CatalogReceiptLabelsService(CatalogRepository repository,AccessPolicy access){this.repository=repository;this.access=access;}
 @Override @Transactional(propagation=Propagation.MANDATORY) public Labels capture(UUID variant){var a=ActiveBranchAccess.actor();ReadinessAccess.require(access,"catalog.read","READ",null);var v=repository.variant(a.businessId(),variant);var p=repository.product(a.businessId(),v.productId());var u=repository.master(a.businessId(),CatalogModels.Kind.UNIT,v.baseUnitId());return new Labels(p.sku(),v.sku(),p.names().getOrDefault("en",p.names().getOrDefault("ur",p.sku())),u.code(),u.names().getOrDefault("en",u.names().getOrDefault("ur",u.code())));}
}
