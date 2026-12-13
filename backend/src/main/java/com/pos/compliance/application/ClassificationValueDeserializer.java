package com.pos.compliance.application;

import com.pos.compliance.application.ComplianceClassificationModels.Applicability;
import java.time.Instant;
import tools.jackson.core.*;
import tools.jackson.databind.*;

/** Exact config tokens only; never coerce ordinals, epoch numbers or scalar text. */
public final class ClassificationValueDeserializer {
  private ClassificationValueDeserializer() {}
  public static final class TextValue extends ValueDeserializer<String>{
    @Override public String deserialize(JsonParser p,DeserializationContext c){if(!p.hasToken(JsonToken.VALUE_STRING))return c.reportInputMismatch(String.class,"Classification text must be a JSON string");return p.getString();}
  }
  public static final class VersionValue extends ValueDeserializer<Long>{
    @Override public Long deserialize(JsonParser p,DeserializationContext c){if(!p.hasToken(JsonToken.VALUE_NUMBER_INT))return c.reportInputMismatch(Long.class,"Integer product version required");return p.getLongValue();}
  }
  public static final class InstantValue extends ValueDeserializer<Instant>{
    @Override public Instant deserialize(JsonParser p,DeserializationContext c){
      if(p.hasToken(JsonToken.VALUE_STRING))try{return Instant.parse(p.getString());}catch(java.time.DateTimeException ignored){}
      return c.reportInputMismatch(Instant.class,"ISO instant string required");
    }
  }
  public static final class ApplicabilityValue extends ValueDeserializer<Applicability>{
    @Override public Applicability deserialize(JsonParser p,DeserializationContext c){
      if(p.hasToken(JsonToken.VALUE_STRING))try{return Applicability.valueOf(p.getString());}catch(IllegalArgumentException ignored){}
      return c.reportInputMismatch(Applicability.class,"Explicit applicability enum name required");
    }
  }
}
