package com.pos.catalog.application;

import com.pos.access.application.BrowserActor;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.UUID;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

@Component
public final class CatalogSearchCursor {

  private static final int CURSOR_VERSION = 1;
  private static final Duration LIFETIME = Duration.ofMinutes(30);
  private static final int MAX_TOKEN_LENGTH = 4096;
  private static final int MAX_SORT_KEY_BYTES = 2048;

  private final byte[] secret;
  private final Clock clock;

  public CatalogSearchCursor() {
    this(Clock.systemUTC(), randomSecret());
  }

  CatalogSearchCursor(Clock clock, byte[] secret) {
    this.clock = clock;
    this.secret = secret.clone();
  }

  public record SortTuple(
      int matchClass,
      int similarityScore,
      String sortNameKey,
      UUID productId,
      UUID subjectId,
      String subjectKind) {}

  public String write(BrowserActor actor, String binding, SortTuple tuple) {
    try {
      var payloadBytes = new ByteArrayOutputStream();
      try (var payload = new DataOutputStream(payloadBytes)) {
        payload.writeInt(CURSOR_VERSION);
        writeUuid(payload, actor.businessId());
        writeUuid(payload, actor.userId());
        writeNullableUuid(payload, actor.activeBranchId());
        payload.writeLong(actor.authorizationEpoch());
        writeString(payload, binding, 128);
        payload.writeLong(clock.instant().getEpochSecond());
        payload.writeInt(tuple.matchClass());
        payload.writeInt(tuple.similarityScore());
        writeString(payload, tuple.sortNameKey(), MAX_SORT_KEY_BYTES);
        writeUuid(payload, tuple.productId());
        writeUuid(payload, tuple.subjectId());
        writeString(payload, tuple.subjectKind(), 16);
      }
      var bytes = payloadBytes.toByteArray();
      var encoder = Base64.getUrlEncoder().withoutPadding();
      var token = encoder.encodeToString(bytes) + "." + encoder.encodeToString(sign(bytes));
      if (token.length() > MAX_TOKEN_LENGTH) { throw new IllegalArgumentException(); }
      return token;
    } catch (IOException exception) {
      throw new IllegalStateException("Catalog search cursor could not be encoded");
    }
  }

  public SortTuple read(String token, BrowserActor actor, String binding) {
    try {
      if (token == null || token.length() > MAX_TOKEN_LENGTH) { throw new IllegalArgumentException(); }
      var parts = token.split("\\.", -1);
      if (parts.length != 2) { throw new IllegalArgumentException(); }
      var decoder = Base64.getUrlDecoder();
      var payloadBytes = decoder.decode(parts[0]);
      var signature = decoder.decode(parts[1]);
      if (!MessageDigest.isEqual(sign(payloadBytes), signature)) { throw new IllegalArgumentException(); }
      try (var payload = new DataInputStream(new ByteArrayInputStream(payloadBytes))) {
        if (payload.readInt() != CURSOR_VERSION
            || !actor.businessId().equals(readUuid(payload))
            || !actor.userId().equals(readUuid(payload))
            || !java.util.Objects.equals(actor.activeBranchId(), readNullableUuid(payload))
            || actor.authorizationEpoch() != payload.readLong()
            || !binding.equals(readString(payload, 128))) {
          throw new IllegalArgumentException();
        }
        var issuedAt = Instant.ofEpochSecond(payload.readLong());
        var now = clock.instant();
        if (issuedAt.isAfter(now) || !issuedAt.isAfter(now.minus(LIFETIME))) { throw new IllegalArgumentException(); }
        var matchClass = payload.readInt();
        var similarityScore = payload.readInt();
        var nameKey = readString(payload, MAX_SORT_KEY_BYTES);
        var productId = readUuid(payload);
        var subjectId = readUuid(payload);
        var subjectKind = readString(payload, 16);
        if (payload.available() != 0 || matchClass < 1 || matchClass > 7 || similarityScore < 0
            || similarityScore > 1_000_000 || (!subjectKind.equals("PRODUCT") && !subjectKind.equals("VARIANT"))) {
          throw new IllegalArgumentException();
        }
        return new SortTuple(matchClass, similarityScore, nameKey, productId, subjectId, subjectKind);
      }
    } catch (IOException | RuntimeException exception) {
      throw new CatalogException("INVALID_CURSOR", 400);
    }
  }

  public static String binding(String normalizedQuery, String skuIdentity, String partNumberQuery, UUID categoryId,
      UUID manufacturerId, UUID brandId, int limit) {
    try {
      var values = new ByteArrayOutputStream();
      try (var output = new DataOutputStream(values)) {
        output.writeInt(2);
        writeString(output, normalizedQuery, 4096);
        writeNullableString(output, skuIdentity, 256);
        writeString(output, partNumberQuery, 4096);
        writeNullableUuid(output, categoryId);
        writeNullableUuid(output, manufacturerId);
        writeNullableUuid(output, brandId);
        output.writeInt(limit);
        writeString(output, "CATALOG", 16);
        writeString(output, "DRAFT", 16);
        output.writeInt(1);
        output.writeInt(1);
        output.writeInt(30);
      }
      return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(values.toByteArray()));
    } catch (Exception exception) {
      throw new IllegalStateException("Catalog search query binding could not be created");
    }
  }

  private byte[] sign(byte[] payload) {
    try {
      var mac = Mac.getInstance("HmacSHA256");
      mac.init(new SecretKeySpec(secret, "HmacSHA256"));
      return mac.doFinal(payload);
    } catch (java.security.GeneralSecurityException exception) {
      throw new IllegalStateException("Catalog search cursor authentication is unavailable");
    }
  }

  private static void writeUuid(DataOutputStream output, UUID value) throws IOException {
    output.writeLong(value.getMostSignificantBits());
    output.writeLong(value.getLeastSignificantBits());
  }

  private static UUID readUuid(DataInputStream input) throws IOException {
    return new UUID(input.readLong(), input.readLong());
  }

  private static void writeNullableUuid(DataOutputStream output, UUID value) throws IOException {
    output.writeBoolean(value != null);
    if (value != null) { writeUuid(output, value); }
  }

  private static UUID readNullableUuid(DataInputStream input) throws IOException {
    return input.readBoolean() ? readUuid(input) : null;
  }

  private static void writeNullableString(DataOutputStream output, String value, int maximumBytes) throws IOException {
    output.writeBoolean(value != null);
    if (value != null) { writeString(output, value, maximumBytes); }
  }

  private static void writeString(DataOutputStream output, String value, int maximumBytes) throws IOException {
    var bytes = value.getBytes(StandardCharsets.UTF_8);
    if (bytes.length > maximumBytes) { throw new IllegalArgumentException(); }
    output.writeInt(bytes.length);
    output.write(bytes);
  }

  private static String readString(DataInputStream input, int maximumBytes) throws IOException {
    var length = input.readInt();
    if (length < 0 || length > maximumBytes) { throw new IllegalArgumentException(); }
    var bytes = input.readNBytes(length);
    if (bytes.length != length) { throw new IllegalArgumentException(); }
    return new String(bytes, StandardCharsets.UTF_8);
  }

  private static byte[] randomSecret() {
    var value = new byte[32];
    new SecureRandom().nextBytes(value);
    return value;
  }
}
