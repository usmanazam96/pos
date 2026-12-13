package com.pos.recovery.application;

import com.pos.recovery.application.BackupInventorySigner.Inventory;
import com.pos.recovery.application.BackupInventorySigner.ObjectInventory;
import com.pos.recovery.application.BackupInventorySigner.SignedInventory;
import com.pos.recovery.application.BackupManifestSigner.Extension;
import com.pos.recovery.application.BackupManifestSigner.Manifest;
import com.pos.recovery.application.BackupManifestSigner.ObjectDescriptor;
import com.pos.recovery.application.BackupManifestSigner.ObjectRole;
import com.pos.recovery.application.BackupManifestSigner.SignedManifest;
import com.pos.recovery.application.BackupManifestSigner.Snapshot;
import com.pos.recovery.application.BackupManifestSigner.TenantCoverage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.Objects;
import java.util.UUID;

/** Deployment-only plaintext wire format. Encrypt before storage; decoding confers no trust. */
public final class BackupManifestCodec {

  public static final int MAX_BYTES = BackupChunkCipher.MAX_PLAINTEXT_BYTES;
  private static final byte[] MAGIC = "POS-RECOVERY-MANIFEST-WIRE".getBytes(StandardCharsets.US_ASCII);
  private static final int VERSION = 1;

  public byte[] encode(SignedManifest signed) {
    Objects.requireNonNull(signed, "signed");
    if (signed.version() != VERSION || signed.manifest().inventory().version() != VERSION) {
      throw new ManifestFormatException();
    }
    var buffer = new ByteArrayOutputStream();
    try (var output = new DataOutputStream(buffer)) {
      output.write(MAGIC);
      output.writeInt(VERSION);
      output.writeInt(signed.version());
      text(output, signed.signingKeyRef());
      output.write(signed.signature());
      var manifest = signed.manifest();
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
        for (var branch : tenant.branchIds()) {
          uuid(output, branch);
        }
      }
      output.writeInt(manifest.objects().size());
      for (var object : manifest.objects()) {
        uuid(output, object.objectId());
        text(output, object.role().name());
      }
      var signedInventory = manifest.inventory();
      output.writeInt(signedInventory.version());
      text(output, signedInventory.signingKeyRef());
      output.write(signedInventory.signature());
      var inventory = signedInventory.inventory();
      uuid(output, inventory.recoverySetId());
      output.writeInt(inventory.objects().size());
      for (var object : inventory.objects()) {
        uuid(output, object.objectId());
        text(output, object.keyRef());
        output.writeInt(object.chunkDigests().size());
        for (var digest : object.chunkDigests()) {
          output.write(HexFormat.of().parseHex(digest));
        }
      }
      if (buffer.size() > MAX_BYTES) {
        throw new ManifestFormatException();
      }
      return buffer.toByteArray();
    } catch (IOException exception) {
      throw new ManifestFormatException();
    }
  }

  /** Returns unverified metadata only; verify against independently pinned set/key/digest next. */
  public SignedManifest decode(byte[] bytes) {
    Objects.requireNonNull(bytes, "bytes");
    if (bytes.length > MAX_BYTES) {
      throw new ManifestFormatException();
    }
    byte[] wire = bytes.clone();
    try (var input = new DataInputStream(new ByteArrayInputStream(wire))) {
      if (!Arrays.equals(MAGIC, exact(input, MAGIC.length))) {
        throw new ManifestFormatException();
      }
      version(input);
      version(input);
      String signingKey = text(input);
      byte[] signature = exact(input, 64);
      Instant snapshotAt = time(input);
      Instant completedAt = time(input);
      Instant expiresAt = time(input);
      String timezone = text(input);
      int postgresMajor = input.readInt();
      int dumpToolMajor = input.readInt();
      String appVersion = text(input);
      String schemaVersion = text(input);
      String releaseDigest = digest(input);
      String historyDigest = digest(input);
      String configurationDigest = digest(input);
      int extensionCount = count(input, 128);
      var extensions = new ArrayList<Extension>();
      for (int index = 0; index < extensionCount; index++) {
        extensions.add(new Extension(text(input), text(input)));
      }
      var snapshot = new Snapshot(snapshotAt, completedAt, expiresAt, timezone, postgresMajor,
          dumpToolMajor, appVersion, schemaVersion, releaseDigest, historyDigest, configurationDigest,
          extensions);
      int tenantCount = count(input, BackupManifestSigner.MAX_TENANTS);
      var coverage = new ArrayList<TenantCoverage>();
      int remainingBranches = BackupManifestSigner.MAX_BRANCHES;
      for (int index = 0; index < tenantCount; index++) {
        UUID tenantId = uuid(input);
        int branchCount = count(input, remainingBranches);
        remainingBranches -= branchCount;
        var branches = new ArrayList<UUID>();
        for (int branch = 0; branch < branchCount; branch++) {
          branches.add(uuid(input));
        }
        coverage.add(new TenantCoverage(tenantId, branches));
      }
      int descriptorCount = count(input, BackupInventorySigner.MAX_OBJECTS);
      var objects = new ArrayList<ObjectDescriptor>();
      for (int index = 0; index < descriptorCount; index++) {
        objects.add(new ObjectDescriptor(uuid(input), ObjectRole.valueOf(text(input))));
      }
      version(input);
      String inventoryKey = text(input);
      byte[] inventorySignature = exact(input, 64);
      UUID setId = uuid(input);
      int objectCount = count(input, BackupInventorySigner.MAX_OBJECTS);
      var inventoryObjects = new ArrayList<ObjectInventory>();
      int remainingChunks = BackupInventorySigner.MAX_CHUNKS;
      for (int index = 0; index < objectCount; index++) {
        UUID objectId = uuid(input);
        String keyRef = text(input);
        int chunkCount = count(input, remainingChunks);
        remainingChunks -= chunkCount;
        var digests = new ArrayList<String>();
        for (int chunk = 0; chunk < chunkCount; chunk++) {
          digests.add(digest(input));
        }
        inventoryObjects.add(new ObjectInventory(objectId, keyRef, digests));
      }
      var inventory = new SignedInventory(VERSION, inventoryKey,
          new Inventory(setId, inventoryObjects), inventorySignature);
      var signed = new SignedManifest(VERSION, signingKey,
          new Manifest(snapshot, coverage, objects, inventory), signature);
      // Constructors normalize order; reject alternate encodings rather than silently normalizing.
      if (input.available() != 0 || !Arrays.equals(wire, encode(signed))) {
        throw new ManifestFormatException();
      }
      return signed;
    } catch (IOException | IllegalArgumentException exception) {
      throw new ManifestFormatException();
    }
  }

  private static void version(DataInputStream input) throws IOException {
    if (input.readInt() != VERSION) {
      throw new ManifestFormatException();
    }
  }

  private static int count(DataInputStream input, int maximum) throws IOException {
    int value = input.readInt();
    if (value < 0 || value > maximum) {
      throw new ManifestFormatException();
    }
    return value;
  }

  private static byte[] exact(DataInputStream input, int length) throws IOException {
    if (length > input.available()) {
      throw new ManifestFormatException();
    }
    byte[] bytes = new byte[length];
    input.readFully(bytes);
    return bytes;
  }

  private static String text(DataInputStream input) throws IOException {
    int length = count(input, 128);
    return StandardCharsets.UTF_8.newDecoder()
        .onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
        .decode(ByteBuffer.wrap(exact(input, length))).toString();
  }

  private static void text(DataOutputStream output, String value) throws IOException {
    byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
    output.writeInt(bytes.length);
    output.write(bytes);
  }

  private static String digest(DataInputStream input) throws IOException {
    return HexFormat.of().formatHex(exact(input, 32));
  }

  private static Instant time(DataInputStream input) throws IOException {
    long seconds = input.readLong();
    int nanos = input.readInt();
    if (nanos < 0 || nanos > 999999999) {
      throw new ManifestFormatException();
    }
    try {
      return Instant.ofEpochSecond(seconds, nanos);
    } catch (java.time.DateTimeException exception) {
      throw new ManifestFormatException();
    }
  }

  private static void time(DataOutputStream output, Instant value) throws IOException {
    output.writeLong(value.getEpochSecond());
    output.writeInt(value.getNano());
  }

  private static UUID uuid(DataInputStream input) throws IOException {
    return new UUID(input.readLong(), input.readLong());
  }

  private static void uuid(DataOutputStream output, UUID value) throws IOException {
    output.writeLong(value.getMostSignificantBits());
    output.writeLong(value.getLeastSignificantBits());
  }

  public static final class ManifestFormatException extends RuntimeException {

    private ManifestFormatException() {
      super("Invalid backup manifest wire format");
    }
  }
}