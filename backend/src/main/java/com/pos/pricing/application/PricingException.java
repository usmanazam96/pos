package com.pos.pricing.application;

public final class PricingException extends RuntimeException {

  private final String code;
  private final int status;

  public PricingException(String code, int status) {
    super("The pricing request could not be completed");
    this.code = code;
    this.status = status;
  }

  public String code() { return code; }

  public int status() { return status; }
}