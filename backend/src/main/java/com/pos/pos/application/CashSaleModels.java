package com.pos.pos.application;
import com.pos.catalog.application.CatalogReceiptLabels;
import com.pos.pos.application.CashModels.Facts;
import java.time.*;
import java.util.UUID;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.pos.catalog.application.ReadinessValueDeserializer.TextValue;
public final class CashSaleModels {
 private CashSaleModels() {}
 public record Input(@JsonDeserialize(using=TextValue.class) String preparationDigest,@JsonDeserialize(using=TextValue.class) String reason) {}
 public record Result(UUID invoiceId,long version,String status) {}
 public record Issuer(String businessName,String branchName,String registerCode,String registerName) {}
 public record Invoice(UUID id,UUID branchId,long number,String displayNumber,UUID preparationId,String preparationDigest,UUID sessionId,UUID ownerId,Instant postedAt,LocalDate businessDate,String timezone,String currencyCode,Facts facts,CatalogReceiptLabels.Labels labels,Issuer issuer,String reason,long version) {}
 public record Receipt(UUID invoiceId,String number,UUID branchId,UUID registerId,UUID operatorId,Instant postedAt,LocalDate businessDate,String timezone,String currencyCode,Issuer issuer,CatalogReceiptLabels.Labels item,UUID variantId,UUID baseUnitId,String quantity,String unitPrice,String net,String tax,String gross,String receivedCash,String change,String ratePercent,String taxBasis,String taxMode,UUID policyId,long policyVersion,String rounding,String scope) {}
 public record ReceiptDocument(Receipt receipt,String digest) {}
}
