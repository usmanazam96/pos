package com.pos.inventory.application;
import java.time.*;
import java.util.UUID;
/** Inventory-owned source contract; POS verifies the immutable invoice and active owning cash session. */
public interface CashSaleIssueSource {
 Source requireInvoice(UUID invoiceId);
 record Source(UUID id,UUID branchId,UUID ownerId,Instant postedAt,LocalDate businessDate,String timezone,UUID locationId,UUID variantId,UUID baseUnitId,String baseQuantity,InventorySalePreparation.Plan stock) {}
}
