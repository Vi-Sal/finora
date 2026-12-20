import { tr } from "../../i18n/core";
import { useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { Card, Empty, GlassSkeleton } from "../../components/glass/System";
import { api, useData } from "../../services/api";
import { useUI } from "../../stores/ui";
import type { Datum, Profile } from "../../types";
import { PasswordForm } from "../auth/ChangePassword";
import { signOut } from "./AdminShell";
import { when } from "./common";

export function AdminSettings({ user }: { user: Profile }) {
  const client = useQueryClient();
  const [name, setName] = useState(user.full_name),
    [busy, setBusy] = useState(false);
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("ACCOUNT")}</p>
          <h1>{tr("Settings")}</h1>
          <p>{tr("Your administrator profile.")}</p>
        </div>
      </div>
      <Card>
        <form
          className="form"
          onSubmit={async (e) => {
            e.preventDefault();
            setBusy(true);
            try {
              await api("/admin/profile", "PATCH", { full_name: name });
              await client.invalidateQueries({ queryKey: ["/auth/me"] });
              useUI.getState().notify("Profile updated");
            } catch (ex) {
              useUI.getState().notify((ex as Error).message);
            } finally {
              setBusy(false);
            }
          }}
        >
          <label>{tr("Full name")}<input value={name} maxLength={100} onChange={(e) => setName(e.target.value)} /></label>
          <label>{tr("Username")}<input value={user.username || ""} disabled /></label>
          <label>Telegram<input value={user.telegram_username ? "@" + user.telegram_username : "Connected"} disabled /></label>
          <button className="primary" disabled={busy || name.trim().length < 2}>{busy ? tr("Saving…") : tr("Save")}</button>
        </form>
      </Card>
    </div>
  );
}

export function AdminSecurity({ user }: { user: Profile }) {
  const client = useQueryClient();
  const sessions = useData<Datum[]>("/auth/sessions");
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("ACCOUNT")}</p>
          <h1>{tr("Security")}</h1>
          <p>
            {tr("Administrator sign-in always needs your password and a Telegram code. Sessions end after 15 idle minutes or 8 hours, and sensitive actions ask for a fresh code.")}
          </p>
        </div>
      </div>
      <Card>
        <h2>{tr("Change password")}</h2>
        <PasswordForm username={user.username || ""} />
      </Card>
      <Card>
        <h2>{tr("Sessions")}</h2>
        {sessions.isLoading ? <GlassSkeleton /> : !sessions.data?.length ? <Empty title={tr("No sessions")}>—</Empty> : (
          <ul className="admin-list">
            {sessions.data.map((s, i) => (
              <li key={i}>
                <span>
                  <strong>{s.current ? tr("This device") : String(s.user_agent || "Device").slice(0, 60)}</strong>
                  <small>{tr("Started")} {when(s.created_at)} {tr("· last used")} {when(s.last_used_at)}</small>
                </span>
              </li>
            ))}
          </ul>
        )}
        <button
          className="danger"
          onClick={async () => {
            if (!window.confirm(tr("Sign out of the administrator console everywhere, including here?"))) return;
            await api("/auth/sessions/revoke-all", "POST").catch(() => undefined);
            await signOut(client);
          }}
        >
          {tr("Sign out everywhere")}
        </button>
      </Card>
    </div>
  );
}
