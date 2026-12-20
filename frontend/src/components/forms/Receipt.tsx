import { tr } from "../../i18n/core";
import { useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { useData, api } from "../../services/api";
import type { Datum } from "../../types";
export async function uploadReceipt(id: string, file: File) {
  const token = await api<{ header: string; token: string }>("/auth/csrf");
  const data = new FormData();
  data.append("file", file);
  const res = await fetch("/api/v1/transactions/" + id + "/receipts", {
    method: "POST",
    headers: { [token.header]: token.token },
    body: data,
  });
  if (!res.ok) {
    const p = await res.json().catch(() => ({}));
    throw Error(p.detail || "Could not upload receipt.");
  }
}
export function Receipts({ id }: { id: string }) {
  const cfg = useData<{ enabled: boolean }>("/receipts/config"),
    q = useData<Datum[]>("/transactions/" + id + "/receipts"),
    client = useQueryClient(),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  return (
    <section>
      <h2>{tr("Receipts")}</h2>
      {q.data?.map((r, i) => (
        <a
          key={String(r.id)}
          className="item-link"
          href={"/api/v1/receipts/" + r.id}
        >
          {tr("Download receipt")} {i + 1} · {r.media_type}
        </a>
      ))}
      {cfg.data?.enabled ? (
        <label>
          {tr("Add receipt (up to 5 MiB)")}
          <input
            type="file"
            accept="image/jpeg,image/png,image/webp,application/pdf"
            disabled={busy}
            onChange={async (e) => {
              const file = e.target.files?.[0];
              if (!file) return;
              setBusy(true);
              setError("");
              try {
                await uploadReceipt(id, file);
                await client.invalidateQueries({
                  queryKey: ["/transactions/" + id + "/receipts"],
                });
              } catch (ex) {
                setError((ex as Error).message);
              } finally {
                setBusy(false);
              }
            }}
          />
        </label>
      ) : (
        <small>{tr("Private receipt storage is unavailable.")}</small>
      )}
      {error && <p role="alert">{error}</p>}
    </section>
  );
}
