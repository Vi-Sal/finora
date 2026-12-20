package com.finora.financialhealth;

import com.finora.common.Db;
import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import org.springframework.http.*;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/financial-health")
public class HealthApi {
  private final Db db;
  private final HealthData data;
  private final HealthService health;
  private final com.finora.security.RateLimits limits;

  public HealthApi(Db db,HealthData data,HealthService health,com.finora.security.RateLimits limits) {
    this.limits=limits;
    this.db=db;
    this.data=data;
    this.health=health;
  }

  @GetMapping({"/overview","/score","/breakdown","/emergency-fund"})
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_VIEW_OWN')")
  public JsonNode overview() { return health.current(db.user()); }

  @GetMapping({"/history","/reports"})
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_HISTORY_VIEW_OWN')")
  public List<JsonNode> history(@RequestParam(defaultValue="DAILY") String kind,
      @RequestParam(defaultValue="90") int limit,jakarta.servlet.http.HttpServletRequest request) {
    if (request.getRequestURI().endsWith("/reports")) kind="MONTHLY";
    Db.require(Set.of("DAILY","MONTHLY").contains(kind) && limit>=1 && limit<=366,"Invalid history range");
    return health.history(db.user(),kind,limit);
  }

  @GetMapping("/reports/{period}")
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_REPORT_EXPORT_OWN')")
  public JsonNode report(@PathVariable YearMonth period) { return health.month(db.user(),period); }

  // The browser shapes Khmer with its bundled font before embedding it in the PDF.
  @GetMapping("/reports/{period}/khmer-lines")
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_REPORT_EXPORT_OWN')")
  public ResponseEntity<List<String>> khmerLines(@PathVariable YearMonth period) {
    var user = db.user();
    limits.hit("health-pdf:" + user, 15, 60);
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .body(HealthPdf.lines(period, health.month(user, period), true));
  }

  @GetMapping(value="/reports/{period}/pdf",produces=MediaType.APPLICATION_PDF_VALUE)
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_REPORT_EXPORT_OWN')")
  public ResponseEntity<byte[]> pdf(@PathVariable YearMonth period) {
    var user=db.user();
    limits.hit("health-pdf:"+user,15,60);
    byte[] document=HealthPdf.render(period,health.month(user,period));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore())
        .header(HttpHeaders.CONTENT_DISPOSITION,"attachment; filename=finora-health-"+period+".pdf").body(document);
  }

  @GetMapping("/recommendations")
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_VIEW_OWN')")
  public List<Map<String,Object>> recommendations() { return health.recommendations(db.user()); }

  @PostMapping("/recommendations/{code}/dismiss")
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_SETTINGS_MANAGE_OWN')")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void dismiss(@PathVariable HealthPolicy.Indicator code) {
    db.run("insert into financial_health_dismissals(user_id,code) values(:u,:c) on conflict do nothing",
        "u",db.user(),"c",code.name());
  }

  @GetMapping({"/settings","/profile"})
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_VIEW_OWN')")
  public Map<String,Object> settings() {
    UUID user=db.user();
    var value=new LinkedHashMap<>(data.settings(user));
    value.put("walletIds",associationIds(user,"wallets","wallet_id"));
    value.put("goalIds",associationIds(user,"goals","goal_id"));
    value.put("categoryIds",associationIds(user,"essentials","category_id"));
    return value;
  }

  private List<UUID> associationIds(UUID user,String table,String column) {
    return db.jdbc.sql("select "+column+" from financial_health_"+table+" where user_id=:u")
        .param("u",user).query(UUID.class).list();
  }

  public record Settings(String currency, Boolean emergencyConfirmed, Boolean obligationsConfirmed,
      BigDecimal targetMonths, BigDecimal monthlyContribution, String debtStatus, BigDecimal debtPayment,
      String debtCurrency, List<UUID> walletIds, List<UUID> goalIds, List<UUID> categoryIds,
      Boolean weekly, Boolean monthly) {}

  @PatchMapping({"/settings","/profile"})
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_SETTINGS_MANAGE_OWN')")
  @Transactional
  public Map<String,Object> update(@RequestBody Settings change) {
    UUID user=db.user();
    db.lock(user);
    var old=data.settings(user);
    String currency=Objects.requireNonNullElse(change.currency(),old.get("currency").toString());
    String status=Objects.requireNonNullElse(change.debtStatus(),old.get("debt_status").toString());
    String debtCurrency=change.debtCurrency()==null?(String)old.get("debt_currency"):change.debtCurrency();
    BigDecimal payment=change.debtPayment()==null?(BigDecimal)old.get("debt_payment"):change.debtPayment();
    BigDecimal target=Objects.requireNonNullElse(change.targetMonths(),(BigDecimal)old.get("target_months"));
    Db.require(Set.of("USD","KHR").contains(currency) && (debtCurrency==null || Set.of("USD","KHR").contains(debtCurrency)),"Choose USD or KHR");
    Db.require(Set.of("UNKNOWN","NONE","DECLARED").contains(status),"Invalid debt status");
    Db.require(target.compareTo(BigDecimal.ONE)>=0 && target.compareTo(BigDecimal.valueOf(60))<=0
        && target.stripTrailingZeros().scale()<=2,"Enter a target of 1 to 60 months");
    if (payment!=null) Db.require(Db.money(payment,false).signum()>=0 && debtCurrency!=null,"Supply a currency and nonnegative debt payment");
    if (change.monthlyContribution()!=null) Db.require(Db.money(change.monthlyContribution(),false).signum()>=0,"Enter a nonnegative contribution");
    db.run("""
        insert into financial_health_settings(user_id,currency,emergency_confirmed,obligations_confirmed,
          target_months,monthly_contribution,debt_status,debt_payment,debt_currency,weekly,monthly)
        values(:u,:c,:e,:o,:t,:m,:s,:p,:d,:w,:monthly)
        on conflict(user_id) do update set currency=excluded.currency,emergency_confirmed=excluded.emergency_confirmed,
          obligations_confirmed=excluded.obligations_confirmed,target_months=excluded.target_months,
          monthly_contribution=excluded.monthly_contribution,debt_status=excluded.debt_status,debt_payment=excluded.debt_payment,
          debt_currency=excluded.debt_currency,weekly=excluded.weekly,monthly=excluded.monthly
        ""","u",user,"c",currency,"e",Objects.requireNonNullElse(change.emergencyConfirmed(),old.get("emergency_confirmed")),
        "o",Objects.requireNonNullElse(change.obligationsConfirmed(),old.get("obligations_confirmed")),"t",target,
        "m",change.monthlyContribution()==null?old.get("monthly_contribution"):change.monthlyContribution(),
        "s",status,"p",status.equals("DECLARED")?payment:null,"d",status.equals("DECLARED")?debtCurrency:null,
        "w",Objects.requireNonNullElse(change.weekly(),old.get("weekly")),"monthly",Objects.requireNonNullElse(change.monthly(),old.get("monthly")));
    associate(user,change.walletIds(),"wallets","wallet_id","wallets","liquid and not archived");
    associate(user,change.goalIds(),"goals","goal_id","saving_goals","status<>'CANCELLED'");
    associate(user,change.categoryIds(),"essentials","category_id","categories","type='EXPENSE' and not archived");
    health.dirty(user,0);
    return settings();
  }

  private void associate(UUID user,List<UUID> ids,String table,String column,String source,String condition) {
    if (ids==null) return;
    Db.require(ids.size()<=100 && ids.stream().noneMatch(Objects::isNull),"Invalid association list");
    if (!ids.isEmpty()) {
      var owned=db.jdbc.sql("select count(*) from "+source+" where user_id=:u and id in (:ids) and "+condition)
          .params(db.args("u",user,"ids",ids)).query(Long.class).single();
      Db.require(owned==new HashSet<>(ids).size(),"Select eligible resources from your account");
    }
    db.run("delete from financial_health_"+table+" where user_id=:u","u",user);
    for (var id:new LinkedHashSet<>(ids))
      db.run("insert into financial_health_"+table+"(user_id,"+column+") values(:u,:id)","u",user,"id",id);
  }

  @GetMapping("/milestones")
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_VIEW_OWN')")
  public List<Map<String,Object>> milestones(){
    return db.rows("select code,achieved_at from financial_health_milestones where user_id=:u order by achieved_at","u",db.user());
  }

  public record Review(LocalDate periodEnd,boolean complete,boolean obligationsReviewed,boolean savingsReviewed) {}

  @PostMapping("/reviews")
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_SETTINGS_MANAGE_OWN')")
  @Transactional
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void review(@RequestBody Review r){
    var user=db.user();
    var today=db.today(user);
    Db.require(r.periodEnd()!=null && !r.periodEnd().isAfter(today) && !r.periodEnd().isBefore(today.minusDays(90)), "Select a review date in the last 90 days");
    db.lock(user);
    db.run("""
        insert into financial_health_reviews(user_id,period_end,complete,obligations_reviewed,savings_reviewed)
        values(:u,:d,:c,:o,:s) on conflict(user_id,period_end) do update set complete=excluded.complete,
          obligations_reviewed=excluded.obligations_reviewed,savings_reviewed=excluded.savings_reviewed,reviewed_at=now()
        ""","u",user,"d",r.periodEnd(),"c",r.complete(),"o",r.obligationsReviewed(),"s",r.savingsReviewed());
    health.dirty(user,0);
  }

  @PostMapping("/simulate")
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_SIMULATE_OWN')")
  @Transactional(readOnly=true)
  public Map<String,Object> simulate(@RequestBody HealthService.Scenario scenario) {
    return health.simulate(db.user(),scenario);
  }

  @PostMapping("/recalculate")
  @PreAuthorize("hasAuthority('FINANCIAL_HEALTH_RECALCULATE_OWN')")
  public JsonNode recalculate() {
    var user=db.user();
    limits.hit("health-recalculate:"+user,5,60);
    return health.refresh(user,true);
  }
}
