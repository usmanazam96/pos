package com.pos.catalog.domain;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.Normalizer;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Immutable display attributes and canonical variant identity. Empty attributes identify the default
 * variant. Identity ignores value case, outer Unicode whitespace and canonical Unicode differences,
 * but preserves internal whitespace and never transliterates.
 */
public final class VariantAttributes {

  private static final Set<String> ALLOWED_KEYS = Set.of("size", "color", "material", "model", "capacity");

  private final Map<String, String> values;
  private final String signature;

  private VariantAttributes(Map<String, String> values, String signature) {
    this.values = Map.copyOf(values);
    this.signature = signature;
  }

  /** Validates exact, case-sensitive keys and required plain-text values of at most 100 UTF-16 units. */
  public static VariantAttributes from(Map<String, String> values) {
    if (values == null || values.size() > ALLOWED_KEYS.size()) { throw invalid(); }
    var normalized = new TreeMap<String, String>();
    for (var entry : values.entrySet()) {
      var key = entry.getKey();
      if (key == null || !ALLOWED_KEYS.contains(key)) { throw invalid(); }
      try {
        normalized.put(key, CatalogText.text(entry.getValue(), 100, true));
      } catch (CatalogValidationException exception) {
        throw invalid();
      }
    }
    return new VariantAttributes(normalized, signatureOf(normalized));
  }

  /** Returns an immutable defensive copy with NFC, outer-trimmed values retaining display case. */
  public Map<String, String> values() {
    return values;
  }

  /** Returns the lowercase hexadecimal SHA-256 identity, independent of input map iteration order. */
  public String signature() {
    return signature;
  }

  @Override
  public String toString() {
    return "VariantAttributes[redacted]";
  }

  private static String signatureOf(TreeMap<String, String> values) {
    try {
      var digest = MessageDigest.getInstance("SHA-256");
      for (var entry : values.entrySet()) {
        frame(digest, entry.getKey());
        frame(digest, Normalizer.normalize(entry.getValue().toUpperCase(Locale.ROOT), Normalizer.Form.NFC));
      }
      return HexFormat.of().formatHex(digest.digest());
    } catch (NoSuchAlgorithmException exception) {
      throw new IllegalStateException("SHA-256 is unavailable", exception);
    }
  }

  // Sorted key/value pairs, each framed by its four-byte big-endian UTF-8 byte length.
  private static void frame(MessageDigest digest, String value) {
    var bytes = value.getBytes(StandardCharsets.UTF_8);
    digest.update(ByteBuffer.allocate(Integer.BYTES).putInt(bytes.length).array());
    digest.update(bytes);
  }

  private static CatalogValidationException invalid() {
    return new CatalogValidationException("INVALID_VARIANT_ATTRIBUTES");
  }
}