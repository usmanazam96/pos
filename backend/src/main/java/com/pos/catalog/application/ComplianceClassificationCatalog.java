package com.pos.catalog.application;

import java.util.UUID;

/** Internal classification identity capture, not activation/eligibility. Caller authorizes branch scope and holds a transaction. */
public interface ComplianceClassificationCatalog {
  Snapshot captureClassification(UUID productId);
  record Snapshot(UUID productId,long productVersion,String configurationDigest) {}
}
