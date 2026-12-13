package com.pos.catalog.application;
import com.pos.hardware.application.ScannerIdentity;
import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.*;
@Service
public class HardwareScannerIdentityService implements ScannerIdentity {
  private final CatalogLifecycleService lifecycle; private final OperationalCatalog catalog;
  public HardwareScannerIdentityService(CatalogLifecycleService lifecycle,OperationalCatalog catalog){this.lifecycle=lifecycle;this.catalog=catalog;}
  @Override @Transactional(propagation=Propagation.MANDATORY) public Identity resolve(String raw,String symbology){
    var identity=lifecycle.resolve(new CatalogLifecycleModels.ResolveInput(null,raw,symbology));
    var current=catalog.requireOperational(identity.variantId(),identity.asOf());
    if(!identity.unitId().equals(current.baseUnitId())||new BigDecimal(identity.baseFactor()).compareTo(BigDecimal.ONE)!=0)throw new SetupException("SCANNER_ALTERNATE_UNIT_UNSUPPORTED",409);
    return new Identity(identity.productId(),identity.variantId(),current.baseUnitId(),identity.periodId(),identity.canonicalIdentity(),identity.productVersion(),identity.asOf(),identity.validUntil(),"DECLARED_SCANNER_BASE_IDENTITY_ONLY");
  }
}
