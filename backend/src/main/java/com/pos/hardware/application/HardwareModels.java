package com.pos.hardware.application;
import java.time.Instant;
import java.util.*;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.pos.catalog.application.ReadinessValueDeserializer.TextValue;
import com.pos.catalog.application.BooleanFlagDeserializer;
public final class HardwareModels {
  private HardwareModels() {}
  public enum Kind { SCANNER, RECEIPT_PRINTER }
  public record RegisterInput(UUID registerId, Kind kind, @JsonDeserialize(using=TextValue.class) String code, @JsonDeserialize(using=TextValue.class) String name, @JsonDeserialize(using=TextValue.class) String model, @JsonDeserialize(using=TextValue.class) String reason) {}
  public record Reason(@JsonDeserialize(using=TextValue.class) String reason) {}
  public record PrintInput(UUID deviceId, @JsonDeserialize(using=TextValue.class) String reason) {}
  public record CopyInput(UUID deviceId, @JsonDeserialize(using=BooleanFlagDeserializer.class) Boolean acknowledgeUncertainDelivery, @JsonDeserialize(using=TextValue.class) String reason) {}
  public record ScanInput(@JsonDeserialize(using=TextValue.class) String rawValue, @JsonDeserialize(using=TextValue.class) String symbology) {}
  public record Device(UUID id, UUID branchId, UUID registerId, Kind kind, String transport, String code, String name, String model, String status, long version, UUID createdBy, Instant createdAt, String reason, String scope) {}
  public record Job(UUID id, UUID branchId, UUID invoiceId, UUID registerId, UUID deviceId, long receiptVersion, String receiptDigest, int copyNumber, UUID originalJobId, Boolean uncertainAcknowledged, Long observedOriginalVersion, String state, int attemptCount, UUID handoffId, long version, UUID createdBy, Instant createdAt, String reason, String channel, int templateVersion) {}
  public record Result(UUID id, long version, String status, Integer copyNumber) {}
  public record Event(UUID id, UUID deviceId, UUID jobId, String action, long fromVersion, long toVersion, UUID actorId, Instant occurredAt, String reason) {}
  public record Discovery(UUID invoiceId, long receiptVersion, String state, List<Job> jobs) { public Discovery { jobs=List.copyOf(jobs); } }
  public record Artifact(UUID jobId, int copyNumber, UUID originalJobId, String copyLabel, String receiptDigest, String channel, int templateVersion, JsonNode receipt, String deliveryEvidence) {}
}
