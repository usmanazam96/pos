package com.pos.pricing.domain;

public final class PricingValidationException extends IllegalArgumentException {

  private final String code;

  public PricingValidationException(String code) {
    super("The pricing input is invalid");
    this.code = code;
  }

  public String code() { return code; }
}