package com.finora.financialhealth;

import com.finora.common.Db;
import com.finora.common.FinanceChanged;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.transaction.event.TransactionalEventListener;
import org.springframework.transaction.annotation.Transactional;

@Service
public class HealthService {
  private final Db db;
  private final HealthData data;
  private final ObjectMapper json;
  private final TransactionTemplate tx;
  private final boolean scheduled;

  public HealthService(Db db, HealthData data, ObjectMapper json, PlatformTransactionManager manager,
      @Value("${finora.financial-health.scheduler-enabled:true}") boolean scheduled) {
    this.db=db;
    this.data=data;
    this.json=json;
    this.tx=new TransactionTemplate(manager);
    this.scheduled=scheduled;
  }

  public record Assessment(HealthPolicy.Score result, HealthData.Observation observation,
      String version, Instant calculatedAt, Emergency emergency) {}

  public record Emergency(BigDecimal months, BigDecimal target, BigDecimal remaining, BigDecimal monthsToTarget) {}

  public record Scenario(BigDecimal monthlyIncomeChange, BigDecimal monthlyExpenseChange,
      BigDecimal emergencyChange, BigDecimal monthlyDebtChange, BigDecimal purchase,
      BigDecimal monthlyEssentialChange, BigDecimal monthlyContributionChange) {}

  private Assessment evaluate(HealthData.Observation o) {
    var in=o.inputs();
    var target=in.essentialMonthly()==null || in.essentialMonthly().signum()<=0 ? null :
        in.essentialMonthly().multiply(o.targetMonths());
    var remaining=target==null || in.emergencySavings()==null ? null :
        target.subtract(in.emergencySavings()).max(BigDecimal.ZERO);
    return new Assessment(HealthPolicy.calculate(in),o,HealthPolicy.VERSION,Instant.now(),
        new Emergency(HealthPolicy.ratio(in.emergencySavings(),in.essentialMonthly()),target,remaining,
          HealthPolicy.ratio(remaining,o.contribution())));
  }

  public JsonNode current(UUID user) {
    var day=db.today(user);
    var value=db.jdbc.sql("""
        select result::text from financial_health_state
        where user_id=:u and result is not null and local_day=:day and due_at>now()
        """).params(db.args("u",user,"day",day)).query(String.class).optional();
    var assessment=value.map(this::parse).orElseGet(()->refresh(user,false));
    var earlier=history(user,"DAILY",8).stream()
        .filter(row->!row.path("observation").path("end").asText().equals(day.toString()))
        .findFirst();
    if (assessment instanceof com.fasterxml.jackson.databind.node.ObjectNode object && earlier.isPresent()) {
      var previous=earlier.get();
      boolean same=comparable(assessment,previous);
      object.put("comparisonStatus",same?"COMPARABLE":"DIFFERENT_DATA");
      if(same) object.put("scoreChange",assessment.path("result").path("score").asInt()-previous.path("result").path("score").asInt());
    }
    return assessment;
  }

  static boolean comparable(JsonNode a,JsonNode b) {
    var x=a.path("result");
    var y=b.path("result");
    if (!x.path("status").asText().equals("AVAILABLE") || !y.path("status").asText().equals("AVAILABLE")
        || !x.path("score").isInt() || !y.path("score").isInt()
        || !a.path("version").equals(b.path("version"))
        || !a.path("observation").path("currency").equals(b.path("observation").path("currency"))
        || !x.path("coverage").equals(y.path("coverage"))) return false;
    for(int i=0;i<x.path("components").size();i++) {
      var left=x.path("components").get(i);
      var right=y.path("components").path(i);
      if(!left.path("code").equals(right.path("code")) || left.path("score").isNull()!=right.path("score").isNull()) return false;
    }
    return true;
  }

  public JsonNode refresh(UUID user,boolean manual) {
    return tx.execute(status -> {
      db.lock(user);
      db.row("""
          select u.id from users u join user_roles ur on ur.user_id=u.id join roles r on r.id=ur.role_id
          where u.id=:u and u.status='ACTIVE' and r.code='USER'
          ""","u",user);
      var today=db.today(user);
      var recent=db.jdbc.sql("""
          select result::text from financial_health_state where user_id=:u and local_day=:day
            and ((not :manual and due_at>now()) or (:manual and calculated_at>now()-interval '30 seconds'))
            and result is not null
          """).params(db.args("u",user,"day",today,"manual",manual)).query(String.class).optional();
      if (recent.isPresent()) return parse(recent.get());
      var value=evaluate(data.read(user,today));
      String body=encode(value);
      db.run("""
          insert into financial_health_state(user_id,due_at,calculated_at,local_day,result)
          values(:u,((cast(:day as date)+1)::timestamp at time zone (select timezone from user_preferences where user_id=:u)),now(),:day,cast(:body as jsonb))
          on conflict(user_id) do update set due_at=excluded.due_at,calculated_at=excluded.calculated_at,
             local_day=excluded.local_day,result=excluded.result
          ""","u",user,"day",today,"body",body);
      snapshot(user,today,"DAILY",value,body);
      var previousMonth=YearMonth.from(today).minusMonths(1).atEndOfMonth();
      db.run("""
          insert into financial_health_scores(user_id,day,kind,period_end,currency,version,score,coverage,status,result)
          select user_id,day,'MONTHLY',period_end,currency,version,score,coverage,status,result from financial_health_scores
          where user_id=:u and day=:d and kind='DAILY' on conflict do nothing
          ""","u",user,"d",previousMonth);
      award(user,value);
      return parse(body);
    });
  }

  private void snapshot(UUID user,LocalDate day,String kind,Assessment value,String body) {
    db.run("""
        insert into financial_health_scores(user_id,day,kind,period_end,currency,version,score,coverage,status,result)
        values(:u,:d,:k,:d,:c,:v,:s,:p,:a,cast(:j as jsonb)) on conflict do nothing
        ""","u",user,"d",day,"k",kind,"c",value.observation.currency(),"v",value.version,
        "s",value.result.score(),"p",value.result.coverage(),"a",value.result.status(),"j",body);
  }

  public List<JsonNode> history(UUID user,String kind,int limit) {
    return db.jdbc.sql("""
        select result::text from financial_health_scores where user_id=:u and kind=:kind
        order by day desc limit :limit
        """).params(db.args("u",user,"kind",kind,"limit",limit)).query(String.class).list()
        .stream().map(this::parse).toList();
  }

  public JsonNode month(UUID user,YearMonth month) {
    return parse(db.row("""
        select result::text payload from financial_health_scores where user_id=:u and day=:d and kind='MONTHLY'
        ""","u",user,"d",month.atEndOfMonth()).get("payload").toString());
  }

  public Map<String,Object> simulate(UUID user,Scenario scenario) {
    Db.require(scenario.purchase()==null || scenario.purchase().signum()>=0,"Enter a nonnegative purchase");
    var source=data.read(user,db.today(user));
    var i=source.inputs();
    var income=shift(i.income(),scenario.monthlyIncomeChange(),3);
    var expenses=shift(shift(i.expenses(),scenario.monthlyExpenseChange(),3),scenario.purchase(),1);
    var liquidity=shift(i.liquid(),scenario.purchase()==null?null:scenario.purchase().negate(),1);
    var projected=new HealthPolicy.Inputs(income,expenses,i.utilization(),
        shift(i.emergencySavings(),scenario.emergencyChange(),1),
        shift(i.essentialMonthly(),scenario.monthlyEssentialChange(),1),liquidity,
        i.obligations(),i.stability(),i.predictability(),i.debtStatus(),
        shift(i.debtPayment(),scenario.monthlyDebtChange(),1),shift(i.monthlyIncome(),scenario.monthlyIncomeChange(),1),
        i.consistency(),i.observedDays(),i.reviewed());
    var after=new HealthData.Observation(projected,source.currency(),source.start(),source.end(),
        source.valuedOn(),source.currentRate(),source.targetMonths(),
        shift(source.contribution(),scenario.monthlyContributionChange(),1));
    return Map.of("current",evaluate(source),"projected",evaluate(after),"assumptions",List.of(
        "Monthly changes repeat three times in the 90-day model. A purchase occurs once and reduces available cash.",
        "Past budget adherence, reviews and recorded income stability are held constant.",
        "Essential and total expense changes are entered separately. A planned contribution changes the target timeline.",
        "Scenario amounts use the assessment currency. Unknown inputs remain unavailable."));
  }

  private BigDecimal shift(BigDecimal baseline,BigDecimal change,int periods) {
    if (change==null) return baseline;
    Db.money(change,false);
    if (baseline==null) return null;
    var result=baseline.add(change.multiply(HealthPolicy.n(periods)));
    Db.require(result.signum()>=0,"Scenario would leave an amount below zero");
    return result;
  }

  public List<Map<String,Object>> recommendations(UUID user) {
    var score=current(user);
    var dismissed=db.rows("select code from financial_health_dismissals where user_id=:u","u",user)
        .stream().map(r->r.get("code").toString()).toList();
    var actions=Map.of("SAVINGS","/transactions","SPENDING","/budgets","EMERGENCY","/financial-health",
        "CASH_FLOW","/recurring","DEBT","/financial-health","CONSISTENCY","/financial-health");
    var descriptions=Map.of("SAVINGS","Review recorded income and expenses and identify recurring expenses you could adjust.",
        "SPENDING","Compare actual spending with your latest completed budget.",
        "EMERGENCY","Review essential expenses and set an emergency fund contribution you can maintain.",
        "CASH_FLOW","Review bills due in the next 30 days and the funds available to cover them.",
        "DEBT","Review your declared repayments against your recorded income.",
        "CONSISTENCY","Review your transactions, obligations and savings plan for the last period.");
    List<Map<String,Object>> result=new ArrayList<>();
    for (var component:score.path("result").path("components")) {
      String code=component.path("code").asText();
      var points=component.path("score");
      if (!dismissed.contains(code) && (points.isNull() || points.asInt(0)<75))
        result.add(Map.of("code",code,"description",descriptions.get(code),"path",actions.get(code),
            "priority",points.isNull()?"DATA":"IMPROVEMENT","component",component,"generatedAt",score.path("calculatedAt")));
    }
    return result;
  }

  private void award(UUID user,Assessment assessment) {
    if (!assessment.result.status().equals("AVAILABLE")) return;
    award(user,"FIRST_SCORE");
    var current=parse(encode(assessment));
    if (history(user,"DAILY",91).stream().filter(previous->
        previous.path("observation").path("end").asText().compareTo(assessment.observation.end().toString())<0)
        .anyMatch(previous->comparable(current,previous) && assessment.result.score()-previous.path("result").path("score").asInt()>=10))
      award(user,"SCORE_IMPROVED_10");
    if (assessment.result.score()>=75) award(user,"HEALTHY_SCORE");
    if (assessment.result.score()>=90) award(user,"EXCELLENT_SCORE");
    if (assessment.emergency.months!=null)
      for (int month : new int[]{1,3,6})
        if (assessment.emergency.months.compareTo(HealthPolicy.n(month))>=0)
          award(user,"EMERGENCY_"+month+"_MONTHS");
    if (assessment.observation.inputs().reviewed()) award(user,"CONSISTENT_REVIEW");
  }

  @Transactional
  public void notification(UUID user,boolean weekly,boolean enabled) {
    db.lock(user);
    String column=weekly?"weekly":"monthly";
    db.run("insert into financial_health_settings(user_id,currency,"+column+") select user_id,currency,:on from user_preferences where user_id=:u"
        +" on conflict(user_id) do update set "+column+"=excluded."+column,"u",user,"on",enabled);
  }

  private void award(UUID user,String code) {
    db.run("insert into financial_health_milestones(user_id,code) values(:u,:c) on conflict do nothing","u",user,"c",code);
  }

  @TransactionalEventListener(fallbackExecution=true)
  @Transactional(propagation=org.springframework.transaction.annotation.Propagation.REQUIRES_NEW)
  public void changed(FinanceChanged event) {
    dirty(event.user(),60);
  }

  public void dirty(UUID user,int delay) {
    db.run("""
        update financial_health_state set due_at=least(due_at,now()+make_interval(secs=>:delay))
        where user_id=:u
        ""","u",user,"delay",delay);
  }

  @Scheduled(initialDelay=60000,fixedDelay=60000)
  public void catchUp() {
    if (!scheduled) return;
    for (var row:db.rows("""
        select s.user_id from financial_health_state s join users u on u.id=s.user_id
        join user_roles r on r.user_id=u.id
        where u.status='ACTIVE' and r.role_id=1 and s.due_at<=now()
        order by s.due_at limit 25
        """)) {
      UUID user=(UUID)row.get("user_id");
      try { refresh(user,false); }
      catch (RuntimeException ex) {
        db.run("update financial_health_state set due_at=now()+interval '10 minutes' where user_id=:u","u",user);
        org.slf4j.LoggerFactory.getLogger(HealthService.class).warn("Financial health recalculation deferred ({})",ex.getClass().getSimpleName());
      }
    }
  }

  private String encode(Object value) {
    try { return json.writeValueAsString(value); }
    catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Unable to serialize assessment",e); }
  }

  private JsonNode parse(String value) {
    try { return json.readTree(value); }
    catch (com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("Unable to read assessment",e); }
  }
}
