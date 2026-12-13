package com.pos.catalog.domain;

/** Syntax and checksum only; this does not establish allocation, assignment or sale eligibility. */
public final class RetailBarcode {

  private RetailBarcode() {}

  public static Identity validate(String rawValue, String symbology) {
    int length = length(symbology);
    // No scanner profile is installed: never trim or guess prefixes/terminators.
    if (rawValue == null || rawValue.length() != length || !rawValue.matches("[0-9]+")) {
      throw new CatalogValidationException("INVALID_BARCODE_VALUE");
    }
    if (checkDigit(rawValue.substring(0, length - 1)) != rawValue.charAt(length - 1) - '0') {
      throw new CatalogValidationException("INVALID_CHECK_DIGIT");
    }
    return new Identity(symbology, rawValue, "0".repeat(14 - length) + rawValue);
  }

  public static Identity complete(String digits, String symbology) {
    int length = length(symbology);
    if (digits == null || digits.length() != length - 1 || !digits.matches("[0-9]+")) {
      throw new CatalogValidationException("INVALID_BARCODE_VALUE");
    }
    return validate(digits + checkDigit(digits), symbology);
  }

  private static int length(String symbology) {
    return switch (symbology == null ? "" : symbology) {
      case "EAN_13" -> 13;
      case "UPC_A" -> 12;
      default -> throw new CatalogValidationException("UNSUPPORTED_SYMBOLOGY");
    };
  }

  private static int checkDigit(String digits) {
    int sum = 0;
    int weight = 3;
    for (int index = digits.length() - 1; index >= 0; index--) {
      sum += (digits.charAt(index) - '0') * weight;
      weight = 4 - weight;
    }
    return (10 - sum % 10) % 10;
  }

  public record Identity(String symbology, String value, String canonicalGtin14) {}
}
