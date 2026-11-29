package com.finora.recurring;

import com.finora.common.Db;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Scheduler {
  private static final Logger log = LoggerFactory.getLogger(Scheduler.class);
  private final Db db;
  private final Recurrence service;

  public Scheduler(Db db, Recurrence service) {
    this.db = db;
    this.service = service;
  }

  @Scheduled(fixedDelayString = "${finora.scheduler-delay:60000}", initialDelay = 1000)
  public void catchUp() {
    // Suspended and deleted accounts keep their rules but nothing is generated or posted for them.
    for (var r : db.rows(
        """
        select distinct t.user_id from recurring_transactions t join users u on u.id=t.user_id
          join user_roles ur on ur.user_id=u.id
        where not t.paused and u.status='ACTIVE' and ur.role_id=1
        """)) {
      UUID u = (UUID) r.get("user_id");
      // Each user is processed independently so that one failure never blocks other accounts.
      try {
        process(u);
      } catch (RuntimeException ex) {
        log.warn("Recurring processing failed for one account: {}", ex.getClass().getSimpleName());
        com.finora.common.JobStatus.fail("recurring-scheduler", ex);
      }
    }
    com.finora.common.JobStatus.ok("recurring-scheduler");
  }

  private void process(UUID u) {
    service.generate(u);
    service.remind(u);
    for (var o :
        db.rows(
            """
            select o.id from recurring_occurrences o join recurring_transactions r on r.id=o.rule_id
            where o.user_id=:u and o.scheduled_date<=:d and o.status='PENDING' and not r.paused and r.auto_post order by o.scheduled_date,o.id limit 512
            """,
            "u",
            u,
            "d",
            db.today(u))) {
      try {
        service.autoConfirm(u, (UUID) o.get("id"));
      } catch (org.springframework.web.server.ResponseStatusException ex) {
        log.info("Recurring posting deferred pending wallet or rule review");
      }
    }
  }
}
