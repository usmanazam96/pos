package com.pos.settings.application;

import com.pos.settings.application.BranchContextModels.Snapshot;

/** Internal authoritative facts only. Callers authorize their branch purpose and hold a transaction; no trading proof. */
public interface BranchContextPolicy {
  Snapshot capture();
  Snapshot captureForWrite();
  Snapshot captureForWrite(java.time.Instant at);
  Snapshot requireMatch(String jurisdiction,String currencyCode,int currencyScale);
}
