package com.finora.recurring;

import com.finora.common.Db;
import java.util.UUID;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class Scheduler {
  private final Db db;
  private final Recurrence service;

  public Scheduler(Db db, Recurrence service) {
    this.db = db;
    this.service = service;
  }

  @Scheduled(fixedDelayString = "${finora.scheduler-delay:60000}", initialDelay = 1000)
  public void catchUp() {
    for (var r : db.rows("select distinct user_id from recurring_transactions where not paused")) {
      UUID u = (UUID) r.get("user_id");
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
          LoggerFactory.getLogger(Scheduler.class)
              .info("Recurring posting deferred pending wallet or rule review");
        }
      }
    }
  }
}
