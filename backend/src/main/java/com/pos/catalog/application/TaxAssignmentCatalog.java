package com.pos.catalog.application;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Internal owner capture only; callers authorize branch access and hold a transaction (tenant mutex for commands). */
public interface TaxAssignmentCatalog {
  Snapshot captureTaxAssignment(UUID productId,Instant at);
  record Snapshot(UUID productId,long productVersion,String configurationDigest,List<Boolean> taxInclusive,Instant priceValidUntil) {
    public Snapshot { taxInclusive=List.copyOf(taxInclusive); }
  }
}
