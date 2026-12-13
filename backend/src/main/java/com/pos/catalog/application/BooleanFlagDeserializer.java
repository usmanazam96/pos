package com.pos.catalog.application;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Explicit mapping flags must be JSON booleans, not coerced strings or numbers. */
public final class BooleanFlagDeserializer extends ValueDeserializer<Boolean> {

  @Override
  public Boolean deserialize(JsonParser parser, DeserializationContext context) {
    if (!parser.hasToken(JsonToken.VALUE_TRUE) && !parser.hasToken(JsonToken.VALUE_FALSE)) {
      return context.reportInputMismatch(Boolean.class, "A boolean flag is required");
    }
    return parser.hasToken(JsonToken.VALUE_TRUE);
  }
}