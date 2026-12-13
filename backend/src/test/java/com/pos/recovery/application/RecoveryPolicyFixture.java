package com.pos.recovery.application;

import com.pos.recovery.application.BackupInventorySigner.Inventory;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupManifestSigner.Extension;
import com.pos.recovery.application.BackupManifestSigner.Manifest;
import com.pos.recovery.application.BackupManifestSigner.ObjectDescriptor;
import com.pos.recovery.application.BackupManifestSigner.ObjectRole;
import com.pos.recovery.application.BackupManifestSigner.Snapshot;
import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import com.pos.recovery.application.BackupManifestSigner.VerifiedManifest;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

final class RecoveryPolicyFixture {

  static final UUID TENANT = new UUID(0, 10);
  static final UUID BRANCH = new UUID(0, 11);
  private static final UUID SET = new UUID(0, 1);
  private static final String KEY = "policy-test-v1";
  private final BackupSigningKeyPort keys = new TestKeys();

  static Snapshot snapshot() {
    var boundary = Instant.parse("2026-10-19T10:00:00Z");
    return new Snapshot(boundary, boundary.plusSeconds(60), boundary.plusSeconds(86400),
        "Asia/Karachi", 17, 18, "0.1.0", "6", "1".repeat(64), "2".repeat(64),
        "3".repeat(64), List.of(new Extension("pg_trgm", "1.6"), new Extension("hstore", "1.8")));
  }

  static List<TenantCoverage> coverage() {
    return List.of(new TenantCoverage(TENANT, List.of(BRANCH)));
  }

  VerifiedManifest verified() {
    return verified(snapshot(), coverage());
  }

  VerifiedManifest verified(Snapshot snapshot, List<TenantCoverage> coverage) {
    var objects = List.of(new ObjectDescriptor(new UUID(0, 2), ObjectRole.DATABASE),
        new ObjectDescriptor(new UUID(0, 3), ObjectRole.RELEASE_CONFIGURATION));
    var inventories = new BackupInventorySigner(keys);
    // Signed placeholders exercise policy checks only: no chunks or production completeness evidence.
    var inventory = inventories.sign(KEY, new Inventory(SET, objects.stream()
        .map(object -> new ObjectInventory(object.objectId(), "data-test-v1", List.of("0".repeat(64))))
        .toList()));
    var signer = new BackupManifestSigner(keys);
    var signed = signer.sign(KEY, new Manifest(snapshot, coverage, objects, inventory));
    return signer.verify(SET, KEY, signer.digest(signed), signed);
  }

  private static final class TestKeys implements BackupSigningKeyPort {

    private final KeyPair pair;

    private TestKeys() {
      try {
        pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    @Override
    public byte[] sign(String keyRef, byte[] bytes) {
      try {
        var signer = Signature.getInstance("Ed25519");
        signer.initSign(pair.getPrivate());
        signer.update(bytes);
        return signer.sign();
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    @Override
    public PublicKey verificationKey(String keyRef) {
      return pair.getPublic();
    }
  }
}