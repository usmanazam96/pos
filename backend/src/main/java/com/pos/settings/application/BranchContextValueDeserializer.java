package com.pos.settings.application;

import java.time.Instant;
import tools.jackson.core.*;
import tools.jackson.databind.*;

public final class BranchContextValueDeserializer {
  private BranchContextValueDeserializer() {}
  public static final class TextValue extends ValueDeserializer<String>{
    @Override public String deserialize(JsonParser p,DeserializationContext c){if(!p.hasToken(JsonToken.VALUE_STRING))return c.reportInputMismatch(String.class,"Branch context text must be a JSON string");return p.getString();}
  }
  public static final class ScaleValue extends ValueDeserializer<Integer>{
    @Override public Integer deserialize(JsonParser p,DeserializationContext c){if(!p.hasToken(JsonToken.VALUE_NUMBER_INT))return c.reportInputMismatch(Integer.class,"Integer currency scale required");return p.getIntValue();}
  }
  public static final class InstantValue extends ValueDeserializer<Instant>{
    @Override public Instant deserialize(JsonParser p,DeserializationContext c){
      if(p.hasToken(JsonToken.VALUE_STRING))try{return Instant.parse(p.getString());}catch(java.time.DateTimeException ignored){}
      return c.reportInputMismatch(Instant.class,"ISO instant string required");
    }
  }
}
