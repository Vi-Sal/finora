package com.finora.telegram;

import java.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Bot setup at startup: registers the implemented commands (English and Khmer) and descriptions.
 * Webhook changes happen only when explicitly requested through TELEGRAM_WEBHOOK_AUTO_REGISTER or
 * TELEGRAM_ADMIN_TASK, never implicitly, so local runs cannot replace a production webhook.
 */
@Component
public class TelegramAdmin {
  private static final Logger log = LoggerFactory.getLogger(TelegramAdmin.class);
  private final TelegramProperties props;
  private final TelegramApi api;
  private final boolean autoRegister;
  private final String task;

  public TelegramAdmin(
      TelegramProperties props,
      TelegramApi api,
      @Value("${TELEGRAM_WEBHOOK_AUTO_REGISTER:false}") boolean autoRegister,
      @Value("${TELEGRAM_ADMIN_TASK:}") String task) {
    this.props = props;
    this.api = api;
    this.autoRegister = autoRegister;
    this.task = task;
  }

  @EventListener(ApplicationReadyEvent.class)
  public void setup() {
    if (!props.ready()) {
      if (props.enabled) log.warn("Telegram disabled: {}", props.problem());
      return;
    }
    try {
      api.call("getMe", Map.of());
      registerCommands();
      api.call("setMyDescription", Map.of("description", "Your money. Your goals. Your future. Track income, expenses, wallets, budgets and saving goals from Telegram."));
      api.call("setMyShortDescription", Map.of("short_description", "Your personal financial companion on Telegram."));
      if (autoRegister && !props.polling()) registerWebhook();
      switch (task) {
        case "register-webhook" -> registerWebhook();
        case "delete-webhook" -> {
          api.call("deleteWebhook", Map.of("drop_pending_updates", false));
          log.info("Telegram webhook removed");
        }
        case "webhook-info" -> {
          var info = api.call("getWebhookInfo", Map.of());
          log.info("Telegram webhook set={} pending={} lastError={}", !info.path("url").asText("").isEmpty(), info.path("pending_update_count").asInt(), info.path("last_error_message").asText(""));
        }
        default -> {}
      }
    } catch (TelegramApi.TelegramException ex) {
      log.warn("Telegram setup incomplete ({})", ex.code);
    }
  }

  public void registerCommands() {
    for (String lang : List.of("en", "km")) {
      var commands = new ArrayList<Map<String, String>>();
      for (var c : TelegramBot.COMMANDS)
        commands.add(Map.of("command", c.name(), "description", lang.equals("km") ? c.km() : c.en()));
      var body = new LinkedHashMap<String, Object>();
      body.put("commands", commands);
      if (lang.equals("km")) body.put("language_code", "km");
      api.call("setMyCommands", body);
    }
    api.call("setChatMenuButton", Map.of("menu_button", Map.of("type", "commands")));
    log.info("Telegram commands registered: {}", TelegramBot.COMMANDS.size());
  }

  public void registerWebhook() {
    if (props.webhookUrl.isBlank() || !props.webhookUrl.startsWith("https://"))
      throw new TelegramApi.TelegramException(0, "TELEGRAM_WEBHOOK_URL must be an https URL", true, 0);
    api.call(
        "setWebhook",
        Map.of(
            "url", props.webhookUrl,
            "secret_token", props.webhookSecret,
            "allowed_updates", List.of("message", "callback_query", "my_chat_member"),
            "max_connections", 5,
            "drop_pending_updates", false));
    log.info("Telegram webhook registered");
  }
}
