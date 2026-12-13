package com.pos.hardware.application;
import java.util.UUID;
/** POS reauthorizes immutable receipt access and register/session ownership in the caller transaction. */
public interface HardwarePosSource {
  void requireRegister(UUID id);
  void requireOwnedOpenRegister(UUID id);
  Document receipt(UUID invoiceId);
  record Document(UUID invoiceId, UUID registerId, long version, String digest, String receiptJson) {}
}
