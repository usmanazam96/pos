package com.pos.inventory.application;
import java.util.UUID;
/** Mandatory, source-validated owner posting. No HTTP caller can submit arbitrary issue quantities/costs. */
public interface InventoryCashSaleIssue {
 Result issue(UUID invoiceId);
 record Result(UUID issueId,UUID costEventId) {}
}
