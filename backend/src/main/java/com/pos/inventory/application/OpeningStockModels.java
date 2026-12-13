package com.pos.inventory.application;

import com.pos.catalog.application.OpeningStockCatalog.Capture;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** One immutable base-unit line per source; approval is separate from stock posting. */
public final class OpeningStockModels {
  private OpeningStockModels() {}

  public record Input(UUID locationId, UUID variantId,
      @tools.jackson.databind.annotation.JsonDeserialize(using = OpeningStringDeserializer.class) String baseQuantity,
      @tools.jackson.databind.annotation.JsonDeserialize(using = OpeningStringDeserializer.class) String totalCostPkr,
      String evidenceReference, String reason) {}
  public record ApprovalInput(String reason) {}
  public record Source(UUID id, UUID branchId, UUID locationId, Capture catalog, String baseQuantity,
      String totalCostPkr, String evidenceReference, String reason, UUID proposerId,
      UUID regionId, long regionVersion, String timezone, LocalDate businessDate, Instant capturedAt) {}
  public record Approval(UUID id, UUID sourceId, UUID approverId, String reason, Instant approvedAt) {}
  public record Detail(Source source, Approval approval, String status, long version, OpeningPostingModels.Posting posting) {}
  public record Result(UUID id, long version, String status) {}
}
