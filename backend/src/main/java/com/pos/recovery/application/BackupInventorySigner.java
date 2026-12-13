package com.pos.recovery.application;

import com.pos.recovery.application.BackupChunkCipher.EncryptedChunk;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.interfaces.EdECPublicKey;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** Internal signed chunk inventory, not a complete recovery manifest or permission to restore. */
public final class BackupInventorySigner {

  public static final int MAX_OBJECTS = 1024;
  public static final int MAX_CHUNKS = 10000;
  private static final int VERSION = 1;
  private final BackupSigningKeyPort keys;

  public BackupInventorySigner(BackupSigningKeyPort keys) {
    this.keys = Objects.requireNonNull(keys, "keys");
  }

  /** The authorized snapshot coordinator must supply the complete expected inventory. */
  public SignedInventory sign(String signingKeyRef, Inventory inventory) {
    requireKeyRef(signingKeyRef);
    Objects.requireNonNull(inventory, "inventory");
    byte[] signature;
    try {
      signature = keys.sign(signingKeyRef, canonical(signingKeyRef, inventory));
      if (signature == null || signature.length != 64) {
        throw new IllegalArgumentException("Invalid signature");
      }
    } catch (RuntimeException exception) {
      throw new InventoryException(FailureCode.KEY_UNAVAILABLE);
    }
    return new SignedInventory(VERSION, signingKeyRef, inventory, signature);
  }

  /** Expected set, key version and digest come from independently trusted recovery records. */
  public VerifiedInventory verify(UUID expectedSetId, String expectedSigningKeyRef,
      String expectedDigest, SignedInventory signed) {
    Objects.requireNonNull(expectedSetId, "expectedSetId");
    requireKeyRef(expectedSigningKeyRef);
    requireDigest(expectedDigest);
    Objects.requireNonNull(signed, "signed");
    if (signed.version != VERSION || !expectedSetId.equals(signed.inventory.recoverySetId())
        || !expectedSigningKeyRef.equals(signed.signingKeyRef)) {
      throw new InventoryException(FailureCode.INVALID_INVENTORY);
    }
    byte[] canonical = canonical(signed.signingKeyRef, signed.inventory);
    if (!MessageDigest.isEqual(HexFormat.of().parseHex(expectedDigest), sha256(canonical))) {
      throw new InventoryException(FailureCode.INVALID_INVENTORY);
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
      throw new InventoryException(FailureCode.KEY_UNAVAILABLE);
    }
    try {
      var verifier = Signature.getInstance("Ed25519");
      verifier.initVerify(publicKey);
      verifier.update(canonical);
      if (!verifier.verify(signed.signature)) {
        throw new InventoryException(FailureCode.INVALID_INVENTORY);
      }
    } catch (GeneralSecurityException exception) {
      throw new InventoryException(FailureCode.INVALID_INVENTORY);
    }
    return new VerifiedInventory(signed.inventory);
  }

  /** Returns an immutable checked snapshot for subsequent decryption; order is not significant. */
  public List<EncryptedChunk> verifyChunks(VerifiedInventory verified, List<EncryptedChunk> chunks) {
    Objects.requireNonNull(verified, "verified");
    Objects.requireNonNull(chunks, "chunks");
    var inventory = verified.inventory;
    int expectedCount = inventory.objects().stream().mapToInt(object -> object.chunkDigests().size()).sum();
    if (chunks.size() != expectedCount) {
      throw new InventoryException(FailureCode.INVALID_INVENTORY);
    }
    var snapshot = new ArrayList<>(chunks);
    if (snapshot.size() != expectedCount) {
      throw new InventoryException(FailureCode.INVALID_INVENTORY);
    }
    var expected = new HashMap<UUID, ObjectInventory>();
    inventory.objects().forEach(object -> expected.put(object.objectId(), object));
    var seen = new HashSet<BackupChunkCipher.Context>();
    for (var chunk : snapshot) {
      if (chunk == null) {
        throw new InventoryException(FailureCode.INVALID_INVENTORY);
      }
      var context = chunk.context();
      var object = expected.get(context.objectId());
      if (chunk.version() != VERSION || !inventory.recoverySetId().equals(context.recoverySetId())
          || object == null || !object.keyRef().equals(chunk.keyRef())
          || object.chunkDigests().size() != context.chunkCount() || !seen.add(context)
          || !object.chunkDigests().get(context.chunkIndex()).equals(chunkDigest(chunk))) {
        throw new InventoryException(FailureCode.INVALID_INVENTORY);
      }
    }
    return List.copyOf(snapshot);
  }

  /** SHA-256 of the exact versioned signing bytes, not of a transport representation. */
  public String digest(SignedInventory signed) {
    Objects.requireNonNull(signed, "signed");
    if (signed.version != VERSION) {
      throw new InventoryException(FailureCode.INVALID_INVENTORY);
    }
    return HexFormat.of().formatHex(sha256(canonical(signed.signingKeyRef, signed.inventory)));
  }

  public static String chunkDigest(EncryptedChunk chunk) {
    Objects.requireNonNull(chunk, "chunk");
    return HexFormat.of().formatHex(sha256(encode(output -> {
      output.write("POS-RECOVERY-INVENTORY-CHUNK".getBytes(StandardCharsets.US_ASCII));
      output.writeInt(chunk.version());
      uuid(output, chunk.context().recoverySetId());
      uuid(output, chunk.context().objectId());
      output.writeInt(chunk.context().chunkIndex());
      output.writeInt(chunk.context().chunkCount());
      bytes(output, chunk.keyRef().getBytes(StandardCharsets.US_ASCII));
      bytes(output, chunk.wrappedKey());
      bytes(output, chunk.nonce());
      bytes(output, chunk.ciphertext());
    })));
  }

  private static byte[] canonical(String signingKeyRef, Inventory inventory) {
    return encode(output -> {
      output.write("POS-RECOVERY-INVENTORY".getBytes(StandardCharsets.US_ASCII));
      output.writeInt(VERSION);
      bytes(output, signingKeyRef.getBytes(StandardCharsets.US_ASCII));
      uuid(output, inventory.recoverySetId());
      output.writeInt(inventory.objects().size());
      for (var object : inventory.objects()) {
        uuid(output, object.objectId());
        bytes(output, object.keyRef().getBytes(StandardCharsets.US_ASCII));
        output.writeInt(object.chunkDigests().size());
        for (var digest : object.chunkDigests()) {
          output.write(HexFormat.of().parseHex(digest));
        }
      }
    });
  }

  private static byte[] encode(Encoder encoder) {
    var buffer = new ByteArrayOutputStream();
    try (var output = new DataOutputStream(buffer)) {
      encoder.write(output);
      return buffer.toByteArray();
    } catch (IOException exception) {
      throw new IllegalStateException("In-memory inventory encoding failed");
    }
  }

  private static void uuid(DataOutputStream output, UUID id) throws IOException {
    output.writeLong(id.getMostSignificantBits());
    output.writeLong(id.getLeastSignificantBits());
  }

  private static void bytes(DataOutputStream output, byte[] bytes) throws IOException {
    output.writeInt(bytes.length);
    output.write(bytes);
  }

  private static byte[] sha256(byte[] bytes) {
    try {
      return MessageDigest.getInstance("SHA-256").digest(bytes);
    } catch (GeneralSecurityException exception) {
      throw new IllegalStateException("SHA-256 unavailable");
    }
  }

  private static void requireKeyRef(String keyRef) {
    if (keyRef == null || !keyRef.matches("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")) {
      throw new IllegalArgumentException("Invalid backup key reference");
    }
  }

  private static void requireDigest(String digest) {
    if (digest == null || !digest.matches("[0-9a-f]{64}")) {
      throw new IllegalArgumentException("Invalid inventory checksum");
    }
  }

  public record ObjectInventory(UUID objectId, String keyRef, List<String> chunkDigests) {

    public ObjectInventory {
      Objects.requireNonNull(objectId, "objectId");
      requireKeyRef(keyRef);
      Objects.requireNonNull(chunkDigests, "chunkDigests");
      if (chunkDigests.isEmpty() || chunkDigests.size() > MAX_CHUNKS) {
        throw new IllegalArgumentException("Invalid inventory chunk count");
      }
      chunkDigests = List.copyOf(chunkDigests);
      chunkDigests.forEach(BackupInventorySigner::requireDigest);
    }
  }

  public record Inventory(UUID recoverySetId, List<ObjectInventory> objects) {

    public Inventory {
      Objects.requireNonNull(recoverySetId, "recoverySetId");
      Objects.requireNonNull(objects, "objects");
      if (objects.isEmpty() || objects.size() > MAX_OBJECTS) {
        throw new IllegalArgumentException("Invalid inventory object count");
      }
      var sorted = new ArrayList<>(objects);
      var ids = new HashSet<UUID>();
      int count = 0;
      for (var object : sorted) {
        Objects.requireNonNull(object, "object");
        count += object.chunkDigests().size();
        if (!ids.add(object.objectId()) || count > MAX_CHUNKS) {
          throw new IllegalArgumentException("Duplicate object or excessive inventory size");
        }
      }
      sorted.sort(Comparator.comparing(object -> object.objectId().toString()));
      objects = List.copyOf(sorted);
    }
  }

  public static final class SignedInventory {

    private final int version;
    private final String signingKeyRef;
    private final Inventory inventory;
    private final byte[] signature;

    public SignedInventory(int version, String signingKeyRef, Inventory inventory, byte[] signature) {
      requireKeyRef(signingKeyRef);
      this.inventory = Objects.requireNonNull(inventory, "inventory");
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

    public Inventory inventory() {
      return inventory;
    }

    public byte[] signature() {
      return signature.clone();
    }
  }

  /** Construction is possible only after signature and independently pinned digest verification. */
  public static final class VerifiedInventory {

    private final Inventory inventory;

    private VerifiedInventory(Inventory inventory) {
      this.inventory = inventory;
    }

    public Inventory inventory() {
      return inventory;
    }
  }

  public enum FailureCode {
    INVALID_INVENTORY, KEY_UNAVAILABLE
  }

  public static final class InventoryException extends RuntimeException {

    private final FailureCode code;

    private InventoryException(FailureCode code) {
      super("Backup inventory verification failed: " + code);
      this.code = code;
    }

    public FailureCode code() {
      return code;
    }
  }

  @FunctionalInterface
  private interface Encoder {

    void write(DataOutputStream output) throws IOException;
  }
}