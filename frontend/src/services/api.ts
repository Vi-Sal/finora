import { localMessage } from "../i18n/core";
import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useUI } from "../stores/ui";
export class ApiError extends Error {
  constructor(
    public status: number,
    detail: string,
    public code?: string,
  ) {
    super(localMessage(detail));
  }
}
/** Why the last silent refresh failed, shown once on the sign-in screen. */
export const SIGNED_OUT_REASON = "finora-signed-out-reason";
let csrf: Promise<{ header: string; token: string }> | undefined;
export function resetCsrf() {
  csrf = undefined;
}
// Paths that must never trigger a silent refresh (they are the auth flow itself).
const NO_REFRESH = [
  "/auth/login",
  "/auth/refresh",
  "/auth/csrf",
  "/auth/logout",
  "/auth/options",
  "/auth/username/check",
  "/auth/forgot-password",
];
const NO_REFRESH_PREFIX = ["/auth/register/", "/auth/reset-password/", "/auth/admin/"];
let refreshing: Promise<boolean> | undefined;
/**
 * Exchanges the HttpOnly "keep me signed in" cookie for a new session. Single-flight: concurrent
 * 401s share one refresh, so the rotating token is used once.
 */
export function refreshSession(): Promise<boolean> {
  refreshing ??= (async () => {
    try {
      resetCsrf();
      await api("/auth/refresh", "POST");
      resetCsrf();
      return true;
    } catch (e) {
      const code = (e as ApiError).code;
      if (code === "SIGNED_IN_ELSEWHERE" || code === "REUSED")
        sessionStorage.setItem(SIGNED_OUT_REASON, (e as Error).message);
      return false;
    } finally {
      setTimeout(() => (refreshing = undefined), 0);
    }
  })();
  return refreshing;
}
export async function api<T>(
  path: string,
  method = "GET",
  body?: unknown,
  key?: string,
  retried = false,
): Promise<T> {
  const headers: Record<string, string> = { Accept: "application/json" };
  if (method !== "GET") {
    csrf ??= fetch("/api/v1/auth/csrf", { cache: "no-store" })
      .then(async (r) => {
        if (!r.ok) throw new Error("Could not secure the request.");
        return r.json();
      })
      .catch((e) => {
        csrf = undefined;
        throw e;
      });
    const token = await csrf;
    headers[token.header] = token.token;
    headers["Content-Type"] = "application/json";
    headers["Idempotency-Key"] = key || crypto.randomUUID();
  }
  const res = await fetch("/api/v1" + path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify(body),
    cache: "no-store",
  });
  if (!res.ok) {
    if (
      res.status === 401 &&
      !retried &&
      !NO_REFRESH.includes(path) &&
      !NO_REFRESH_PREFIX.some((p) => path.startsWith(p))
    ) {
      // The session expired: try the refresh cookie once, then repeat the request.
      if (await refreshSession()) return api<T>(path, method, body, key, true);
    }
    if (res.status === 401 && !path.startsWith("/auth/")) {
      resetCsrf();
      window.dispatchEvent(new Event("finora-expired"));
    }
    if (res.status === 403) resetCsrf();
    const err = await res.json().catch(() => ({}));
    if (err.code === "PASSWORD_CHANGE_REQUIRED")
      window.dispatchEvent(new Event("finora-password-change"));
    throw new ApiError(
      res.status,
      err.detail ||
        {
          401: "Please sign in again.",
          403: "Access denied. Refresh your session and try again.",
          404: "Record could not be found.",
        }[res.status] ||
        "Could not complete this request. Please try again.",
      err.code,
    );
  }
  const text = await res.text();
  return (text ? JSON.parse(text) : undefined) as T;
}
export const useData = <T>(path: string, enabled = true) =>
  useQuery<T>({ queryKey: [path], queryFn: () => api<T>(path), enabled });
export function useSave() {
  const client = useQueryClient();
  return useMutation({
    mutationFn: ({
      path,
      method = "POST",
      body,
      key,
    }: {
      path: string;
      method?: string;
      body?: unknown;
      key?: string;
    }) => api(path, method, body, key),
    onSuccess: async () => {
      await client.invalidateQueries();
    },
    onError: (e) => useUI.getState().notify(e.message),
  });
}
export function params(data: Record<string, unknown>) {
  const q = new URLSearchParams();
  Object.entries(data).forEach(([k, v]) => {
    if (v !== undefined && v !== null && v !== "") q.set(k, String(v));
  });
  return q.size ? "?" + q : "";
}
