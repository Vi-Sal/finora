import { afterEach, beforeEach, describe, expect, it, vi } from "vitest";
import { QueryClient } from "@tanstack/react-query";
import { connectLive } from "./live";
import { useUI } from "../stores/ui";

class FakeSocket {
  static OPEN = 1;
  static CLOSED = 3;
  static all: FakeSocket[] = [];
  readyState = 0;
  sent: string[] = [];
  onopen?: () => void;
  onmessage?: (e: { data: string }) => void;
  onclose?: (e: { code: number }) => void;
  constructor(public url: string) {
    FakeSocket.all.push(this);
  }
  send(v: string) {
    this.sent.push(v);
  }
  close() {
    this.readyState = 3;
  }
  open() {
    this.readyState = 1;
    this.onopen?.();
  }
  receive(v: unknown) {
    this.onmessage?.({ data: JSON.stringify(v) });
  }
}

describe("live updates", () => {
  beforeEach(() => {
    vi.useFakeTimers();
    FakeSocket.all = [];
    vi.stubGlobal("WebSocket", FakeSocket);
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it("refetches once per burst of changes and announces Telegram bookings", async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, "invalidateQueries").mockResolvedValue();
    const stop = connectLive(client);
    const ws = FakeSocket.all[0];
    expect(ws.url).toMatch(/^ws:\/\/.+\/api\/v1\/live$/);
    ws.open();
    ws.receive({ type: "ready" });
    vi.advanceTimersByTime(500);
    expect(invalidate).not.toHaveBeenCalled(); // first connection: data is already fresh

    ws.receive({ type: "changed", action: "TRANSACTION_POSTED", source: "TELEGRAM" });
    ws.receive({ type: "changed", action: "WEB_UPDATE", source: "WEB" });
    vi.advanceTimersByTime(300);
    expect(invalidate).toHaveBeenCalledTimes(1);
    expect(useUI.getState().toast).toBe("New record from Telegram");
    stop();
  });

  it("reconnects with back-off and catches up on what it missed", async () => {
    const client = new QueryClient();
    const invalidate = vi.spyOn(client, "invalidateQueries").mockResolvedValue();
    const stop = connectLive(client);
    const first = FakeSocket.all[0];
    first.open();
    first.receive({ type: "ready" });
    first.onclose?.({ code: 1006 }); // network drop after a successful connection
    await vi.advanceTimersByTimeAsync(1000);
    expect(FakeSocket.all).toHaveLength(2);
    const second = FakeSocket.all[1];
    second.open();
    second.receive({ type: "ready" });
    vi.advanceTimersByTime(300);
    expect(invalidate).toHaveBeenCalledTimes(1);
    stop();
    expect(second.readyState).toBe(FakeSocket.CLOSED);
  });
});
