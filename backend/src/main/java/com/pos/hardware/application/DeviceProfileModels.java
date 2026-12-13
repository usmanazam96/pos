package com.pos.hardware.application;

import java.time.Instant;
import java.util.*;
import tools.jackson.databind.annotation.JsonDeserialize;
import com.pos.catalog.application.ReadinessValueDeserializer.*;

/** Operator evidence is never a device acknowledgement or trading authority. */
public final class DeviceProfileModels {
  private DeviceProfileModels() {}
  public enum Preset { BROWSER_A4_RECEIPT_V1, HID_BASE_UNIT_V1 }
  public enum Check { FULL_RECEIPT_READABLE, TOTALS_AND_COPY_LABEL, PAPER_ALIGNMENT, BASE_BARCODE_EXACT, UNKNOWN_CODE_REFUSED, ALTERNATE_UNIT_REFUSED }
  public record Input(UUID deviceId, Preset preset,
      @JsonDeserialize(using=TextValue.class) String environment,
      @JsonDeserialize(using=TextValue.class) String evidenceReference,
      @JsonDeserialize(using=TextValue.class) String evidenceDigest,
      @JsonDeserialize(using=InstantValue.class) Instant testedAt,
      @JsonDeserialize(using=InstantValue.class) Instant validUntil,
      Set<Check> passedChecks,
      @JsonDeserialize(using=TextValue.class) String reason) {}
  public record Profile(UUID id, UUID branchId, UUID deviceId, Preset preset, String environment,
      String evidenceReference, String evidenceDigest, Instant testedAt, Instant validUntil,
      Set<Check> passedChecks, String status, long version, UUID createdBy, Instant createdAt, String reason) {
    public Profile { passedChecks=Set.copyOf(passedChecks); }
  }
  public record Event(UUID id, UUID profileId, UUID actorId, String action, long fromVersion, long toVersion, Instant occurredAt, String reason) {}
  public record Review(UUID profileId, UUID deviceId, String status, long version, String reasonCode, Instant asOf, String scope) {}
}
