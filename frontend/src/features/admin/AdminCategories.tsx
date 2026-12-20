import { categoryName, tr } from "../../i18n/core";
import { useState } from "react";
import { useQueryClient } from "@tanstack/react-query";
import { Archive, Pencil, Plus, RotateCcw } from "lucide-react";
import { Card, Empty, ErrorBox, GlassSkeleton } from "../../components/glass/System";
import { GlassModal } from "../../components/ui/dialog";
import { api, useData } from "../../services/api";
import { useUI } from "../../stores/ui";
import { count, Kpi } from "./common";

type GlobalCategory = {
  id: string;
  name: string;
  type: "INCOME" | "EXPENSE";
  icon: string;
  color: string;
  archived: boolean;
  version: number;
  accounts: number;
  transactions: number;
  users_using: number;
  builtin: boolean;
};
type Draft = { id?: string; name: string; type: "INCOME" | "EXPENSE"; color: string; icon: string; version?: number };

const PATH = "/admin/categories";
export const CATEGORY_ICONS = [
  "Tag", "Wallet", "Briefcase", "Gift", "Utensils", "Car", "Home", "ShoppingBag", "Heart",
  "GraduationCap", "Plane", "Zap", "Smartphone", "Film", "PiggyBank", "TrendingUp", "Coins",
];
const COLORS = ["#2563EB", "#38BDF8", "#A78BFA", "#F59E0B", "#34BCA2", "#FB7185", "#64748B"];

/**
 * Global income and expense categories (Finora 2.1). Each one is copied into every personal
 * account for selection. This page never sees or changes amounts, transactions or balances.
 */
export default function AdminCategories() {
  const client = useQueryClient(),
    notify = useUI((s) => s.notify),
    list = useData<GlobalCategory[]>(PATH),
    [draft, setDraft] = useState<Draft | null>(null),
    [busy, setBusy] = useState(false),
    [error, setError] = useState(""),
    [filter, setFilter] = useState<"ALL" | "INCOME" | "EXPENSE" | "ARCHIVED">("ALL"),
    [sort, setSort] = useState<"USAGE" | "NAME">("USAGE");

  const run = async (work: () => Promise<unknown>, done: string) => {
    setBusy(true);
    setError("");
    try {
      await work();
      await client.invalidateQueries({ queryKey: [PATH] });
      notify(done);
      return true;
    } catch (e) {
      setError(e instanceof Error ? e.message : "Something went wrong.");
      return false;
    } finally {
      setBusy(false);
    }
  };
  const save = async () => {
    if (!draft) return;
    const body = { name: draft.name, type: draft.type, color: draft.color, icon: draft.icon, version: draft.version };
    const ok = await run(
      () => (draft.id ? api(PATH + "/" + draft.id, "PUT", body) : api(PATH, "POST", body)),
      draft.id ? "Category updated for every account" : "Category added for every account",
    );
    if (ok) setDraft(null);
  };
  const toggle = (c: GlobalCategory) =>
    run(
      () => api(`${PATH}/${c.id}/${c.archived ? "restore" : "archive"}`, "POST", {}),
      c.archived ? `${c.name}${tr(" is available again")}` : `${c.name}${tr(" is hidden from selection")}`,
    );

  const rows = (list.data || [])
    .filter((c) => (filter === "ARCHIVED" ? c.archived : !c.archived && (filter === "ALL" || c.type === filter)))
    .sort((a, b) =>
      sort === "NAME"
        ? a.type.localeCompare(b.type) || a.name.localeCompare(b.name)
        : Number(b.transactions) - Number(a.transactions) || a.name.localeCompare(b.name),
    );
  const active = (list.data || []).filter((c) => !c.archived);
  const used = active.reduce((n, c) => n + Number(c.transactions), 0);
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("MANAGEMENT")}</p>
          <h1>{tr("Global Categories")}</h1>
          <p>{tr("Income and expense categories every user can pick, with how often each is used. Counts only: amounts and records are never visible or editable here.")}</p>
        </div>
        <div className="actions">
          <button className="primary" onClick={() => { setError(""); setDraft({ name: "", type: "EXPENSE", color: COLORS[0], icon: "Tag" }); }}>
            <Plus size={16} /> {tr("New category")}
          </button>
        </div>
      </div>
      <div className="admin-kpis">
        <Kpi label={tr("Active categories")} value={list.data ? count(active.length) : "—"} />
        <Kpi label={tr("Income")} value={list.data ? count(active.filter((c) => c.type === "INCOME").length) : "—"} />
        <Kpi label={tr("Expense")} value={list.data ? count(active.filter((c) => c.type === "EXPENSE").length) : "—"} />
        <Kpi label={tr("Built-in")} value={list.data ? count(active.filter((c) => c.builtin).length) : "—"} hint={tr("Created with every account")} />
        <Kpi label={tr("Transactions categorised")} value={list.data ? count(used) : "—"} hint={tr("Recorded, all users")} />
        <Kpi label={tr("Unused")} value={list.data ? count(active.filter((c) => !Number(c.transactions)).length) : "—"} hint={tr("No transactions yet")} />
      </div>
      <Card>
        <div className="admin-filters">
          <div className="segments" role="tablist" aria-label={tr("Filter categories")}>
            {(["ALL", "EXPENSE", "INCOME", "ARCHIVED"] as const).map((f) => (
              <button key={f} role="tab" aria-selected={filter === f} className={filter === f ? "selected" : ""} onClick={() => setFilter(f)}>
                {f === "ALL" ? `${tr("All")} (${active.length})` : f === "ARCHIVED" ? tr("Archived") : f === "INCOME" ? tr("Income") : tr("Expense")}
              </button>
            ))}
          </div>
          <select aria-label={tr("Sort categories")} value={sort} onChange={(e) => setSort(e.target.value as "USAGE" | "NAME")}>
            <option value="USAGE">{tr("Most used first")}</option>
            <option value="NAME">{tr("By type and name")}</option>
          </select>
        </div>
        {list.error ? (
          <ErrorBox error={list.error} retry={() => list.refetch()} />
        ) : list.isLoading ? (
          <GlassSkeleton />
        ) : !rows.length ? (
          <Empty title={filter === "ARCHIVED" ? tr("Nothing archived") : tr("No global categories yet")}>
            {filter === "ARCHIVED" ? tr("Archived categories appear here.") : tr("Add one and every user can select it right away.")}
          </Empty>
        ) : (
          <div className="table-scroll">
            <table className="admin-table">
              <thead>
                <tr>
                  <th>{tr("Category")}</th>
                  <th>{tr("Type")}</th>
                  <th>{tr("Transactions")}</th>
                  <th>{tr("Users")}</th>
                  <th>{tr("Accounts")}</th>
                  <th>{tr("Status")}</th>
                  <th aria-label={tr("Actions")} />
                </tr>
              </thead>
              <tbody>
                {rows.map((c) => (
                  <tr key={c.id}>
                    <td>
                      <span className="category-name">
                        <i className="swatch" style={{ background: c.color }} aria-hidden="true" />
                        {categoryName(String(c.name), c.builtin)}
                        {c.builtin && <span className="status-pill status-neutral" title={tr("Created with every account since Finora 1.0")}>{tr("Built-in")}</span>}
                      </span>
                    </td>
                    <td>{c.type === "INCOME" ? tr("Income") : tr("Expense")}</td>
                    <td>
                      <strong>{count(c.transactions)}</strong>
                      {Number(c.transactions) > 0 && <small className="share"> · {Math.round((Number(c.transactions) / used) * 100)}%</small>}
                    </td>
                    <td>{count(c.users_using)}</td>
                    <td>{count(c.accounts)}</td>
                    <td>
                      <span className={"status-pill " + (c.archived ? "status-suspended" : "status-active")}>
                        {c.archived ? tr("Archived") : tr("Active")}
                      </span>
                    </td>
                    <td className="row-actions">
                      {!c.archived && (
                        <button className="text-button" aria-label={tr("Edit ") + c.name} disabled={busy}
                          onClick={() => { setError(""); setDraft({ ...c }); }}>
                          <Pencil size={14} /> {tr("Edit")}
                        </button>
                      )}
                      <button className="text-button" aria-label={(c.archived ? tr("Restore ") : tr("Archive ")) + c.name} disabled={busy}
                        onClick={() => {
                          if (c.archived || window.confirm(`${tr("Hide")} "${c.name}" ${tr("from selection for every user? Past records keep it.")}`)) void toggle(c);
                        }}>
                        {c.archived ? <><RotateCcw size={14} /> {tr("Restore")}</> : <><Archive size={14} /> {tr("Archive")}</>}
                      </button>
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {error && !draft && <div className="error" role="alert">{error}</div>}
      </Card>
      {draft && (
        <GlassModal title={draft.id ? tr("Edit global category") : tr("New global category")} onClose={() => setDraft(null)}>
          <form className="form" onSubmit={(e) => { e.preventDefault(); void save(); }}>
            <label>
              {tr("Name")}
              <input required maxLength={100} value={draft.name} autoFocus onChange={(e) => setDraft({ ...draft, name: e.target.value })} />
            </label>
            <label>
              {tr("Type")}
              <select value={draft.type} disabled={!!draft.id} onChange={(e) => setDraft({ ...draft, type: e.target.value as Draft["type"] })}>
                <option value="EXPENSE">{tr("Expense")}</option>
                <option value="INCOME">{tr("Income")}</option>
              </select>
              {draft.id && <small>{tr("The type can't change after creation because records already use it.")}</small>}
            </label>
            <label>
              {tr("Icon")}
              <select value={draft.icon} onChange={(e) => setDraft({ ...draft, icon: e.target.value })}>
                {CATEGORY_ICONS.map((i) => <option key={i} value={i}>{tr(i)}</option>)}
              </select>
            </label>
            <fieldset className="swatches">
              <legend>{tr("Colour")}</legend>
              {COLORS.map((c) => (
                <button type="button" key={c} className={"swatch-button" + (draft.color.toUpperCase() === c ? " selected" : "")}
                  style={{ background: c }} aria-label={tr("Colour ") + c} aria-pressed={draft.color.toUpperCase() === c}
                  onClick={() => setDraft({ ...draft, color: c })} />
              ))}
            </fieldset>
            <p className="hint">
              {draft.id
                ? tr("Changes reach every account's copy. A user who already has another category with the new name keeps the old name.")
                : tr("Every user gets this category to select. If someone already has one with the same name, theirs is linked instead of duplicated.")}
            </p>
            {error && <div className="error" role="alert">{error}</div>}
            <div className="actions">
              <button type="button" onClick={() => setDraft(null)}>{tr("Cancel")}</button>
              <button className="primary" disabled={busy || !draft.name.trim()}>{busy ? tr("Saving…") : draft.id ? tr("Save for everyone") : tr("Add for everyone")}</button>
            </div>
          </form>
        </GlassModal>
      )}
    </div>
  );
}
