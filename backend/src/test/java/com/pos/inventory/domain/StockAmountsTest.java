package com.pos.inventory.domain;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.platform.api.SetupException;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class StockAmountsTest {
  @Test void quotientAndResidualAlwaysReconstructExactCarryingValue() {
    for (var quantity : new String[]{"3", "30", "0.000001", "99999999999999.999999"}) {
      for (var value : new String[]{"0", "0.00000001", "380", "9999999999.12345678"}) {
        var q = new BigDecimal(quantity); var v = new BigDecimal(value);
        var average = StockAmounts.average(q,v);
        assertEquals(0,v.compareTo(average.quotient().multiply(q).add(average.residual())));
        assertTrue(average.residual().signum() >= 0);
        assertTrue(average.residual().compareTo(q.multiply(new BigDecimal("0.00000001"))) < 0);
      }
    }
  }
  @Test void rejectsOverflowExcessPrecisionAndNonpositiveCostDenominatorWithoutRounding() {
    assertThrows(SetupException.class, () -> StockAmounts.quantity(new BigDecimal("100000000000000")));
    assertThrows(SetupException.class, () -> StockAmounts.quantity(new BigDecimal("0.0000001")));
    assertThrows(SetupException.class, () -> StockAmounts.value(new BigDecimal("10000000000000000")));
    assertThrows(SetupException.class, () -> StockAmounts.value(new BigDecimal("-1")));
    assertThrows(SetupException.class, () -> StockAmounts.average(BigDecimal.ZERO, BigDecimal.ONE));
    assertThrows(SetupException.class, () -> StockAmounts.average(new BigDecimal("0.000001"), new BigDecimal("9999999999999999")));
  }
}
