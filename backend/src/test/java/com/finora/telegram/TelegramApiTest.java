package com.finora.telegram;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class TelegramApiTest {
  @Test
  void dropsUrlButtonsThatTelegramRejects() {
    var kb = TelegramApi.keyboard(
        List.of(TelegramApi.link("Web", "http://localhost:8080/settings")),
        List.of(TelegramApi.link("Web", "https://finora.onrender.com"), TelegramApi.button("Home", "m:home")));
    @SuppressWarnings("unchecked")
    var rows = (List<List<Map<String, Object>>>) kb.get("inline_keyboard");
    assertThat(rows).hasSize(1);
    assertThat(rows.getFirst()).hasSize(2);
    assertThat(TelegramApi.publicUrl("http://127.0.0.1:8080")).isFalse();
    assertThat(TelegramApi.publicUrl("http://192.168.1.5:8080")).isFalse();
    assertThat(TelegramApi.publicUrl("https://example.com/x")).isTrue();
  }
}
