package com.pos.tax.domain;

import static org.junit.jupiter.api.Assertions.*;
import com.pos.tax.domain.TaxPolicy.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TaxPolicyTest {
  private TaxPolicy configured(Basis basis) { return new TaxPolicy(Mode.CONFIGURED,basis,2,RoundingMode.HALF_UP,
      Map.of(Tender.CASH,new BigDecimal("18"),Tender.CARD,new BigDecimal("5"),Tender.ONLINE,BigDecimal.ZERO)); }
  @Test void tenderRatesAreExplicitAndZeroOnlineRateIsNotMissingConfiguration() {
    var policy = configured(Basis.EXCLUSIVE);
    assertEquals("118.00",policy.quote("100.00",Tender.CASH).gross());
    assertEquals("105.00",policy.quote("100",Tender.CARD).gross());
    assertEquals("0.00",policy.quote("100",Tender.ONLINE).tax());
  }
  @Test void inclusiveAndExclusiveAmountsReconcileExactlyAtConfiguredPrecision() {
    var inclusive = configured(Basis.INCLUSIVE).quote("105",Tender.CARD);
    assertEquals("100.00",inclusive.net()); assertEquals("5.00",inclusive.tax()); assertEquals("105.00",inclusive.gross());
    var tiny = configured(Basis.EXCLUSIVE).quote("0.03",Tender.CASH);
    assertEquals("0.01",tiny.tax()); assertEquals("0.04",tiny.gross());
  }
  @Test void skippingTaxRequiresExplicitDisabledPolicyAndNeverInventsTenderFallback() {
    var off = new TaxPolicy(Mode.DISABLED,Basis.EXCLUSIVE,2,RoundingMode.HALF_EVEN,Map.of());
    assertEquals("0.00",off.quote("12.34",Tender.CARD).tax());
    var cashOnly = new TaxPolicy(Mode.CONFIGURED,Basis.EXCLUSIVE,2,RoundingMode.HALF_UP,Map.of(Tender.CASH,BigDecimal.ONE));
    assertThrows(IllegalArgumentException.class, () -> cashOnly.quote("100",Tender.CARD));
    assertThrows(IllegalArgumentException.class, () -> cashOnly.quote("100",null));
  }
  @Test void rejectsLossyAmountsInvalidRatesAndContradictoryDisabledConfiguration() {
    for (var value : java.util.List.of("1e2","-1","1.001","01","NaN"))
      assertThrows(IllegalArgumentException.class, () -> configured(Basis.EXCLUSIVE).quote(value,Tender.CASH));
    for (var rate : java.util.List.of("-1","100.000001","0.1234567"))
      assertThrows(IllegalArgumentException.class, () -> new TaxPolicy(Mode.CONFIGURED,Basis.EXCLUSIVE,2,RoundingMode.HALF_UP,Map.of(Tender.CASH,new BigDecimal(rate))));
    assertThrows(IllegalArgumentException.class, () -> new TaxPolicy(Mode.DISABLED,Basis.EXCLUSIVE,2,RoundingMode.HALF_UP,Map.of(Tender.CARD,BigDecimal.ZERO)));
  }
}
