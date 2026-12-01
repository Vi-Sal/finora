package com.finora.financialhealth;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class HealthPolicyTest {
  private static BigDecimal decimal(String value) {
    return value == null ? null : new BigDecimal(value);
  }

  private static HealthPolicy.Score score(String income, String expense, String budget, String fund,
      String bills, String debt, int days, boolean review) {
    return HealthPolicy.calculate(new HealthPolicy.Inputs(decimal(income),decimal(expense),decimal(budget),
        decimal(fund),decimal("100"),decimal("150"),decimal(bills),decimal("100"),decimal("100"),
        debt,decimal("10"),decimal("100"),decimal("100"),days,review));
  }

  @Test
  void boundariesAndWeightedNormalization() {
    var full=score("100","70","90","600","100","NONE",90,true);
    assertEquals(100,full.score());
    assertEquals("HIGH",full.confidence());
    assertEquals("EXCELLENT",full.level());
    var result=score("100","75","100","300","100","DECLARED",90,true);
    assertEquals(90,result.components().get(0).score().intValue());
    assertEquals(85,result.components().get(1).score().intValue());
    assertEquals(80,result.components().get(2).score().intValue());
    assertEquals(100,result.components().get(3).score().intValue());
    assertEquals(90,result.components().get(4).score().intValue());
    assertEquals(90,result.score());
    var normalized=score("100","70",null,"600","100","UNKNOWN",20,false);
    assertEquals(70,normalized.coverage());
    assertEquals(100,normalized.score());
    assertEquals("PRELIMINARY",normalized.status());
  }

  @Test
  void missingExpensesAndZeroIncomeNeverPublishScores() {
    assertNull(score("100",null,"90","0","0","NONE",90,true).score());
    assertNull(score("0","1","90","0","0","NONE",90,true).score());
    assertEquals("COLLECTING_DATA",score("100","50","90","0","0","NONE",6,true).status());
    assertEquals(0,score("100","101","90","0","0","UNKNOWN",90,false).components().get(0).score().intValue());
    assertEquals(0,score("100","50","90","0","0","UNKNOWN",90,false).components().get(2).score().intValue());
  }

  @Test
  void savingsThresholdsAreInclusive() {
    String[] expenses={"70","75","80","85","90","95","100","100.0001"};
    int[] expected={100,90,80,65,50,30,15,0};
    for(int i=0;i<expenses.length;i++)
      assertEquals(expected[i],score("100",expenses[i],null,null,null,"UNKNOWN",90,false).components().getFirst().score().intValue());
  }
}
