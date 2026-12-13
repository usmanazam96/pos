package com.pos.catalog.domain;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class RetailBarcodeTest {

  @ParameterizedTest
  @CsvSource({"629104150021,EAN_13,6291041500213", "03600029145,UPC_A,036000291452",
      "003600029145,EAN_13,0036000291452", "400638133393,EAN_13,4006381333931", "00000000000,UPC_A,000000000000"})
  void calculatesKnownCheckDigitsWithoutChangingSuppliedDigits(String digits, String format, String expected) {
    var completed = RetailBarcode.complete(digits, format);
    assertEquals(expected, completed.value());
    assertEquals(RetailBarcode.validate(expected, format), completed);
    assertEquals(digits, completed.value().substring(0, completed.value().length() - 1));
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" 03600029145", "03600029145 ", "03600029145\n", "0360002914", "036000291452", "٠٣٦٠٠٠٢٩١٤٥", "0360002914A"})
  void completionRejectsMalformedOrAlreadyCompleteNumbers(String value) {
    assertEquals("INVALID_BARCODE_VALUE", assertThrows(CatalogValidationException.class,
        () -> RetailBarcode.complete(value, "UPC_A")).code());
  }

  @Test
  void completionRejectsUnknownFormatAndDoesNotInferOneFromLength() {
    assertEquals("UNSUPPORTED_SYMBOLOGY", assertThrows(CatalogValidationException.class,
        () -> RetailBarcode.complete("03600029145", null)).code());
    assertEquals("INVALID_BARCODE_VALUE", assertThrows(CatalogValidationException.class,
        () -> RetailBarcode.complete("03600029145", "EAN_13")).code());
  }

  @ParameterizedTest
  @CsvSource({"6291041500213,EAN_13,06291041500213", "036000291452,UPC_A,00036000291452",
      "0036000291452,EAN_13,00036000291452", "4006381333931,EAN_13,04006381333931"})
  void validatesKnownVectorsAndPreservesLeadingZeros(String value, String symbology, String canonical) {
    var result = RetailBarcode.validate(value, symbology);
    assertEquals(value, result.value());
    assertEquals(canonical, result.canonicalGtin14());
    assertEquals(symbology, result.symbology());
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {" 036000291452", "036000291452 ", "036000291452\n", "03600029145",
      "0360002914520", "٠٣٦٠٠٠٢٩١٤٥٢", "03600029145A", "]E0036000291452"})
  void rejectsMalformedInputsWithoutGuessingScannerConfiguration(String value) {
    assertEquals("INVALID_BARCODE_VALUE", assertThrows(CatalogValidationException.class,
        () -> RetailBarcode.validate(value, "UPC_A")).code());
  }

  @Test
  void rejectsEverySingleDigitCorruptionOfValidCode() {
    var value = "6291041500213";
    for (int index = 0; index < value.length(); index++) {
      for (char digit = '0'; digit <= '9'; digit++) {
        if (digit == value.charAt(index)) continue;
        var changed = value.substring(0, index) + digit + value.substring(index + 1);
        assertEquals("INVALID_CHECK_DIGIT", assertThrows(CatalogValidationException.class,
            () -> RetailBarcode.validate(changed, "EAN_13")).code());
      }
    }
  }

  @ParameterizedTest
  @NullAndEmptySource
  @ValueSource(strings = {"CODE_128", "GS1_128", "QR", "ean_13"})
  void rejectsUnsupportedFormats(String symbology) {
    assertEquals("UNSUPPORTED_SYMBOLOGY", assertThrows(CatalogValidationException.class,
        () -> RetailBarcode.validate("6291041500213", symbology)).code());
  }
}
