package com.pos.recovery.application;

import java.security.PublicKey;

/** Deployment-only exact-version Ed25519 signing service; private keys never enter the archive. */
public interface BackupSigningKeyPort {

  byte[] sign(String keyRef, byte[] canonicalInventory);

  /** Resolves a trusted retained public key, never a key supplied by an archive. */
  PublicKey verificationKey(String keyRef);
}