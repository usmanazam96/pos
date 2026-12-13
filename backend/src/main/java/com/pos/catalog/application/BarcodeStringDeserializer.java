package com.pos.catalog.application;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Barcode text cannot be coerced from numbers, which may have already lost leading zeros. */
public final class BarcodeStringDeserializer extends ValueDeserializer<String> {
  @Override
  public String deserialize(JsonParser parser, DeserializationContext context) {
    if (!parser.hasToken(JsonToken.VALUE_STRING)) {
      return context.reportInputMismatch(String.class, "Barcode text must be a JSON string");
    }
    return parser.getString();
  }
}
