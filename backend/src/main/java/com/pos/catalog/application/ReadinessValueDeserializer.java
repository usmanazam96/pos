package com.pos.catalog.application;

import java.time.Instant;
import tools.jackson.core.*;
import tools.jackson.databind.*;

public final class ReadinessValueDeserializer {
  private ReadinessValueDeserializer() {}
  public static final class TextValue extends ValueDeserializer<String>{
    @Override public String deserialize(JsonParser p,DeserializationContext c){if(!p.hasToken(JsonToken.VALUE_STRING))return c.reportInputMismatch(String.class,"Readiness text must be a JSON string");return p.getString();}
  }
  public static final class VersionValue extends ValueDeserializer<Long>{
    @Override public Long deserialize(JsonParser p,DeserializationContext c){if(!p.hasToken(JsonToken.VALUE_NUMBER_INT))return c.reportInputMismatch(Long.class,"Integer coverage version required");return p.getLongValue();}
  }
  public static final class InstantValue extends ValueDeserializer<Instant>{
    @Override public Instant deserialize(JsonParser p,DeserializationContext c){
      if(p.hasToken(JsonToken.VALUE_STRING))try{return Instant.parse(p.getString());}catch(java.time.DateTimeException ignored){}
      return c.reportInputMismatch(Instant.class,"ISO instant string required");
    }
  }
}
