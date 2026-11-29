package com.finora.security;

import com.finora.common.Db;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/**
 * PostgreSQL fixed-window rate limits for authentication (per IP, per username, per registration,
 * global). Counted in their own transaction, so a failed request still counts. Also deletes expired
 * auth state (windows, registrations, challenges) every 10 minutes.
 */
@Component
public class RateLimits {
  private final Db db;
  private final TransactionTemplate separate;

  public RateLimits(Db db, PlatformTransactionManager tm) {
    this.db = db;
    this.separate = new TransactionTemplate(tm);
    separate.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
  }

  /** Counts one hit; throws 429 once {@code limit} hits happened in the current window. */
  public void hit(String bucket, int limit, int windowSeconds) {
    Integer hits =
        separate.execute(
            s ->
                db.jdbc
                    .sql(
                        """
                        insert into auth_rate_limits(bucket,window_start,hits)
                        values(:b, to_timestamp(floor(extract(epoch from now())/:w)*:w), 1)
                        on conflict(bucket,window_start) do update set hits=auth_rate_limits.hits+1
                        returning hits
                        """)
                    .param("b", bucket.length() > 160 ? bucket.substring(0, 160) : bucket)
                    .param("w", windowSeconds)
                    .query(Integer.class)
                    .single());
    if (hits != null && hits > limit)
      throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS, "Too many attempts. Please wait a few minutes and try again.");
  }

  public static String ip(HttpServletRequest req) {
    String ip = req.getRemoteAddr();
    return ip == null ? "unknown" : ip;
  }

  @Scheduled(fixedDelay = 600_000, initialDelay = 120_000)
  public void cleanUp() {
    db.run("delete from auth_rate_limits where window_start < now() - interval '1 day'");
    db.run(
        "update auth_registrations set status='EXPIRED',updated_at=now()"
            + " where status not in ('COMPLETED','EXPIRED','CANCELLED') and expires_at < now()");
    // Expired requests keep no Telegram identity or phone number.
    db.run(
        """
        update auth_registrations set telegram_user_id=null,telegram_chat_id=null,telegram_username=null,
          telegram_first_name=null,telegram_last_name=null,phone_number=null
        where status in ('EXPIRED','CANCELLED') and updated_at < now() - interval '1 day' and telegram_user_id is not null
        """);
    db.run("delete from auth_registrations where status in ('EXPIRED','CANCELLED') and updated_at < now() - interval '30 days'");
    db.run("delete from auth_otp_challenges where expires_at < now() - interval '1 day'");
    db.run(
        "update admin_password_resets set status='EXPIRED',updated_at=now() where status in ('REQUESTED','NOTIFICATION_SENT') and expires_at<now()");
    com.finora.common.JobStatus.ok("auth-cleanup");
  }
}
