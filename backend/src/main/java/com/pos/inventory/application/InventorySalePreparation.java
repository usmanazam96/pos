package com.pos.inventory.application;
import java.time.Instant;
import java.util.*;
public interface InventorySalePreparation {
  Plan plan(UUID locationId,UUID variantId,String baseQuantity);
  record Receipt(UUID movementId,String baseQuantity) {}
  record Allocation(UUID movementId,String availableBefore,String baseQuantity) {}
  record Plan(UUID poolId,long poolVersion,long balanceVersion,UUID eligibilityReviewId,long eligibilityVersion,String eligibleOnHand,String baseQuantity,List<Allocation> allocations,Instant validUntil){public Plan{allocations=List.copyOf(allocations);}}
}
