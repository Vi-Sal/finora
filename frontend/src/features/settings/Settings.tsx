import { categoryName, tr } from "../../i18n/core";
import { useState } from "react";
import {
  Plus,
  Download,
  LogOut,
  ShieldCheck,
  Trash2,
  KeyRound,
} from "lucide-react";
import { PasswordForm } from "../auth/ChangePassword";
import { useQueryClient } from "@tanstack/react-query";
import { useWorkspace } from "../../app/context";
import { useUI } from "../../stores/ui";
import { api, useData, useSave } from "../../services/api";
import {
  Card,
  ThemeSwitch,
  Busy,
  ErrorBox,
} from "../../components/glass/System";
import { GlassModal } from "../../components/ui/dialog";
import {
  Editor,
  choices,
  opts,
  type Field,
} from "../../components/forms/Fields";
import { localToday, shortDate, label } from "../../utils/format";
import type { Datum } from "../../types";
import { TelegramCard } from "./Telegram";
import { Link } from "react-router-dom";
import { Palette } from "lucide-react";
import { useAppearance } from "../../themes/appearance";
import { themeInfo } from "../../themes/theme.registry";
import { Avatar, ownAvatarUrl } from "../../components/ui/avatar";
export default function Settings() {
  const client = useQueryClient();
  const appearance = useAppearance((st) => st.settings);
  const { user, prefs } = useWorkspace(),
    save = useSave(),
    cats = useData<Datum[]>("/categories"),
    rates = useData<Datum[]>("/exchange-rates"),
    wallets = useData<Datum[]>("/wallets"),
    [panel, setPanel] = useState(""),
    [category, setCategory] = useState<Datum>({}),
    [confirmation, confirm] = useState(""),
    [deletePassword, setDeletePassword] = useState(""),
    [busy, setBusy] = useState(false),
    hide = useUI((s) => s.privacy);
  const patch = (body: Record<string, unknown>) =>
    save.mutate({ path: "/preferences", method: "PATCH", body });
  const fields: Field[] = [
    {
      key: "currency",
      label: "Base currency",
      type: "select",
      options: opts(["USD", "KHR"]),
    },
    { key: "timezone", label: "Time zone (IANA)", required: true },
    {
      key: "default_wallet",
      label: "Default wallet",
      type: "select",
      options: [
        { value: "", label: tr("Choose at entry") },
        ...choices((wallets.data || []).filter((w) => !w.archived)),
      ],
    },
    {
      key: "week_start",
      label: "First day of week",
      type: "select",
      options: [
        "Monday",
        "Tuesday",
        "Wednesday",
        "Thursday",
        "Friday",
        "Saturday",
        "Sunday",
      ].map((v, i) => ({ value: String(i + 1), label: tr(v) })),
    },
    {
      key: "cycle_start",
      label: "Monthly cycle start day",
      min: "1",
      max: "28",
      type: "number",
    },
    {
      key: "safety_buffer",
      label: "Safety buffer in base currency",
      min: "0",
      type: "number",
    },
  ];
  return (
    <>
      <div className="page-head">
        <div>
          <h1>{tr("Settings")}</h1>
          <p>{tr("Your account and financial preferences.")}</p>
        </div>
      </div>
      <div className="settings-grid">
        <TelegramCard />
        <Card>
          <h2>{tr("Profile")}</h2>
          <div className="profile-block">
            <Avatar name={user.full_name} text={user.full_name[0]} src={ownAvatarUrl(user.avatar_version)} />
            <span>
              <strong>{user.full_name}</strong>
              <small>
                {user.username ? tr("Username: ") + user.username : ""}
                {user.telegram_username ? " · Telegram @" + user.telegram_username + " ✓" : ""}
              </small>
            </span>
          </div>
          {user.telegram_connected && (
            <label className="setting-line">
              <span>
                {tr("Use my Telegram photo")}
                <small className="setting-hint">
                  {user.use_telegram_photo === false
                    ? tr("Off: initials are shown and no photo is stored.")
                    : user.avatar_version
                      ? tr("Copied from your Telegram profile.")
                      : tr("No photo found yet. Telegram may hide it under its privacy settings.")}
                </small>
              </span>
              <input
                type="checkbox"
                checked={user.use_telegram_photo !== false}
                onChange={async (e) => {
                  try {
                    await api("/account/avatar-preference", "PATCH", { use_telegram_photo: e.target.checked });
                    useUI.getState().notify(e.target.checked ? "Fetching your Telegram photo…" : "Photo removed");
                    await client.invalidateQueries({ queryKey: ["/auth/me"] });
                  } catch (err) {
                    useUI.getState().notify((err as Error).message);
                  }
                }}
              />
            </label>
          )}
          <dl className="security-facts">
            <div>
              <dt>{tr("Phone (optional)")}</dt>
              <dd>
                {user.has_phone ? (
                  <>
                    {user.phone_masked}{" "}
                    <small>{tr("shared from Telegram")}</small>{" "}
                    <button
                      className="text-button"
                      onClick={async () => {
                        if (!window.confirm(tr("Remove your phone number from Finora?"))) return;
                        try {
                          await api("/account/phone-number", "DELETE");
                          useUI.getState().notify("Phone number removed");
                          await client.invalidateQueries({ queryKey: ["/auth/me"] });
                        } catch (e) {
                          useUI.getState().notify((e as Error).message);
                        }
                      }}
                    >
                      {tr("Remove")}
                    </button>
                  </>
                ) : (
                  <small>{tr("Not added. You can share it from Finora Bot during sign-up.")}</small>
                )}
              </dd>
            </div>
          </dl>
          <div className="actions">
            <button onClick={() => setPanel("profile")}>{tr("Edit name")}</button>
            <button onClick={() => setPanel("password")}>
              <KeyRound size={14} />
              {tr("Change password")}
            </button>
            <button
              title={tr("Ends every other session and forgets every remembered device")}
              onClick={async () => {
                if (
                  !window.confirm(
                    tr("Sign out of every browser and device, including this one?"),
                  )
                )
                  return;
                try {
                  await api("/auth/sessions/revoke-all", "POST");
                  await api("/auth/logout", "POST");
                  location.assign("/");
                } catch (e) {
                  useUI.getState().notify((e as Error).message);
                }
              }}
            >
              {tr("Sign out everywhere")}
            </button>
            <button
              onClick={async () => {
                try {
                  await api("/auth/logout", "POST");
                  location.assign("/");
                } catch (e) {
                  useUI.getState().notify((e as Error).message);
                }
              }}
            >
              <LogOut size={14} />
              {tr("Sign out")}
            </button>
          </div>
        </Card>
        <Card className="appearance-card">
          <h2>
            <Palette size={18} />
            {tr("Appearance")}
          </h2>
          <div className="item-link">
            <span>
              <strong>{themeInfo(appearance.theme).name}</strong>
              <small>{tr("Theme, wallpaper, glass, illustrations, motion and density.")}</small>
            </span>
            <ThemeSwitch />
          </div>
          <Link className="primary appearance-open" to="/settings/appearance">
            <Palette size={16} /> {tr("Open Appearance Studio")}
          </Link>
        </Card>
        <Card>
          <h2>{tr("Financial preferences")}</h2>
          <dl>
            <div>
              <dt>{tr("Base currency")}</dt>
              <dd>{prefs.currency}</dd>
            </div>
            <div>
              <dt>{tr("Time zone")}</dt>
              <dd>{prefs.timezone}</dd>
            </div>
            <div>
              <dt>{tr("Cycle begins")}</dt>
              <dd>{tr("Day")} {prefs.cycle_start}</dd>
            </div>
          </dl>
          <button onClick={() => setPanel("finance")}>{tr("Edit preferences")}</button>
        </Card>
        <Card>
          <h2>{tr("Exchange rates")}</h2>
          <p>
            {tr("Set Khmer riel per US dollar. Posted conversions retain their recorded rate.")}
          </p>
          {rates.error ? (
            <ErrorBox error={rates.error} />
          ) : (
            rates.data?.slice(0, 6).map((r) => (
              <div className="item-link" key={String(r.id)}>
                {shortDate(r.effective_date)}
                <span className="row-end">
                  <b>
                    {hide
                      ? "••••"
                      : "៛" +
                        Number(r.khr_per_usd).toLocaleString("en-US", {
                          maximumFractionDigits: 4,
                        })}
                  </b>
                  <button
                    className="icon"
                    aria-label={tr("Remove rate for ") + shortDate(r.effective_date)}
                    title={tr("Remove rate")}
                    onClick={() => {
                      if (
                        window.confirm(
                          tr("Remove this rate? Posted transactions keep their recorded rate."),
                        )
                      )
                        save.mutate({
                          path: "/exchange-rates/" + r.id,
                          method: "DELETE",
                        });
                    }}
                  >
                    <Trash2 size={14} />
                  </button>
                </span>
              </div>
            ))
          )}
          <button onClick={() => setPanel("rate")}>
            <Plus size={15} />
            {tr("Set rate")}
          </button>
        </Card>
        <Card>
          <div className="card-head">
            <h2>{tr("Categories")}</h2>
            <button
              onClick={() => {
                setCategory({});
                setPanel("category");
              }}
            >
              <Plus size={15} />
              {tr("Add")}
            </button>
          </div>
          <div className="category-list">
            {cats.isLoading ? (
              <Busy />
            ) : cats.error ? (
              <ErrorBox error={cats.error} />
            ) : (
              cats.data
                ?.filter((c) => !c.archived)
                .map((c) => (
                  <div className="item-link" key={String(c.id)}>
                    <span>
                      {categoryName(String(c.name), c.builtin_category)}
                      <small>
                        {label(c.type)}
                        {c.favorite ? tr(" · Favorite") : ""}
                        {c.is_global ? " · Finora" : ""}
                      </small>
                    </span>
                    {c.is_global ? (
                      <span className="status-pill status-active" title={tr("Added by Finora for everyone. Only the administrator can change it.")}>
                        {tr("Global")}
                      </span>
                    ) : (
                      <>
                    <button
                      aria-label={tr("Edit ") + c.name}
                      onClick={() => {
                        setCategory(c);
                        setPanel("category");
                      }}
                    >
                      {tr("Edit")}
                    </button>
                    <button
                      aria-label={tr("Archive ") + c.name}
                      onClick={() => {
                        if (window.confirm(tr("Archive this category?")))
                          save.mutate({
                            path: "/categories/" + c.id,
                            method: "DELETE",
                          });
                      }}
                    >
                      {tr("Archive")}
                    </button>
                      </>
                    )}
                  </div>
                ))
            )}
          </div>
        </Card>
        <Card>
          <h2>
            <ShieldCheck size={18} />
            {tr("Privacy & data")}
          </h2>
          <label className="setting-line">
            {tr("Hide financial balances")}
            <input
              type="checkbox"
              checked={appearance.hide_balances_by_default}
              onChange={(e) => {
                void useAppearance.getState().update({ hide_balances_by_default: e.target.checked });
                useUI.getState().setPrivacy(e.target.checked);
              }}
            />
          </label>
          <label className="setting-line">
            {tr("In-app notifications")}
            <input
              type="checkbox"
              checked={prefs.notifications_enabled}
              onChange={(e) =>
                patch({ notifications_enabled: e.target.checked })
              }
            />
          </label>
          <div className="actions wrap">
            <a className="secondary" href="/api/v1/transactions/export">
              <Download size={14} />
              {tr("Transactions CSV")}
            </a>
            <a className="secondary" href="/api/v1/users/me/export">
              <Download size={14} />
              {tr("All records")}
            </a>
          </div>
          <button className="danger" onClick={() => setPanel("delete")}>
            {tr("Delete account")}
          </button>
        </Card>
      </div>
      {panel === "profile" && (
        <Editor
          title={tr("Profile name")}
          fields={[
            {
              key: "full_name",
              label: "Full name",
              required: true,
              value: user.full_name,
            },
          ]}
          path="/users/me"
          method="PATCH"
          onClose={() => setPanel("")}
        />
      )}
      {panel === "finance" && (
        <Editor
          title={tr("Financial preferences")}
          fields={fields}
          initial={{ ...prefs }}
          path="/preferences"
          method="PATCH"
          onClose={() => setPanel("")}
        />
      )}
      {panel === "password" && (
        <GlassModal title={tr("Change password")} onClose={() => setPanel("")}>
          <PasswordForm
            username={user.username || ""}
            onDone={() => setPanel("")}
          />
        </GlassModal>
      )}
      {panel === "rate" && (
        <Editor
          title={tr("Exchange rate")}
          fields={[
            {
              key: "khr_per_usd",
              label: "KHR per 1 USD",
              type: "number",
              required: true,
              min: ".00000001",
              step: ".00000001",
            },
            {
              key: "effective_date",
              label: "Effective date",
              type: "date",
              required: true,
              value: localToday(prefs.timezone),
            },
          ]}
          path="/exchange-rates"
          onClose={() => setPanel("")}
        />
      )}
      {panel === "category" && (
        <Editor
          title={category.id ? tr("Edit category") : tr("New category")}
          path={"/categories" + (category.id ? "/" + category.id : "")}
          method={category.id ? "PUT" : "POST"}
          initial={category}
          fields={[
            { key: "name", label: "Name", required: true },
            {
              key: "type",
              label: "Type",
              type: "select",
              options: opts(
                category.id ? [String(category.type)] : ["EXPENSE", "INCOME"],
              ),
            },
            { key: "color", label: "Color", type: "color", value: "#2563eb" },
            { key: "icon", label: "Icon", value: "Tag" },
            { key: "favorite", label: "Favorite category", type: "checkbox" },
          ]}
          onClose={() => setPanel("")}
        />
      )}
      {panel === "delete" && (
        <GlassModal
          title={tr("Delete your Finora account")}
          onClose={() => setPanel("")}
        >
          <p>
            {tr("This permanently removes your profile and financial records. Database backups follow your provider’s retention period.")}{" "}
            {tr("Confirm with your current password.")}
          </p>
          <form
            className="form"
            onSubmit={async (e) => {
              e.preventDefault();
              setBusy(true);
              try {
                await api("/users/me", "DELETE", {
                  confirmation,
                  password: deletePassword || null,
                });
                location.assign("/");
              } catch (ex) {
                useUI.getState().notify((ex as Error).message);
              } finally {
                setBusy(false);
              }
            }}
          >
            <label>
              {tr("Type DELETE FINORA")}
              <input
                value={confirmation}
                onChange={(e) => confirm(e.target.value)}
              />
            </label>
            <label>
              {tr("Current password")}
              <input
                type="password"
                autoComplete="current-password"
                value={deletePassword}
                onChange={(e) => setDeletePassword(e.target.value)}
              />
            </label>
            <button
              className="danger"
              disabled={
                confirmation !== "DELETE FINORA" ||
                busy ||
                !deletePassword
              }
            >
              {tr("Permanently delete account")}
            </button>
          </form>
        </GlassModal>
      )}
    </>
  );
}
