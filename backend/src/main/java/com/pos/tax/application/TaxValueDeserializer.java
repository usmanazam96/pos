package com.pos.tax.application;

import com.pos.tax.domain.TaxPolicy.*;
import java.math.RoundingMode;
import java.time.Instant;
import tools.jackson.core.*;
import tools.jackson.databind.*;

public abstract class TaxValueDeserializer<T extends Enum<T>> extends ValueDeserializer<T> {
  private final Class<T> type;
  protected TaxValueDeserializer(Class<T> type){this.type=type;}
  @Override public T deserialize(JsonParser p,DeserializationContext c){
    if(p.hasToken(JsonToken.VALUE_STRING))try{return Enum.valueOf(type,p.getString());}catch(IllegalArgumentException ignored){}
    return c.reportInputMismatch(type,"Exact tax policy enum name required");
  }
  public static final class ModeValue extends TaxValueDeserializer<Mode>{public ModeValue(){super(Mode.class);}}
  public static final class BasisValue extends TaxValueDeserializer<Basis>{public BasisValue(){super(Basis.class);}}
  public static final class RoundingValue extends TaxValueDeserializer<RoundingMode>{public RoundingValue(){super(RoundingMode.class);}}
  public static final class ScaleValue extends ValueDeserializer<Integer>{
    @Override public Integer deserialize(JsonParser p,DeserializationContext c){
      if(!p.hasToken(JsonToken.VALUE_NUMBER_INT))return c.reportInputMismatch(Integer.class,"Integer currency scale required");return p.getIntValue();
    }
  }
  public static final class VersionValue extends ValueDeserializer<Long>{
    @Override public Long deserialize(JsonParser p,DeserializationContext c){
      if(!p.hasToken(JsonToken.VALUE_NUMBER_INT))return c.reportInputMismatch(Long.class,"Integer version required");return p.getLongValue();
    }
  }
  public static final class InstantValue extends ValueDeserializer<Instant>{
    @Override public Instant deserialize(JsonParser p,DeserializationContext c){
      if(p.hasToken(JsonToken.VALUE_STRING))try{return Instant.parse(p.getString());}catch(java.time.DateTimeException ignored){}
      return c.reportInputMismatch(Instant.class,"ISO instant string required");
    }
  }
}
