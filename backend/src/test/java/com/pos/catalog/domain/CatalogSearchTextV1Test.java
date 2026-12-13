package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.Locale;
import org.junit.jupiter.api.Test;

class CatalogSearchTextV1Test {

  @Test
  void normalizesNfcWhitespaceAndCaseWithoutChangingIdentityPolicy() {
    assertEquals("café beans", CatalogSearchTextV1.normalize("\u00a0Cafe\u0301\u2003Beans\u3000"));
    assertEquals("000abc", CatalogSearchTextV1.normalize("000ABC"));
    assertEquals("000ABC", CatalogText.identity("000abc"));
  }

  @Test
  void preservesUrduJoinersAndSupplementaryCharactersWithoutTransliteration() {
    var name = "اوزار\u200cنام 𝟘";
    assertEquals(name, CatalogSearchTextV1.normalize(name));
  }

  @Test
  void lowercasesIndependentlyOfDefaultLocaleAndRenormalizesExpansions() {
    var previous = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr"));
      assertEquals("i", CatalogSearchTextV1.normalize("I"));
      assertEquals("i\u0307", CatalogSearchTextV1.normalize("İ"));
    } finally {
      Locale.setDefault(previous);
    }
  }

  @Test
  void returnsEmptyForBlankSearchInputAndRejectsControlsOrMalformedSurrogates() {
    assertEquals("", CatalogSearchTextV1.normalize(" \u00a0\u2003"));
    for (var value : new String[] {null, "a\u0000b", "a\nb", "\ud800", "\udc00"}) {
      assertThrows(CatalogValidationException.class, () -> CatalogSearchTextV1.normalize(value));
    }
  }
}
