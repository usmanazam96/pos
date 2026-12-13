package com.pos.catalog.application;

import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Maintained search text is explicit JSON text, never a coerced number or boolean. */
public final class SearchAliasStringDeserializer extends ValueDeserializer<String> {
  @Override
  public String deserialize(JsonParser parser, DeserializationContext context) {
    if (!parser.hasToken(JsonToken.VALUE_STRING)) return context.reportInputMismatch(String.class, "Search alias text must be a JSON string");
    return parser.getString();
  }
}
