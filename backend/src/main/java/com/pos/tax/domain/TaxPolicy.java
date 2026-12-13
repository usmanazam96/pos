package com.pos.tax.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import java.util.Objects;

/** Generic arithmetic only. Approval, jurisdiction applicability and payment verification are owner responsibilities. */
public record TaxPolicy(Mode mode, Basis basis, int currencyScale, RoundingMode rounding,
    Map<Tender, BigDecimal> rates) {
  public enum Mode { DISABLED, CONFIGURED }
  public enum Basis { EXCLUSIVE, INCLUSIVE }
  public enum Tender { CASH, CARD, ONLINE }
  public record Quote(String net, String tax, String gross, String ratePercent, Tender tender) {}
  public TaxPolicy {
    Objects.requireNonNull(mode); Objects.requireNonNull(basis); Objects.requireNonNull(rounding);
    if (currencyScale < 0 || currencyScale > 4 || !java.util.Set.of(RoundingMode.HALF_UP,RoundingMode.HALF_EVEN,RoundingMode.DOWN).contains(rounding))
      throw new IllegalArgumentException("Explicit supported currency scale and rounding required");
    rates = Map.copyOf(Objects.requireNonNull(rates));
    if (mode == Mode.DISABLED && !rates.isEmpty()) throw new IllegalArgumentException("Disabled tax cannot carry rates");
    if (mode == Mode.CONFIGURED && rates.isEmpty()) throw new IllegalArgumentException("Configured tax needs explicit tender rates");
    for (var rate : rates.values())
      if (rate.signum() < 0 || rate.compareTo(new BigDecimal("100")) > 0 || rate.stripTrailingZeros().scale() > 6)
        throw new IllegalArgumentException("Rate must be an exact percentage from 0 to 100 with at most six places");
  }
  public Quote quote(String suppliedAmount, Tender verifiedTender) {
    if (verifiedTender == null) throw new IllegalArgumentException("Single verified tender required");
    if (suppliedAmount == null || !suppliedAmount.matches("(0|[1-9][0-9]{0,14})(\\.[0-9]{1,8})?"))
      throw new IllegalArgumentException("Exact nonnegative decimal amount required");
    var amount = new BigDecimal(suppliedAmount);
    if (amount.stripTrailingZeros().scale() > currencyScale)
      throw new IllegalArgumentException("Line amount must already respect currency precision");
    var rate = mode == Mode.DISABLED ? BigDecimal.ZERO : rates.get(verifiedTender);
    if (rate == null) throw new IllegalArgumentException("No configured rate for this tender; no fallback permitted");
    var tax = basis == Basis.EXCLUSIVE
        ? amount.multiply(rate).movePointLeft(2).setScale(currencyScale,rounding)
        : amount.multiply(rate).divide(new BigDecimal("100").add(rate),currencyScale,rounding);
    var net = basis == Basis.EXCLUSIVE ? amount : amount.subtract(tax);
    var gross = basis == Basis.INCLUSIVE ? amount : amount.add(tax);
    return new Quote(net.setScale(currencyScale).toPlainString(),tax.toPlainString(),gross.setScale(currencyScale).toPlainString(),
        rate.stripTrailingZeros().toPlainString(),verifiedTender);
  }
}
