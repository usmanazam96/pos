package com.pos.recovery.application;

import com.pos.recovery.application.BackupInventorySigner.SignedInventory;
import com.pos.recovery.application.BackupInventorySigner.VerifiedInventory;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.EdECPublicKey;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Internal full-snapshot declaration, not publication evidence or authority to restore/delete. */
public final class BackupManifestSigner {

  public static final int MAX_TENANTS = 1024;
  public static final int MAX_BRANCHES = 10000;
  private static final int VERSION = 1;
  private final BackupSigningKeyPort keys;
  private final BackupInventorySigner inventories;

  public BackupManifestSigner(BackupSigningKeyPort keys) {
    this.keys = Objects.requireNonNull(keys, "keys");
    this.inventories = new BackupInventorySigner(keys);
  }

  /** Only an authorized coordinator may declare completion after verifying remote artifacts. */
  public SignedManifest sign(String signingKeyRef, Manifest manifest) {
    identifier(signingKeyRef);
    Objects.requireNonNull(manifest, "manifest");
    verifyInventory(manifest);
    byte[] signature;
    try {
      signature = keys.sign(signingKeyRef, canonical(signingKeyRef, manifest));
      if (signature == null || signature.length != 64) {
        throw new IllegalArgumentException("Invalid signature");
      }
    } catch (RuntimeException exception) {
      throw new ManifestException(FailureCode.KEY_UNAVAILABLE);
    }
    return new SignedManifest(VERSION, signingKeyRef, manifest, signature);
  }

  /** Expected set, key and digest must come from independently trusted deployment records. */
  public VerifiedManifest verify(UUID expectedSetId, String expectedSigningKeyRef,
      String expectedDigest, SignedManifest signed) {
    Objects.requireNonNull(expectedSetId, "expectedSetId");
    identifier(expectedSigningKeyRef);
    checksum(expectedDigest);
    Objects.requireNonNull(signed, "signed");
    if (signed.version != VERSION || !expectedSigningKeyRef.equals(signed.signingKeyRef)
        || !expectedSetId.equals(signed.manifest.inventory().inventory().recoverySetId())) {
      throw new ManifestException(FailureCode.INVALID_MANIFEST);
    }
    byte[] bytes = canonical(signed.signingKeyRef, signed.manifest);
    if (!MessageDigest.isEqual(HexFormat.of().parseHex(expectedDigest), hash(bytes))) {
      throw new ManifestException(FailureCode.INVALID_MANIFEST);
    }
    EdECPublicKey publicKey;
    try {
      var resolved = keys.verificationKey(expectedSigningKeyRef);
      if (!(resolved instanceof EdECPublicKey edKey)
          || !"Ed25519".equals(edKey.getParams().getName())) {
        throw new IllegalArgumentException("Ed25519 public key required");
      }
      publicKey = edKey;
    } catch (RuntimeException exception) {
      throw new ManifestException(FailureCode.KEY_UNAVAILABLE);
    }
    try {
      var verifier = Signature.getInstance("Ed25519");
      verifier.initVerify(publicKey);
      verifier.update(bytes);
      if (!verifier.verify(signed.signature)) {
        throw new ManifestException(FailureCode.INVALID_MANIFEST);
      }
    } catch (GeneralSecurityException exception) {
      throw new ManifestException(FailureCode.INVALID_MANIFEST);
    }
    return new VerifiedManifest(signed.manifest, verifyInventory(signed.manifest));
  }

  public String digest(SignedManifest signed) {
    Objects.requireNonNull(signed, "signed");
    if (signed.version != VERSION) {
      throw new ManifestException(FailureCode.INVALID_MANIFEST);
    }
    return HexFormat.of().formatHex(hash(canonical(signed.signingKeyRef, signed.manifest)));
  }

  private VerifiedInventory verifyInventory(Manifest manifest) {
    var inventory = manifest.inventory();
    try {
      return inventories.verify(inventory.inventory().recoverySetId(), inventory.signingKeyRef(),
          inventories.digest(inventory), inventory);
    } catch (BackupInventorySigner.InventoryException exception) {
      throw new ManifestException(exception.code() == BackupInventorySigner.FailureCode.KEY_UNAVAILABLE
          ? FailureCode.KEY_UNAVAILABLE : FailureCode.INVALID_MANIFEST);
    }
  }

  private byte[] canonical(String signingKeyRef, Manifest manifest) {
    var buffer = new ByteArrayOutputStream();
    try (var output = new DataOutputStream(buffer)) {
      output.write("POS-RECOVERY-MANIFEST".getBytes(StandardCharsets.US_ASCII));
      output.writeInt(VERSION);
      text(output, signingKeyRef);
      // Version 1 declares a FULL snapshot and coordinator-asserted COMPLETE artifacts only.
      text(output, "FULL");
      text(output, "COMPLETE");
      output.write(HexFormat.of().parseHex(inventories.digest(manifest.inventory())));
      var snapshot = manifest.snapshot();
      time(output, snapshot.snapshotAt());
      time(output, snapshot.completedAt());
      time(output, snapshot.expiresAt());
      text(output, snapshot.timezone());
      output.writeInt(snapshot.postgresMajor());
      output.writeInt(snapshot.dumpToolMajor());
      text(output, snapshot.appVersion());
      text(output, snapshot.schemaVersion());
      output.write(HexFormat.of().parseHex(snapshot.releaseDigest()));
      output.write(HexFormat.of().parseHex(snapshot.flywayHistoryDigest()));
      output.write(HexFormat.of().parseHex(snapshot.configurationDigest()));
      output.writeInt(snapshot.extensions().size());
      for (var extension : snapshot.extensions()) {
        text(output, extension.name());
        text(output, extension.version());
      }
      output.writeInt(manifest.coverage().size());
      for (var tenant : manifest.coverage()) {
        uuid(output, tenant.tenantId());
        output.writeInt(tenant.branchIds().size());
        for (var branchId : tenant.branchIds()) {
          uuid(output, branchId);
        }
      }
      output.writeInt(manifest.objects().size());
      for (var object : manifest.objects()) {
        uuid(output, object.objectId());
        text(output, object.role().name());
      }
      return buffer.toByteArray();
    } catch (IOException exception) {
      throw new IllegalStateException("In-memory manifest encoding failed");
    }
  }

  private static void text(DataOutputStream output, String text) throws IOException {
    byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
    output.writeInt(bytes.length);
    output.write(bytes);
  }

  private static void time(DataOutputStream output, Instant time) throws IOException {
    output.writeLong(time.getEpochSecond());
    output.writeInt(time.getNano());
  }

  private static void uuid(DataOutputStream output, UUID id) throws IOException {
    output.writeLong(id.getMostSignificantBits());
    output.writeLong(id.getLeastSignificantBits());
  }

  private static byte[] hash(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (GeneralSecurityException exception) {
      throw new IllegalStateException("SHA-256 unavailable");
    }
  }

  private static void identifier(String value) {
    if (value == null || !value.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
      throw new IllegalArgumentException("Invalid manifest identifier");
    }
  }

  private static void checksum(String value) {
    if (value == null || !value.matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException("Invalid manifest checksum");
    }
  }

  public record Extension(String name, String version) {

    public Extension {
      identifier(name);
      identifier(version);
    }
  }

  /** Digests name exact release, ordered Flyway history and secret-free configuration artifacts. */
  public record Snapshot(Instant snapshotAt, Instant completedAt, Instant expiresAt, String timezone,
      int postgresMajor, int dumpToolMajor, String appVersion, String schemaVersion,
      String releaseDigest, String flywayHistoryDigest, String configurationDigest,
      List<Extension> extensions) {

    public Snapshot {
      Objects.requireNonNull(snapshotAt, "snapshotAt");
      Objects.requireNonNull(completedAt, "completedAt");
      Objects.requireNonNull(expiresAt, "expiresAt");
      if (completedAt.isBefore(snapshotAt) || !expiresAt.isAfter(completedAt)
          || postgresMajor < 1 || postgresMajor > 999 || dumpToolMajor < postgresMajor
          || dumpToolMajor > 999) {
        throw new IllegalArgumentException("Invalid snapshot boundary or tool version");
      }
      if (timezone == null || timezone.length() > 128 || !ZoneId.getAvailableZoneIds().contains(timezone)) {
        throw new IllegalArgumentException("Invalid snapshot timezone");
      }
      identifier(appVersion);
      identifier(schemaVersion);
      checksum(releaseDigest);
      checksum(flywayHistoryDigest);
      checksum(configurationDigest);
      Objects.requireNonNull(extensions, "extensions");
      if (extensions.size() > 128) {
        throw new IllegalArgumentException("Excessive extension count");
      }
      var sorted = new ArrayList<>(extensions);
      var names = new HashSet<String>();
      for (var extension : sorted) {
        if (!names.add(extension.name())) {
          throw new IllegalArgumentException("Duplicate extension");
        }
      }
      sorted.sort(Comparator.comparing(Extension::name));
      extensions = List.copyOf(sorted);
    }
  }

  /** Deployment-only coverage; an empty branch list explicitly means organization-only data. */
  public record TenantCoverage(UUID tenantId, List<UUID> branchIds) {

    public TenantCoverage {
      Objects.requireNonNull(tenantId, "tenantId");
      Objects.requireNonNull(branchIds, "branchIds");
      if (branchIds.size() > MAX_BRANCHES) {
        throw new IllegalArgumentException("Excessive branch count");
      }
      var sorted = new ArrayList<>(List.copyOf(branchIds));
      if (new HashSet<>(sorted).size() != sorted.size()) {
        throw new IllegalArgumentException("Duplicate branch");
      }
      sorted.sort(Comparator.comparing(UUID::toString));
      branchIds = List.copyOf(sorted);
    }
  }

  public enum ObjectRole {
    DATABASE, ATTACHMENT, RELEASE_CONFIGURATION
  }

  public record ObjectDescriptor(UUID objectId, ObjectRole role) {

    public ObjectDescriptor {
      Objects.requireNonNull(objectId, "objectId");
      Objects.requireNonNull(role, "role");
    }
  }

  public record Manifest(Snapshot snapshot, List<TenantCoverage> coverage,
      List<ObjectDescriptor> objects, SignedInventory inventory) {

    public Manifest {
      Objects.requireNonNull(snapshot, "snapshot");
      Objects.requireNonNull(coverage, "coverage");
      Objects.requireNonNull(objects, "objects");
      Objects.requireNonNull(inventory, "inventory");
      if (inventory.version() != VERSION || coverage.isEmpty() || coverage.size() > MAX_TENANTS
          || objects.size() != inventory.inventory().objects().size()) {
        throw new IllegalArgumentException("Invalid manifest coverage or inventory");
      }
      var tenants = new ArrayList<>(coverage);
      var tenantIds = new HashSet<UUID>();
      var branchIds = new HashSet<UUID>();
      for (var tenant : tenants) {
        if (!tenantIds.add(tenant.tenantId())) {
          throw new IllegalArgumentException("Duplicate tenant");
        }
        for (var branchId : tenant.branchIds()) {
          if (!branchIds.add(branchId) || branchIds.size() > MAX_BRANCHES) {
            throw new IllegalArgumentException("Duplicate branch or excessive coverage");
          }
        }
      }
      tenants.sort(Comparator.comparing(tenant -> tenant.tenantId().toString()));
      coverage = List.copyOf(tenants);
      var descriptors = new ArrayList<>(objects);
      var objectIds = new HashSet<UUID>();
      int databases = 0;
      int configurations = 0;
      for (var object : descriptors) {
        if (!objectIds.add(object.objectId())) {
          throw new IllegalArgumentException("Duplicate manifest object");
        }
        if (object.role() == ObjectRole.DATABASE) {
          databases++;
        }
        if (object.role() == ObjectRole.RELEASE_CONFIGURATION) {
          configurations++;
        }
      }
      if (databases != 1 || configurations != 1 || !objectIds.equals(new HashSet<>(
          inventory.inventory().objects().stream().map(BackupInventorySigner.ObjectInventory::objectId).toList()))) {
        throw new IllegalArgumentException("Missing or mismatched required objects");
      }
      descriptors.sort(Comparator.comparing(object -> object.objectId().toString()));
      objects = List.copyOf(descriptors);
    }

    @Override
    public String toString() {
      return "Manifest[redacted]";
    }
  }

  public static final class SignedManifest {

    private final int version;
    private final String signingKeyRef;
    private final Manifest manifest;
    private final byte[] signature;

    public SignedManifest(int version, String signingKeyRef, Manifest manifest, byte[] signature) {
      identifier(signingKeyRef);
      this.manifest = Objects.requireNonNull(manifest, "manifest");
      Objects.requireNonNull(signature, "signature");
      if (signature.length != 64) {
        throw new IllegalArgumentException("Invalid signature size");
      }
      this.version = version;
      this.signingKeyRef = signingKeyRef;
      this.signature = signature.clone();
    }

    public int version() {
      return version;
    }

    public String signingKeyRef() {
      return signingKeyRef;
    }

    public Manifest manifest() {
      return manifest;
    }

    public byte[] signature() {
      return signature.clone();
    }
  }

  /** Signature evidence only; compatibility, coverage authority and isolation remain separate gates. */
  public static final class VerifiedManifest {

    private final Manifest manifest;
    private final VerifiedInventory inventory;

    private VerifiedManifest(Manifest manifest, VerifiedInventory inventory) {
      this.manifest = manifest;
      this.inventory = inventory;
    }

    public Manifest manifest() {
      return manifest;
    }

    public VerifiedInventory inventory() {
      return inventory;
    }
  }

  public enum FailureCode {
    INVALID_MANIFEST, KEY_UNAVAILABLE
  }

  public static final class ManifestException extends RuntimeException {

    private final FailureCode code;

    private ManifestException(FailureCode code) {
      super("Backup manifest verification failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }
}