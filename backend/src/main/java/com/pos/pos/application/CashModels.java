package com.pos.pos.application;
import java.time.*;
import java.util.*;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.pos.catalog.application.ReadinessValueDeserializer.TextValue;
import com.pos.catalog.application.OperationalCatalog;
import com.pos.inventory.application.InventorySalePreparation;
import com.pos.tax.application.CashPreparationTax;
public final class CashModels {
  private CashModels() {}
  public record RegisterInput(@JsonDeserialize(using=TextValue.class) String code,@JsonDeserialize(using=TextValue.class) String name,@JsonDeserialize(using=TextValue.class) String reason) {}
  public record OpenInput(@JsonDeserialize(using=TextValue.class) String openingFloat,@JsonDeserialize(using=TextValue.class) String reason) {}
  public record Reason(@JsonDeserialize(using=TextValue.class) String reason) {}
  public record Register(UUID id,UUID branchId,String code,String name,String reason,UUID createdBy,Instant createdAt,long version) {}
  public record Session(UUID id,UUID branchId,UUID registerId,UUID ownerId,String openingFloat,UUID contextId,long contextVersion,String currencyCode,int currencyScale,String timezone,LocalDate businessDate,Instant openedAt,String reason,String status,long version) {}
  public record Event(UUID id,String action,UUID registerId,UUID sessionId,UUID preparationId,UUID actorId,long fromVersion,long toVersion,String reason,Instant occurredAt) {}
  public record Result(UUID id,long version,String status) {}
  public record PrepareInput(UUID locationId,UUID variantId,@JsonDeserialize(using=TextValue.class) String baseQuantity,@JsonDeserialize(using=TextValue.class) String receivedCash,@JsonDeserialize(using=TextValue.class) String reason) {}
  public record Facts(UUID sessionId,long sessionVersion,UUID contextId,long contextVersion,UUID locationId,UUID variantId,String baseQuantity,String receivedCash,OperationalCatalog.Snapshot catalog,CashPreparationTax.Quote tax,InventorySalePreparation.Plan stock,String exactExtendedAmount,String change) {}
  public record Preparation(UUID id,UUID branchId,UUID ownerId,Facts facts,String digest,Instant createdAt,Instant expiresAt,String reason,long version,String scope) {}
  public record Current(UUID id,String digest,Instant checkedAt,String scope) {}
}
