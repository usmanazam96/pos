package com.pos.catalog.application;

import com.pos.catalog.domain.TrackingPolicy.BaseKind;
import com.pos.catalog.domain.TrackingPolicy.TrackingMode;
import tools.jackson.core.JsonParser;
import tools.jackson.core.JsonToken;
import tools.jackson.databind.DeserializationContext;
import tools.jackson.databind.ValueDeserializer;

/** Tracking inputs use exact enum names, never Jackson ordinal or scalar coercion. */
public abstract class TrackingEnumDeserializer<T extends Enum<T>> extends ValueDeserializer<T> {

  private final Class<T> type;

  protected TrackingEnumDeserializer(Class<T> type) {
    this.type = type;
  }

  @Override
  public T deserialize(JsonParser parser, DeserializationContext context) {
    if (parser.hasToken(JsonToken.VALUE_STRING)) {
      try {
        return Enum.valueOf(type, parser.getString());
      } catch (IllegalArgumentException ignored) {
        // Keep submitted input out of diagnostics.
      }
    }
    return context.reportInputMismatch(type, "An exact tracking enum name is required");
  }

  public static final class BaseKindValue extends TrackingEnumDeserializer<BaseKind> {
    public BaseKindValue() { super(BaseKind.class); }
  }

  public static final class TrackingModeValue extends TrackingEnumDeserializer<TrackingMode> {
    public TrackingModeValue() { super(TrackingMode.class); }
  }
}