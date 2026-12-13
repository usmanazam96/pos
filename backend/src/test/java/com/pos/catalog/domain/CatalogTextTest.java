package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CatalogTextTest {

  @Test
  void identityUsesNfcUnicodeTrimAndLocaleIndependentCaseWithoutTransliteration() {
    assertEquals("CAFÉ", CatalogText.identity("\u00a0cafe\u0301\u2003"));
    assertEquals("اوزار-1", CatalogText.identity(" اوزار-1 "));
    var previous = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr"));
      assertEquals("ITEM", CatalogText.identity("item"));
    } finally { Locale.setDefault(previous); }
  }

  @Test
  void rejectsMissingOverlongControlWhitespaceAndMalformedIdentities() {
    for (String value : new String[] {null, "", " ", "a b", "a\u00a0b", "a\u200fb", "a\n", "\ud800", "x".repeat(65)}) {
      assertThrows(CatalogValidationException.class, () -> CatalogText.identity(value));
    }
    assertThrows(CatalogValidationException.class, () -> CatalogText.identity("ß".repeat(33)));
    assertEquals("X".repeat(64), CatalogText.identity("x".repeat(64)));
  }

  @Test
  void namesAreBoundedAllowlistedAndDefensivelyCopied() {
    var source = new HashMap<>(Map.of("ur", " نام ", "en", " Name "));
    var names = CatalogText.names(source);
    source.clear();
    assertEquals(Map.of("en", "Name", "ur", "نام"), names);
    assertThrows(UnsupportedOperationException.class, () -> names.clear());
    assertThrows(CatalogValidationException.class, () -> CatalogText.names(Map.of("fr", "Nom")));
    assertThrows(CatalogValidationException.class, () -> CatalogText.names(Map.of()));
    assertThrows(CatalogValidationException.class, () -> CatalogText.names(null));
    assertThrows(CatalogValidationException.class, () -> CatalogText.names(Map.of("en", "x".repeat(201))));
  }

  @Test
  void optionalDescriptionIsPlainTextAndDoesNotInterpretMarkup() {
    assertEquals("", CatalogText.text(null, 4000, false));
    assertEquals("<b>not HTML</b>", CatalogText.text("<b>not HTML</b>", 4000, false));
    assertEquals("x".repeat(4000), CatalogText.text("x".repeat(4000), 4000, false));
    assertThrows(CatalogValidationException.class, () -> CatalogText.text("x".repeat(4001), 4000, false));
    assertThrows(CatalogValidationException.class, () -> CatalogText.text("a\u0000b", 4000, false));
  }
}