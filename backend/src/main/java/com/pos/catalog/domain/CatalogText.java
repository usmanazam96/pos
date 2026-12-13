package com.pos.catalog.domain;

import java.text.Normalizer;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/** Version-one identity policy: NFC, outer Unicode whitespace removed, locale-independent case. */
public final class CatalogText {

  private CatalogText() {}

  public static String text(String value, int maximum, boolean required) {
    if (value == null) {
      if (required) { throw invalid(); }
      return "";
    }
    if (value.codePoints().anyMatch(c -> Character.isISOControl(c) || (c >= 0xD800 && c <= 0xDFFF))) {
      throw invalid();
    }
    var normalized = Normalizer.normalize(value, Normalizer.Form.NFC)
        .replaceAll("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$", "");
    if (normalized.length() > maximum || (required && normalized.isEmpty())
        || normalized.codePoints().anyMatch(c -> Character.isISOControl(c)
            || (c >= 0xD800 && c <= 0xDFFF))) {
      throw invalid();
    }
    return normalized;
  }

  public static String identity(String value) {
    var normalized = text(value, 64, true).toUpperCase(Locale.ROOT);
    if (normalized.length() > 64 || normalized.codePoints().anyMatch(c ->
        Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.getType(c) == Character.FORMAT)) {
      throw invalid();
    }
    return normalized;
  }

  /** Optional note paragraphs: preserve line feeds, normalize CRLF, reject other controls. */
  public static String multilineText(String value, int maximum) {
    if (value == null) throw invalid();
    var normalized = Normalizer.normalize(value.replace("\r\n", "\n"), Normalizer.Form.NFC)
        .replaceAll("^[\\p{Z}\\s]+|[\\p{Z}\\s]+$", "");
    if (normalized.length() > maximum || value.replace("\r\n", "\n").codePoints().anyMatch(c ->
        (Character.isISOControl(c) && c != '\n') || (c >= 0xD800 && c <= 0xDFFF))) throw invalid();
    return normalized;
  }

  public static Map<String, String> names(Map<String, String> values) {
    if (values == null || values.isEmpty() || values.size() > 2) { throw invalid(); }
    var result = new TreeMap<String, String>();
    values.forEach((language, value) -> {
      if (!"en".equals(language) && !"ur".equals(language)) { throw invalid(); }
      result.put(language, text(value, 200, true));
    });
    return Map.copyOf(result);
  }

  private static CatalogValidationException invalid() {
    return new CatalogValidationException("INVALID_CATALOG_INPUT");
  }
}
