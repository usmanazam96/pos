package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.junit.jupiter.api.Test;

class VariantAttributesTest {

  @Test
  void signatureIgnoresInputKeyOrder() {
    var first = new LinkedHashMap<String, String>();
    first.put("size", "Large");
    first.put("color", "Blue");
    var second = new LinkedHashMap<String, String>();
    second.put("color", "Blue");
    second.put("size", "Large");

    var attributes = VariantAttributes.from(first);
    assertEquals(attributes.signature(), VariantAttributes.from(second).signature());
    assertEquals(Map.of("size", "Large", "color", "Blue"), attributes.values());
    assertTrue(attributes.signature().matches("[0-9a-f]{64}"));
  }

  @Test
  void identityUsesNfcOuterUnicodeTrimAndRootCaseWhileRetainingDisplayCase() {
    var previous = Locale.getDefault();
    try {
      Locale.setDefault(Locale.forLanguageTag("tr"));
      var attributes = VariantAttributes.from(Map.of("color", "\u00a0cafe\u0301\u2003", "model", " item "));
      var equivalent = VariantAttributes.from(Map.of("model", "ITEM", "color", "CAFÉ"));

      assertEquals(Map.of("color", "café", "model", "item"), attributes.values());
      assertEquals(equivalent.signature(), attributes.signature());
      assertEquals(
          VariantAttributes.from(Map.of("model", "\u0390")).signature(),
          VariantAttributes.from(Map.of("model", "\u0399\u0308\u0301")).signature());
    } finally { Locale.setDefault(previous); }
  }

  @Test
  void retainsUrduAndDoesNotTransliterate() {
    var attributes = VariantAttributes.from(Map.of("material", " کپاس ", "color", "نیلا"));

    assertEquals(Map.of("material", "کپاس", "color", "نیلا"), attributes.values());
    assertEquals(attributes.signature(), VariantAttributes.from(attributes.values()).signature());
    assertNotEquals(attributes.signature(), VariantAttributes.from(Map.of("material", "cotton", "color", "blue")).signature());
    assertNotEquals(
        VariantAttributes.from(Map.of("color", "é")).signature(),
        VariantAttributes.from(Map.of("color", "e")).signature());
  }

  @Test
  void delimiterContentCannotChangeAttributeFraming() {
    var first = VariantAttributes.from(Map.of("color", "red|size=large", "size", "small"));
    var second = VariantAttributes.from(Map.of("color", "red", "size", "large|size=small"));

    assertNotEquals(first.signature(), second.signature());
    assertNotEquals(
        VariantAttributes.from(Map.of("color", "red|size=small")).signature(),
        VariantAttributes.from(Map.of("color", "red", "size", "small")).signature());
  }

  @Test
  void differentKeysValuesAndInternalWhitespaceRemainDistinct() {
    var attributes = VariantAttributes.from(Map.of("color", "red"));

    assertNotEquals(attributes.signature(), VariantAttributes.from(Map.of("color", "blue")).signature());
    assertNotEquals(attributes.signature(), VariantAttributes.from(Map.of("size", "red")).signature());
    assertNotEquals(
        VariantAttributes.from(Map.of("model", "A B")).signature(),
        VariantAttributes.from(Map.of("model", "A  B")).signature());
    assertNotEquals(
        VariantAttributes.from(Map.of("model", "A B")).signature(),
        VariantAttributes.from(Map.of("model", "AB")).signature());
    assertEquals("A  B", VariantAttributes.from(Map.of("model", " A  B ")).values().get("model"));
  }

  @Test
  void emptyAttributesIdentifyTheDefaultVariant() {
    var attributes = VariantAttributes.from(Map.of());

    assertEquals(Map.of(), attributes.values());
    assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", attributes.signature());
    assertEquals(attributes.signature(), VariantAttributes.from(new HashMap<>()).signature());
    assertNotEquals(attributes.signature(), VariantAttributes.from(Map.of("size", "default")).signature());
    assertThrows(UnsupportedOperationException.class, () -> attributes.values().put("size", "large"));
  }

  @Test
  void acceptsAllFiveKeysAndPlainTextAtTheNormalizedLengthLimit() {
    var attributes = VariantAttributes.from(Map.of(
        "size", "x".repeat(100),
        "color", " " + "e\u0301".repeat(100) + "\u2003",
        "material", "ß".repeat(100),
        "model", "<b>not HTML</b>",
        "capacity", "\ud83d\ude00".repeat(50)));

    assertEquals(5, attributes.values().size());
    assertEquals("x".repeat(100), attributes.values().get("size"));
    assertEquals("é".repeat(100), attributes.values().get("color"));
    assertEquals("ß".repeat(100), attributes.values().get("material"));
    assertEquals("<b>not HTML</b>", attributes.values().get("model"));
    assertEquals("\ud83d\ude00".repeat(50), attributes.values().get("capacity"));
    assertEquals(
        VariantAttributes.from(Map.of("material", "SS".repeat(50))).signature(),
        VariantAttributes.from(Map.of("material", "ß".repeat(50))).signature());
  }

  @Test
  void rejectsNullMapUnknownOrNullKeysAndTooManyAttributes() {
    assertInvalid(null);
    for (String key : new String[] {"Size", "COLOR", "colour", " size", "size ", "finish", ""}) {
      assertInvalid(Map.of(key, "value"));
    }
    var nullKey = new HashMap<String, String>();
    nullKey.put(null, "value");
    assertInvalid(nullKey);
    assertInvalid(Map.of(
        "size", "large", "color", "blue", "material", "cotton",
        "model", "standard", "capacity", "1L", "finish", "matte"));
  }

  @Test
  void rejectsNullBlankOverlongControlAndMalformedUnicodeValuesWithSafeErrors() {
    for (String value : new String[] {
        null, "", " ", "\u00a0\u2003", "x".repeat(101), "\ud83d\ude00".repeat(51),
        "\nred", "red\t", "a\u0000b", "a\u007fb", "a\u0085b",
        "\ud800", "\udc00", "a\ud800b", "a\udc00b"}) {
      var values = new HashMap<String, String>();
      values.put("color", value);
      assertInvalid(values);
    }
  }

  @Test
  void valuesAreDefensivelyCopiedAndImmutable() {
    var source = new HashMap<>(Map.of("color", " Blue "));
    var attributes = VariantAttributes.from(source);
    var signature = attributes.signature();
    source.put("color", "Red");
    source.put("size", "Large");
    source.clear();

    assertEquals(Map.of("color", "Blue"), attributes.values());
    assertEquals(signature, attributes.signature());
    assertThrows(UnsupportedOperationException.class, () -> attributes.values().put("size", "Large"));
    assertThrows(UnsupportedOperationException.class, () -> attributes.values().clear());
    assertThrows(UnsupportedOperationException.class,
        () -> attributes.values().entrySet().iterator().next().setValue("Red"));
    assertEquals("VariantAttributes[redacted]", attributes.toString());
  }

  private static void assertInvalid(Map<String, String> values) {
    var exception = assertThrows(CatalogValidationException.class, () -> VariantAttributes.from(values));
    assertEquals("INVALID_VARIANT_ATTRIBUTES", exception.code());
    assertEquals("The catalog input is invalid", exception.getMessage());
    assertNull(exception.getCause());
  }
}