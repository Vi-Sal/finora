import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useUI } from "../stores/ui";
export class ApiError extends Error {
  constructor(
    public status: number,
    detail: string,
  ) {
    super(detail);
  }
}
let csrf: Promise<{ header: string; token: string }> | undefined;
export function resetCsrf() {
  csrf = undefined;
}
export async function api<T>(
  path: string,
  method = "GET",
  body?: unknown,
  key?: string,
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
    if (res.status === 401 && path !== "/auth/me") {
      resetCsrf();
      window.dispatchEvent(new Event("finora-expired"));
    }
    if (res.status === 403) resetCsrf();
    const err = await res.json().catch(() => ({}));
    throw new ApiError(
      res.status,
      err.detail ||
        {
          401: "Please sign in again.",
          403: "Access denied. Refresh your session and try again.",
          404: "Record could not be found.",
        }[res.status] ||
        "Could not complete this request. Please try again.",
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
