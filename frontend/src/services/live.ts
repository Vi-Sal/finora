import { useEffect } from "react";
import { useQueryClient, type QueryClient } from "@tanstack/react-query";
import { api } from "./api";
import { useUI } from "../stores/ui";

/** Closed by the server because the sign-in ended (signed out, another device, expiry). */
const SIGNED_OUT = 4401;
const MAX_DELAY = 30_000;

type LiveMessage = { type: "ready" | "changed"; action?: string; source?: string };

const TELEGRAM_TOASTS: Record<string, string> = {
  TRANSACTION_POSTED: "New record from Telegram",
  TRANSACTION_EDITED: "Record updated from Telegram",
  TRANSACTION_DELETED: "Record removed from Telegram",
};

/**
 * Keeps every page current in real time. The server pushes a "changed" signal over
 * /api/v1/live (authenticated by the HttpOnly session cookie) whenever this user's data changes
 * — from Telegram, another tab or the recurring scheduler — and all queries are refetched, so
 * balances, budgets and reports recalculate without a reload. No financial data travels over
 * the socket.
 */
export function useLiveUpdates() {
  const client = useQueryClient();
  useEffect(() => connectLive(client), [client]);
}

export function connectLive(client: QueryClient): () => void {
  if (typeof WebSocket === "undefined") return () => undefined;
  let socket: WebSocket | undefined,
    retry: ReturnType<typeof setTimeout> | undefined,
    debounce: ReturnType<typeof setTimeout> | undefined,
    ping: ReturnType<typeof setInterval> | undefined,
    delay = 1000,
    connectedBefore = false,
    announced = false,
    stopped = false;

  // Several changes in a burst (a transfer, a recurring run) cause one refetch.
  const refetch = () => {
    clearTimeout(debounce);
    debounce = setTimeout(() => {
      announced = false;
      client.invalidateQueries();
    }, 250);
  };

  const connect = () => {
    if (stopped) return;
    let opened = false;
    const scheme = location.protocol === "https:" ? "wss" : "ws";
    const ws = new WebSocket(`${scheme}://${location.host}/api/v1/live`);
    socket = ws;
    ws.onopen = () => {
      opened = true;
      delay = 1000;
      // Keeps proxies from closing an idle connection.
      ping = setInterval(() => ws.readyState === WebSocket.OPEN && ws.send("ping"), 25_000);
    };
    ws.onmessage = (event) => {
      let message: LiveMessage;
      try {
        message = JSON.parse(String(event.data));
      } catch {
        return;
      }
      if (message.type === "ready") {
        // Anything that changed while disconnected is picked up now.
        if (connectedBefore) refetch();
        connectedBefore = true;
      } else if (message.type === "changed") {
        refetch();
        // One toast per burst; the most specific (first) message wins.
        if (message.source === "TELEGRAM" && !announced) {
          announced = true;
          useUI
            .getState()
            .notify(TELEGRAM_TOASTS[message.action || ""] || "Updated from Telegram");
        }
      }
    };
    ws.onclose = async (event) => {
      clearInterval(ping);
      if (stopped || socket !== ws) return;
      if (!opened || event.code === SIGNED_OUT) {
        // Usually an expired 15-minute access token: a cheap authenticated call refreshes it
        // through the single-flight refresh. If the sign-in really ended, the app shows the
        // sign-in page and this hook unmounts.
        const ok = await api("/auth/me").then(
          () => true,
          () => false,
        );
        if (stopped) return;
        if (!ok) {
          client.invalidateQueries({ queryKey: ["/auth/me"] });
          return;
        }
      }
      retry = setTimeout(connect, delay);
      delay = Math.min(delay * 2, MAX_DELAY);
    };
  };

  // Returning to the tab reconnects at once instead of waiting for the back-off.
  const visible = () => {
    if (
      document.visibilityState === "visible" &&
      (!socket || socket.readyState === WebSocket.CLOSED)
    ) {
      clearTimeout(retry);
      delay = 1000;
      connect();
    }
  };
  document.addEventListener("visibilitychange", visible);
  connect();

  return () => {
    stopped = true;
    clearTimeout(retry);
    clearTimeout(debounce);
    clearInterval(ping);
    document.removeEventListener("visibilitychange", visible);
    socket?.close();
  };
}
