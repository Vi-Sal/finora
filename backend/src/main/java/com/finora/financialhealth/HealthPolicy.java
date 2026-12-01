package com.finora.financialhealth;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.*;

public final class HealthPolicy {
  public static final String VERSION = "FINANCIAL_HEALTH_V1";
  private static final MathContext PRECISION = MathContext.DECIMAL128;
  private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

  private HealthPolicy() {}

  public enum Indicator {
    SAVINGS(25), SPENDING(20), EMERGENCY(20), CASH_FLOW(15), DEBT(10), CONSISTENCY(10);
    final int weight;
    Indicator(int weight) { this.weight = weight; }
  }

  public record Inputs(BigDecimal income, BigDecimal expenses, BigDecimal utilization,
      BigDecimal emergencySavings, BigDecimal essentialMonthly, BigDecimal liquid,
      BigDecimal obligations, BigDecimal stability, BigDecimal predictability,
      String debtStatus, BigDecimal debtPayment, BigDecimal monthlyIncome,
      BigDecimal consistency, int observedDays, boolean reviewed) {}

  public record Component(Indicator code, int weight, BigDecimal score, BigDecimal contribution) {}
  public record Score(Integer score, String level, String status, int coverage,
      String confidence, List<Component> components) {}

  static BigDecimal n(long value) { return BigDecimal.valueOf(value); }

  public static BigDecimal ratio(BigDecimal numerator, BigDecimal denominator) {
    return numerator == null || denominator == null || denominator.signum() <= 0
        ? null : numerator.divide(denominator, PRECISION);
  }

  static BigDecimal percent(BigDecimal numerator, BigDecimal denominator) {
    var result = ratio(numerator, denominator);
    return result == null ? null : result.multiply(HUNDRED);
  }

  private static BigDecimal ascending(BigDecimal value, String[] thresholds, int... scores) {
    if (value == null) return null;
    for (int i = 0; i < thresholds.length; i++)
      if (value.compareTo(new BigDecimal(thresholds[i])) >= 0) return n(scores[i]);
    return n(scores[scores.length - 1]);
  }

  private static BigDecimal descending(BigDecimal value, int[] thresholds, int... scores) {
    if (value == null) return null;
    for (int i = 0; i < thresholds.length; i++)
      if (value.compareTo(n(thresholds[i])) <= 0) return n(scores[i]);
    return n(scores[scores.length - 1]);
  }

  public static BigDecimal weighted(int minimum, int[] weights, BigDecimal... scores) {
    BigDecimal sum = BigDecimal.ZERO;
    int covered = 0;
    for (int i = 0; i < scores.length; i++) {
      if (scores[i] == null) continue;
      sum = sum.add(scores[i].max(BigDecimal.ZERO).min(HUNDRED).multiply(n(weights[i])));
      covered += weights[i];
    }
    return covered < minimum || covered == 0 ? null : ratio(sum, n(covered));
  }

  public static Score calculate(Inputs in) {
    var surplus = in.income == null || in.expenses == null ? null : in.income.subtract(in.expenses);
    var savings = ascending(percent(surplus, in.income),
        new String[]{"30","25","20","15","10","5","0"}, 100,90,80,65,50,30,15,0);
    var spending = descending(in.utilization, new int[]{90,100,110,125}, 100,85,65,40,10);
    var coverageMonths = ratio(in.emergencySavings, in.essentialMonthly);
    var emergency = coverageMonths != null && coverageMonths.signum() == 0 ? BigDecimal.ZERO :
        ascending(coverageMonths, new String[]{"6","4","3","2","1"}, 100,90,80,65,45,20);
    BigDecimal liquidity = in.obligations != null && in.obligations.signum() == 0 && in.liquid != null
        ? n(in.liquid.signum() < 0 ? 10 : 100)
        : ascending(ratio(in.liquid, in.obligations), new String[]{"1.5","1",".75",".5"}, 100,80,60,40,10);
    var cash = weighted(50, new int[]{50,30,20}, liquidity, in.stability, in.predictability);
    var debt = switch (in.debtStatus) {
      case "NONE" -> HUNDRED;
      case "DECLARED" -> in.debtPayment != null && in.debtPayment.signum() > 0
          ? descending(percent(in.debtPayment, in.monthlyIncome), new int[]{10,20,30,40}, 90,80,60,40,15) : null;
      default -> null;
    };
    BigDecimal[] values = {savings, spending, emergency, cash, debt, in.consistency};
    List<Component> components = new ArrayList<>();
    int coverage = 0;
    for (var indicator : Indicator.values()) {
      var value = values[indicator.ordinal()];
      if (value != null) coverage += indicator.weight;
      components.add(new Component(indicator, indicator.weight, value,
          value == null ? null : value.multiply(n(indicator.weight)).movePointLeft(2)));
    }
    var effective = weighted(60, new int[]{25,20,20,15,10,10}, values);
    boolean available = effective != null && savings != null && in.observedDays >= 7;
    Integer score = available ? effective.setScale(0, RoundingMode.HALF_UP).intValueExact() : null;
    String status = in.observedDays == 0 ? "INSUFFICIENT_DATA" :
        in.observedDays < 7 ? "COLLECTING_DATA" : !available ? "INSUFFICIENT_DATA" :
        in.observedDays < 30 ? "PRELIMINARY" : "AVAILABLE";
    String level = score == null ? null : score >= 90 ? "EXCELLENT" : score >= 75 ? "HEALTHY" :
        score >= 60 ? "STABLE" : score >= 40 ? "NEEDS_ATTENTION" : "AT_RISK";
    String confidence = score == null || in.observedDays < 30 ? "LOW" :
        in.observedDays >= 90 && coverage >= 80 && in.reviewed ? "HIGH" : "MEDIUM";
    return new Score(score, level, status, coverage, confidence, List.copyOf(components));
  }
}
