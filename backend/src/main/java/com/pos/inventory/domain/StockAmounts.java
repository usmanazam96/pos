package com.pos.inventory.domain;

import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Carrying quantity/value stay exact. The eight-place average is a quotient with an explicit residual. */
public final class StockAmounts {
  private StockAmounts() {}

  public static BigDecimal quantity(BigDecimal value) { return bounded(value, 20, 6); }
  public static BigDecimal value(BigDecimal value) { return bounded(value, 24, 8); }
  public static String text(BigDecimal value) { return value.stripTrailingZeros().toPlainString(); }
  public static Average average(BigDecimal quantity, BigDecimal value) {
    if(quantity.signum()==0&&value.signum()==0)return new Average(BigDecimal.ZERO,BigDecimal.ZERO);
    if (quantity.signum() <= 0) throw new SetupException("COST_RECONCILIATION_REQUIRED", 409);
    // Truncation is only a quotient representation, never currency rounding or a carrying-value write-down.
    var quotient = bounded(value.divide(quantity, 8, RoundingMode.DOWN), 24, 8);
    return new Average(quotient, value.subtract(quotient.multiply(quantity)));
  }
  private static BigDecimal bounded(BigDecimal value, int precision, int scale) {
    var exact = value.stripTrailingZeros();
    if (value.signum() < 0 || exact.scale() > scale || (long) exact.precision() - exact.scale() > precision - scale)
      throw new SetupException("STOCK_AMOUNT_OUT_OF_RANGE", 422);
    return value;
  }
  public record Average(BigDecimal quotient, BigDecimal residual) {}
}
