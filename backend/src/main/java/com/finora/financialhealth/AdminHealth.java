package com.finora.financialhealth;

import com.finora.common.Db;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin/financial-health")
@PreAuthorize("hasAuthority('FINANCIAL_HEALTH_AGGREGATE_VIEW')")
@Transactional(readOnly=true)
public class AdminHealth {
  private final Db db;
  private final int minimum;

  public AdminHealth(Db db,@Value("${finora.financial-health.minimum-cohort:10}") int minimum) {
    if (minimum<10) throw new IllegalArgumentException("Financial health cohort minimum must be at least ten");
    this.db=db;
    this.minimum=minimum;
  }

  @GetMapping({"/overview","/trends"})
  public Map<String,Object> overview(){
    var trends=db.rows("""
        select s.day,s.currency,count(*) cohort,round(avg(s.score),1) average,
          percentile_disc(.5) within group(order by s.score) median,round(avg(s.coverage),1) coverage
        from financial_health_scores s join users u on u.id=s.user_id
        where u.status='ACTIVE' and s.version=:v and s.kind='MONTHLY' and s.status='AVAILABLE'
          and s.day>=current_date-interval '12 months'
        group by s.day,s.currency having count(*)>=:minimum order by s.day desc,s.currency
        ""","v",HealthPolicy.VERSION,"minimum",minimum);
    return Map.of("minimumCohort",minimum,"version",HealthPolicy.VERSION,"trends",trends);
  }

  @GetMapping("/distribution")
  public List<Map<String,Object>> distribution(){
    return db.rows("""
        with buckets as (
          select s.day,s.currency,s.result->'result'->>'level' level,count(*) cohort
          from financial_health_scores s join users u on u.id=s.user_id
          where u.status='ACTIVE' and s.version=:v and s.kind='MONTHLY' and s.status='AVAILABLE'
            and s.day>=current_date-interval '12 months'
          group by s.day,s.currency,level
        )
        select day,currency,level,cohort from buckets b where not exists
          (select 1 from buckets x where x.day=b.day and x.currency=b.currency and x.cohort<:minimum)
        order by day desc,currency,level
        ""","v",HealthPolicy.VERSION,"minimum",minimum);
  }

  @GetMapping("/adoption")
  public Map<String,Object> adoption(){
    return db.row("""
        with population as (
          select count(*) eligible,count(s.user_id) adopted from users u
          join user_roles ur on ur.user_id=u.id join roles r on r.id=ur.role_id
          left join financial_health_state s on s.user_id=u.id and s.result is not null
          where r.code='USER' and u.status='ACTIVE'
        )
        select case when adopted>=:m and eligible-adopted>=:m then eligible end eligible,
          case when adopted>=:m and eligible-adopted>=:m then adopted end adopted from population
        ""","m",minimum);
  }
}
