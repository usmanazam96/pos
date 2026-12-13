package com.pos.catalog.domain;

import java.text.Normalizer;
import java.util.Locale;

/** Frozen version-one normalization for catalog-name discovery. */
public final class CatalogSearchTextV1 {

  private CatalogSearchTextV1() {}

  public static String normalize(String value) {
    if (value == null || value.codePoints().anyMatch(CatalogSearchTextV1::invalidCodePoint)) {
      throw new CatalogValidationException("INVALID_CATALOG_INPUT");
    }
    var nfc = Normalizer.normalize(value, Normalizer.Form.NFC);
    var collapsed = new StringBuilder(nfc.length());
    var separator = false;
    for (var offset = 0; offset < nfc.length();) {
      var codePoint = nfc.codePointAt(offset);
      offset += Character.charCount(codePoint);
      if (Character.isWhitespace(codePoint) || Character.isSpaceChar(codePoint)) {
        separator = !collapsed.isEmpty();
      } else {
        if (separator) { collapsed.append(' '); }
        collapsed.appendCodePoint(codePoint);
        separator = false;
      }
    }
    return Normalizer.normalize(collapsed.toString().toLowerCase(Locale.ROOT), Normalizer.Form.NFC);
  }

  private static boolean invalidCodePoint(int codePoint) {
    return Character.isISOControl(codePoint) || (codePoint >= 0xD800 && codePoint <= 0xDFFF);
  }
}
