package com.pos.recovery.application;

import com.pos.recovery.application.BackupChunkCipher.Context;
import com.pos.recovery.application.BackupInventorySigner.Inventory;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupManifestSigner.Manifest;
import com.pos.recovery.application.BackupManifestSigner.ObjectDescriptor;
import com.pos.recovery.application.BackupManifestSigner.ObjectRole;
import com.pos.recovery.application.BackupManifestSigner.Snapshot;
import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.security.GeneralSecurityException;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PublicKey;
import java.security.Signature;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;

/** Real ephemeral cryptography and tiny synthetic archives, never deployment credentials. */
final class BackupRecoveryFixture {

  static final Instant SNAPSHOT = Instant.parse("2026-10-21T10:00:00Z");
  static final UUID SET = new UUID(0, 1);
  static final UUID TENANT = new UUID(0, 10);
  final Keys keys = new Keys();
  final BackupArchive archive = new BackupArchive(keys, keys);
  final BackupManifestCipher.Reference reference;
  final BackupManifestSigner.VerifiedManifest verified;
  final byte[] bytes;
  final BackupArtifact.Pin pin;

  BackupRecoveryFixture() {
    this(List.of(new TenantCoverage(TENANT, List.of())));
  }

  BackupRecoveryFixture(List<TenantCoverage> coverage) {
    var cipher = new BackupChunkCipher(keys);
    var database = cipher.encrypt(new Context(SET, new UUID(0, 2), 0, 1), "data-v1", new byte[] {1});
    var configuration = cipher.encrypt(new Context(SET, new UUID(0, 3), 0, 1), "data-v1", new byte[] {2});
    var data = List.of(database, configuration);
    var inventory = new BackupInventorySigner(keys).sign("sign-v1", new Inventory(SET,
        data.stream().map(chunk -> new ObjectInventory(chunk.context().objectId(), chunk.keyRef(),
            List.of(BackupInventorySigner.chunkDigest(chunk)))).toList()));
    var manifest = new Manifest(new Snapshot(SNAPSHOT, SNAPSHOT.plusSeconds(60),
        SNAPSHOT.plusSeconds(86400), "UTC", 17, 17, "1.0", "6", "a".repeat(64), "b".repeat(64),
        "c".repeat(64), List.of()), coverage,
        List.of(new ObjectDescriptor(new UUID(0, 2), ObjectRole.DATABASE),
            new ObjectDescriptor(new UUID(0, 3), ObjectRole.RELEASE_CONFIGURATION)), inventory);
    var signer = new BackupManifestSigner(keys);
    var signed = signer.sign("sign-v1", manifest);
    reference = new BackupManifestCipher.Reference(SET, new UUID(0, 4), "data-v1", "sign-v1",
        signer.digest(signed));
    var metadata = new BackupManifestCipher(keys, keys).encrypt(reference, signed);
    var output = new ByteArrayOutputStream();
    archive.write(reference, metadata, data.iterator(), output);
    bytes = output.toByteArray();
    verified = archive.verify(reference, new ByteArrayInputStream(bytes));
    pin = BackupArtifact.inspect(new ByteArrayInputStream(bytes), BackupArtifact.MAX_BYTES);
  }

  static final class Keys implements BackupKeyPort, BackupSigningKeyPort {

    private final SecretKey wrapping;
    private final KeyPair signing;
    boolean unavailable;
    int unwraps;

    Keys() {
      try {
        wrapping = newKey();
        signing = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    @Override
    public DataKey generateDataKey(String keyRef) {
      try {
        var cipher = Cipher.getInstance("AESWrap");
        cipher.init(Cipher.WRAP_MODE, wrapping);
        var key = newKey();
        return new DataKey(key, cipher.wrap(key));
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    @Override
    public SecretKey unwrapDataKey(String keyRef, byte[] wrappedKey) {
      unwraps++;
      if (unavailable) {
        throw new IllegalStateException("secret-provider-error");
      }
      try {
        var cipher = Cipher.getInstance("AESWrap");
        cipher.init(Cipher.UNWRAP_MODE, wrapping);
        return (SecretKey) cipher.unwrap(wrappedKey, "AES", Cipher.SECRET_KEY);
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    @Override
    public byte[] sign(String keyRef, byte[] bytes) {
      try {
        var signature = Signature.getInstance("Ed25519");
        signature.initSign(signing.getPrivate());
        signature.update(bytes);
        return signature.sign();
      } catch (GeneralSecurityException exception) {
        throw new IllegalStateException(exception);
      }
    }

    @Override
    public PublicKey verificationKey(String keyRef) {
      return signing.getPublic();
    }

    private static SecretKey newKey() throws GeneralSecurityException {
      var generator = KeyGenerator.getInstance("AES");
      generator.init(256);
      return generator.generateKey();
    }
  }
}