package com.pos.inventory.application;
import java.util.UUID;
/** Internal write-side guard. Call inside the local command transaction; not a reservation or stock deduction. */
public interface OperationalEligibility {
  OperationalEligibilityModels.Availability requireAvailable(UUID locationId,UUID variantId,String baseQuantity);
}
