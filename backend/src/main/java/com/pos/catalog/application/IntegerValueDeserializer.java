package com.pos.catalog.application;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Day counts are JSON integers, never truncated decimals or coerced strings. */
public final class IntegerValueDeserializer extends ValueDeserializer<Integer> {

  @Override
  public Integer deserialize(JsonParser parser, DeserializationContext context) {
    if (!parser.hasToken(JsonToken.VALUE_NUMBER_INT)) {
      return context.reportInputMismatch(Integer.class, "An integer value is required");
    }
    return parser.getIntValue();
  }
}