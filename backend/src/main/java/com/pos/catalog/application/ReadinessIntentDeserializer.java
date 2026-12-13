package com.pos.catalog.application;
import tools.jackson.core.*;
import tools.jackson.databind.*;
public final class ReadinessIntentDeserializer extends ValueDeserializer<CatalogReadinessModels.Intent>{
  @Override public CatalogReadinessModels.Intent deserialize(JsonParser p,DeserializationContext c){if(p.hasToken(JsonToken.VALUE_STRING))try{return CatalogReadinessModels.Intent.valueOf(p.getString());}catch(IllegalArgumentException ignored){}return c.reportInputMismatch(CatalogReadinessModels.Intent.class,"Exact readiness intent required");}
}
