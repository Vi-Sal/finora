package com.finora.security;

import com.finora.common.Db;
import java.util.*;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Identity {
  private final Db db;
  private final Set<String> allowed;
  private final com.finora.telegram.AdminAlerts alerts;

  public Identity(
      Db db,
      com.finora.telegram.AdminAlerts alerts,
      @Value("${finora.allowed-emails}") String emails) {
    this.db = db;
    this.alerts = alerts;
    allowed = new HashSet<>();
    Arrays.stream(emails.split(","))
        .map(String::strip)
        .filter(e -> !e.isBlank())
        .map(e -> e.toLowerCase(Locale.ROOT))
        .forEach(allowed::add);
  }

  @Transactional
  public void provision(OidcUser user) {
    if (!Boolean.TRUE.equals(user.getEmailVerified())
        || user.getEmail() == null
        || !allowed.contains(user.getEmail().toLowerCase(Locale.ROOT))) throw denied();
    var rows =
        db.rows(
            """
            insert into users(google_sub,email,full_name,picture) values(:sub,:email,:name,:pic)
            on conflict(google_sub) do update set email=excluded.email,picture=excluded.picture,last_login=now(),updated_at=now()
            where users.status='ACTIVE' returning id, (xmax = 0) as created
            """,
            "sub",
            user.getSubject(),
            "email",
            user.getEmail(),
            "name",
            Objects.toString(user.getFullName(), user.getEmail()),
            "pic",
            user.getPicture());
    if (rows.isEmpty()) throw denied();
    seedDefaults(rows.getFirst().get("id"));
    if (Boolean.TRUE.equals(rows.getFirst().get("created")))
      alerts.accountCreated((UUID) rows.getFirst().get("id"), "Google");
  }

  /** Creates preferences and default categories once for a newly provisioned account. */
  public void seedDefaults(Object id) {
    if (db.run("insert into user_preferences(user_id) values(:id) on conflict do nothing", "id", id)
        == 1) {
      seed(
          id,
          "INCOME",
          "Salary|Overtime|Bonus|Freelance|Business income|Interest|Investment income|Gifts|Other"
              + " income");
      seed(
          id,
          "EXPENSE",
          "Food & dining|Transportation|Fuel|Shopping|Family"
              + " support|Housing|Electricity|Water|Internet|Mobile"
              + " top-up|Entertainment|Education|Healthcare|Subscriptions|Travel|Gifts|Other"
              + " expenses");
    }
  }

  private void seed(Object u, String type, String names) {
    String[] palette = {"#3485ef", "#38bdf8", "#a78bfa", "#f59e0b", "#34bca2", "#fb7185"};
    int i = 0;
    for (String name : names.split("\\|"))
      db.run(
          "insert into categories(user_id,name,type,color) values(:u,:n,:t,:c)",
          "u",
          u,
          "n",
          name,
          "t",
          type,
          "c",
          palette[i++ % palette.length]);
  }

  private OAuth2AuthenticationException denied() {
    return new OAuth2AuthenticationException(new OAuth2Error("access_denied"));
  }
}
