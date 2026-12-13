package com.pos.catalog.application;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Administrative names and reasons require explicit JSON text. */
public final class MasterNameStringDeserializer extends ValueDeserializer<String> {
  @Override
  public String deserialize(JsonParser parser, DeserializationContext context) {
    if (!parser.hasToken(JsonToken.VALUE_STRING)) return context.reportInputMismatch(String.class, "Master name fields must be JSON strings");
    return parser.getString();
  }
}
