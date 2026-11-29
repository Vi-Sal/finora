package com.finora;

import java.util.*;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSenderImpl;

/** Test-only mail sender that keeps messages in memory instead of delivering them. */
public class CapturingMail extends JavaMailSenderImpl {
  public final List<SimpleMailMessage> sent = Collections.synchronizedList(new ArrayList<>());

  @Override
  public void send(SimpleMailMessage... messages) {
    sent.addAll(Arrays.asList(messages));
  }

  public String lastOneTimePassword() {
    if (sent.isEmpty()) return null;
    var m =
        java.util.regex.Pattern.compile("(?:One-time password: |minutes:\\s+)([A-Za-z0-9]{10})")
            .matcher(sent.getLast().getText());
    return m.find() ? m.group(1) : null;
  }
}
