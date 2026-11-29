package com.finora;

import static org.junit.jupiter.api.Assertions.*;

import com.finora.config.KeepAwake;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class KeepAwakeTest {
  @Test
  void pingsTheConfiguredPublicUrlAndIsOffWithoutOne() throws Exception {
    var hits = new AtomicInteger();
    var agent = new StringBuilder();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/api/v1/ping",
        ex -> {
          hits.incrementAndGet();
          agent.setLength(0);
          agent.append(ex.getRequestHeaders().getFirst("User-Agent"));
          byte[] body = "{\"status\":\"ok\"}".getBytes();
          ex.sendResponseHeaders(200, body.length);
          ex.getResponseBody().write(body);
          ex.close();
        });
    server.start();
    try {
      var awake = new KeepAwake(true, "http://127.0.0.1:" + server.getAddress().getPort() + "/");
      assertEquals("/api/v1/ping", awake.target().getPath());
      awake.tick();
      awake.tick();
      assertEquals(2, hits.get());
      assertEquals("Finora-KeepAwake", agent.toString());
    } finally {
      server.stop(0);
    }
    // A failing ping never throws into the scheduler.
    assertDoesNotThrow(new KeepAwake(true, "http://127.0.0.1:1")::tick);
    // Disabled locally (no URL), when switched off, or with a malformed URL.
    assertNull(new KeepAwake(true, "").target());
    assertNull(new KeepAwake(false, "https://finora.onrender.com").target());
    assertNull(new KeepAwake(true, "finora.onrender.com").target());
  }
}
