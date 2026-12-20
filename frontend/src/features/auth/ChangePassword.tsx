import { tr } from "../../i18n/core";
import { useState, type FormEvent } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { api, resetCsrf } from "../../services/api";
import { useUI } from "../../stores/ui";
import { AuthShell, NewPasswordFields, passwordProblem } from "./parts";
import Register, { usernameProblem } from "./Register";

export { passwordProblem } from "./parts";

/** Settings: change the password (current password required; other devices are signed out). */
export function PasswordForm({ username, onDone }: { username?: string; onDone?: () => void }) {
  const client = useQueryClient();
  const [current, setCurrent] = useState(""),
    [next, setNext] = useState(""),
    [confirm, setConfirm] = useState(""),
    [error, setError] = useState(""),
    [busy, setBusy] = useState(false);
  const problem = passwordProblem(next, confirm, username);
  const submit = async (e: FormEvent) => {
    e.preventDefault();
    if (problem || !current) return setError(problem || "Enter your current password.");
    setBusy(true);
    setError("");
    try {
      await api("/account/change-password", "POST", {
        current_password: current,
        new_password: next,
        confirm_password: confirm,
      });
      resetCsrf();
      setCurrent("");
      setNext("");
      setConfirm("");
      useUI.getState().notify("Password updated. Other devices were signed out.");
      await client.invalidateQueries();
      onDone?.();
    } catch (ex) {
      setError((ex as Error).message);
    } finally {
      setBusy(false);
    }
  };
  return (
    <form className="form" onSubmit={submit}>
      <label>
        {tr("Current password")}
        <input
          required
          type="password"
          autoComplete="current-password"
          value={current}
          onChange={(e) => setCurrent(e.target.value)}
        />
      </label>
      <NewPasswordFields password={next} confirm={confirm} onPassword={setNext} onConfirm={setConfirm} username={username} />
      {error && (
        <div className="error" role="alert">
          {tr(error)}
        </div>
      )}
      <button className="primary" disabled={busy || !current || !!problem}>
        {busy ? tr("Saving…") : tr("Change password")}
      </button>
    </form>
  );
}

/**
 * Existing accounts (created before Telegram verification) must upgrade once: choose a native
 * username, connect and verify Telegram, set a new password. The account id and all data stay.
 */
export default function AccountUpgrade({ username, fullName }: { username: string; fullName: string }) {
  return (
    <AuthShell>
      <Register
        kind="migration"
        initialName={fullName}
        initialUsername={usernameProblem(username) ? "" : username}
        onExit={async () => {
          await api("/auth/logout", "POST").catch(() => undefined);
          location.assign("/");
        }}
      />
    </AuthShell>
  );
}
