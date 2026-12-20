import { categoryName, tr } from "../../i18n/core";
import { useState } from "react";
import { Link } from "react-router-dom";
import { Plus, PieChart } from "lucide-react";
import { useData, useSave } from "../../services/api";
import { useUI } from "../../stores/ui";
import { useWorkspace } from "../../app/context";
import { Card, Busy, Empty, ErrorBox } from "../../components/glass/System";
import {
  Editor,
  choices,
  opts,
  type Field,
} from "../../components/forms/Fields";
import { money, range, shortDate } from "../../utils/format";
import type { Datum } from "../../types";
import { Mascot } from "../../components/theme/Illustrations";
export default function Budgets() {
  const q = useData<Datum[]>("/budgets"),
    cats = useData<Datum[]>("/categories"),
    save = useSave(),
    { prefs } = useWorkspace(),
    hide = useUI((s) => s.privacy),
    [edit, setEdit] = useState<Datum | null>(null),
    [arch, setArch] = useState(false);
  const dates = range(
    "This month",
    prefs.timezone,
    prefs.cycle_start,
    prefs.week_start,
  );
  const fields: Field[] = [
    { key: "name", label: "Budget name", required: true },
    {
      key: "category_id",
      label: "Scope",
      type: "select",
      options: [
        { value: "", label: tr("Overall budget") },
        ...choices(
          (cats.data || []).filter((c) => !c.archived && c.type === "EXPENSE"),
        ),
      ],
    },
    {
      key: "amount",
      label: "Spending limit",
      required: true,
      type: "number",
      min: ".0001",
    },
    {
      key: "currency",
      label: "Currency",
      type: "select",
      options: opts(["USD", "KHR"]),
      value: prefs.currency,
    },
    {
      key: "start_date",
      label: "Start date",
      type: "date",
      value: dates.from,
      required: true,
    },
    {
      key: "end_date",
      label: "End date",
      type: "date",
      value: dates.to,
      required: true,
    },
    {
      key: "threshold",
      label: "Alert threshold (%)",
      type: "number",
      min: "1",
      max: "100",
      value: "80",
    },
    {
      key: "rollover",
      label: "Roll unused funds into the next duplicate",
      type: "checkbox",
    },
  ];
  const rows = q.data?.filter((b) => !!b.archived === arch) || [];
  return (
    <>
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("SPENDING PLAN")}</p>
          <h1>{tr("Budgets")}</h1>
          <p>{tr("Track spending against your limits.")}</p>
        </div>
        <Mascot name="budget" size={104} className="page-mascot" decor />
        <button className="primary" onClick={() => setEdit({})}>
          <Plus size={16} />
          {tr("New budget")}
        </button>
      </div>
      <div className="segments slim">
        {["Active", "Archived"].map((s, i) => (
          <button
            className={arch === !!i ? "selected" : ""}
            key={s}
            onClick={() => setArch(!!i)}
          >
            {tr(s)}
          </button>
        ))}
      </div>
      {q.isLoading ? (
        <Busy />
      ) : q.error ? (
        <ErrorBox error={q.error} />
      ) : !rows.length ? (
        <Empty title={tr("No budgets here")} mascot="budget">
          {tr("Create a spending limit for a week, month, or custom period.")}
        </Empty>
      ) : (
        <div className="resource-grid">
          {rows.map((b) => {
            const pc = Number(b.usage);
            return (
              <Card key={String(b.id)}>
                <div className="card-head">
                  <span className="glyph blue">
                    <PieChart />
                  </span>
                  <small>{b.category_name ? categoryName(String(b.category_name), b.builtin_category) : tr("Overall budget")}</small>
                </div>
                <h2>{b.name}</h2>
                <small>
                  {shortDate(b.start_date)} – {shortDate(b.end_date)}
                </small>
                <h3>{money(b.spent, b.currency, hide)}</h3>
                <p>
                  {tr("of")} {money(b.amount, b.currency, hide)} ·{" "}
                  {hide
                    ? "••••"
                    : b.usage == null
                      ? tr("Unavailable")
                      : pc.toFixed(0) + "%"}
                </p>
                {!hide && b.usage != null && (
                  <progress
                    aria-label={tr("Budget usage")}
                    max="100"
                    value={pc}
                    style={{
                      color:
                        pc < 60
                          ? "var(--green)"
                          : pc < 90
                            ? "#d59619"
                            : pc < 100
                              ? "#e87929"
                              : "var(--coral)",
                    }}
                  />
                )}
                <dl>
                  <div>
                    <dt>{tr("Previous period spending")}</dt>
                    <dd>{money(b.prior_spent, b.currency, hide)}</dd>
                  </div>
                  <div>
                    <dt>{tr("Remaining")}</dt>
                    <dd>{money(b.remaining, b.currency, hide)}</dd>
                  </div>
                  <div>
                    <dt>{tr("Days remaining")}</dt>
                    <dd>{b.days_remaining}</dd>
                  </div>
                  <div>
                    <dt>{tr("Daily suggested limit")}</dt>
                    <dd>{money(b.daily_limit, b.currency, hide)}</dd>
                  </div>
                </dl>
                <div className="actions wrap">
                  <Link
                    className="text-button"
                    to={
                      "/transactions?type=EXPENSE&from=" +
                      b.start_date +
                      "&to=" +
                      b.end_date +
                      (b.category_id ? "&category=" + b.category_id : "")
                    }
                  >
                    {tr("View spending")}
                  </Link>
                  <button onClick={() => setEdit(b)}>{tr("Edit")}</button>
                  <button
                    disabled={save.isPending}
                    onClick={() =>
                      save.mutate({ path: "/budgets/" + b.id + "/duplicate" })
                    }
                  >
                    {tr("Next month")}
                  </button>
                  {!arch && (
                    <button
                      onClick={() => {
                        if (confirm(tr("Archive this budget?")))
                          save.mutate({
                            path: "/budgets/" + b.id,
                            method: "DELETE",
                          });
                      }}
                    >
                      {tr("Archive")}
                    </button>
                  )}
                </div>
              </Card>
            );
          })}
        </div>
      )}
      {edit && (
        <Editor
          title={edit.id ? tr("Edit budget") : tr("New budget")}
          initial={edit}
          fields={fields}
          path={"/budgets" + (edit.id ? "/" + edit.id : "")}
          method={edit.id ? "PUT" : "POST"}
          onClose={() => setEdit(null)}
        />
      )}
    </>
  );
}
