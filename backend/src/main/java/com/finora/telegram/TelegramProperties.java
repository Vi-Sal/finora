package com.finora.telegram;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/** Telegram settings. Secrets stay server-side; {@link #ready()} fails closed when incomplete. */
@Component
public class TelegramProperties {
  public final boolean enabled;
  public final String username, token, webhookSecret, webhookUrl, mode, schedulerSecret, baseUrl;
  public final boolean notificationsEnabled, privateChatOnly;
  public final int linkTokenMinutes, approvalMinutes, actionMinutes, conversationMinutes;

  public TelegramProperties(
      @Value("${TELEGRAM_ENABLED:false}") boolean enabled,
      @Value("${TELEGRAM_BOT_USERNAME:FinoraPeronalFinanceBot}") String username,
      @Value("${TELEGRAM_BOT_TOKEN:}") String token,
      @Value("${TELEGRAM_WEBHOOK_SECRET:}") String webhookSecret,
      @Value("${TELEGRAM_WEBHOOK_URL:}") String webhookUrl,
      @Value("${TELEGRAM_MODE:webhook}") String mode,
      @Value("${TELEGRAM_SCHEDULER_SECRET:}") String schedulerSecret,
      @Value("${TELEGRAM_NOTIFICATIONS_ENABLED:true}") boolean notificationsEnabled,
      @Value("${TELEGRAM_PRIVATE_CHAT_ONLY:true}") boolean privateChatOnly,
      @Value("${TELEGRAM_LINK_TOKEN_TTL_MINUTES:5}") int linkTokenMinutes,
      @Value("${TELEGRAM_LINK_APPROVAL_TTL_MINUTES:5}") int approvalMinutes,
      @Value("${TELEGRAM_ACTION_TTL_MINUTES:10}") int actionMinutes,
      @Value("${TELEGRAM_CONVERSATION_TTL_MINUTES:15}") int conversationMinutes,
      @Value("${APP_BASE_URL:http://localhost:8080}") String baseUrl) {
    this.enabled = enabled;
    this.username = username;
    this.token = token;
    this.webhookSecret = webhookSecret;
    this.webhookUrl = webhookUrl;
    this.mode = mode;
    this.schedulerSecret = schedulerSecret;
    this.notificationsEnabled = notificationsEnabled;
    this.privateChatOnly = privateChatOnly;
    this.linkTokenMinutes = linkTokenMinutes;
    this.approvalMinutes = approvalMinutes;
    this.actionMinutes = actionMinutes;
    this.conversationMinutes = conversationMinutes;
    this.baseUrl = baseUrl.replaceAll("/+$", "");
  }

  /** True only when enabled and every required credential is present. */
  public boolean ready() {
    return enabled && !token.isBlank() && (polling() || webhookSecret.length() >= 16);
  }

  public boolean polling() {
    return "polling".equalsIgnoreCase(mode);
  }

  /** Sanitised reason the integration is unavailable, or null when ready. */
  public String problem() {
    if (!enabled) return "Telegram integration is disabled.";
    if (token.isBlank()) return "TELEGRAM_BOT_TOKEN is not configured.";
    if (!polling() && webhookSecret.length() < 16)
      return "TELEGRAM_WEBHOOK_SECRET must be at least 16 characters.";
    return null;
  }
}
