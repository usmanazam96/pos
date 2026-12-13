package com.pos.inventory.application;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Exact decimal transport requires explicit JSON strings, without scalar coercion. */
public final class OpeningStringDeserializer extends ValueDeserializer<String> {
  @Override
  public String deserialize(JsonParser parser, DeserializationContext context) {
    if (!parser.hasToken(JsonToken.VALUE_STRING))
      return context.reportInputMismatch(String.class, "Opening value must be a JSON string");
    return parser.getString();
  }
}
