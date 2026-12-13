package com.pos.hardware.application;
import java.time.Instant;
import java.util.UUID;
/** Advisory active base-unit identity only; no attestation or sale-line mutation. */
public interface ScannerIdentity {
  Identity resolve(String rawValue,String symbology);
  record Identity(UUID productId, UUID variantId, UUID baseUnitId, UUID periodId, String canonicalIdentity, long productVersion, Instant asOf, Instant validUntil, String scope) {}
}
