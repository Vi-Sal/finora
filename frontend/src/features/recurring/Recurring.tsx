import { categoryName, tr } from "../../i18n/core";
import { useState } from "react";
import { Plus, Repeat2 } from "lucide-react";
import { useData, useSave } from "../../services/api";
import { useUI } from "../../stores/ui";
import { Card, Busy, Empty, ErrorBox } from "../../components/glass/System";
import { GlassModal } from "../../components/ui/dialog";
import {
  Editor,
  choices,
  opts,
  type Field,
} from "../../components/forms/Fields";
import { money, label, shortDate, localToday } from "../../utils/format";
import type { Datum } from "../../types";
export default function Recurring() {
  const q = useData<Datum[]>("/recurring-transactions"),
    occ = useData<Datum[]>("/recurring-transactions/upcoming"),
    wallets = useData<Datum[]>("/wallets"),
    cats = useData<Datum[]>("/categories"),
    save = useSave(),
    hide = useUI((s) => s.privacy);
  const [edit, setEdit] = useState<Datum | null>(null),
    [history, setHistory] = useState<Datum | null>(null),
    h = useData<Datum[]>(
      "/recurring-transactions/" + history?.id + "/history",
      !!history,
    );
  const fields: Field[] = [
    { key: "name", label: "Rule name", required: true },
    {
      key: "wallet_id",
      label: "Wallet",
      type: "select",
      options: choices((wallets.data || []).filter((w) => !w.archived)),
      required: true,
    },
    {
      key: "category_id",
      label: "Income or expense category",
      type: "select",
      options: (cats.data || [])
        .filter((c) => !c.archived)
        .map((c) => ({
          value: String(c.id),
          label: label(c.type) + " · " + categoryName(String(c.name), c.builtin_category),
        })),
      required: true,
    },
    {
      key: "amount",
      label: "Amount",
      type: "number",
      min: ".0001",
      required: true,
    },
    {
      key: "frequency",
      label: "Frequency",
      type: "select",
      options: opts([
        "MONTHLY",
        "WEEKLY",
        "DAILY",
        "QUARTERLY",
        "YEARLY",
        "CUSTOM",
      ]),
    },
    {
      key: "interval_days",
      label: "Days per custom interval",
      type: "number",
      min: "1",
      value: "1",
    },
    {
      key: "start_date",
      type: "date",
      label: "Start date",
      value: localToday(),
      required: true,
    },
    {
      key: "auto_post",
      label: "Automatically post on due date",
      type: "checkbox",
      value: false,
    },
  ];
  return (
    <>
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("SCHEDULE")}</p>
          <h1>{tr("Recurring")}</h1>
          <p>{tr("Manage scheduled income and payments.")}</p>
        </div>
        <button className="primary" onClick={() => setEdit({})}>
          <Plus size={16} />
          {tr("New rule")}
        </button>
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>{tr("Upcoming occurrences")}</h2>
          {occ.isLoading ? (
            <Busy />
          ) : occ.error ? (
            <ErrorBox error={occ.error} />
          ) : !occ.data?.length ? (
            <Empty title={tr("No upcoming payments")} />
          ) : (
            occ.data.map((o) => (
              <div key={String(o.id)} className="list-block">
                <div className="card-head">
                  <span>
                    <strong>{o.title}</strong>
                    <small>{shortDate(o.scheduled_date)}</small>
                  </span>
                  <b>{money(o.amount, o.currency, hide)}</b>
                </div>
                <div className="actions">
                  <button
                    disabled={
                      save.isPending || String(o.scheduled_date) > localToday()
                    }
                    onClick={() =>
                      save.mutate({
                        path: "/recurring-occurrences/" + o.id + "/confirm",
                      })
                    }
                  >
                    {tr("Confirm")}
                  </button>
                  <button
                    disabled={save.isPending}
                    onClick={() =>
                      save.mutate({
                        path: "/recurring-occurrences/" + o.id + "/skip",
                      })
                    }
                  >
                    {tr("Skip")}
                  </button>
                </div>
              </div>
            ))
          )}
        </Card>
        <Card>
          <h2>{tr("Recurring rules")}</h2>
          {q.isLoading ? (
            <Busy />
          ) : q.error ? (
            <ErrorBox error={q.error} />
          ) : !q.data?.length ? (
            <Empty title={tr("No rules yet")} />
          ) : (
            q.data.map((r) => (
              <div className="list-block" key={String(r.id)}>
                <div className="card-head">
                  <span className="glyph blue">
                    <Repeat2 />
                  </span>
                  <span>
                    <strong>{r.name}</strong>
                    <small>
                      {r.paused ? tr("Paused") : label(r.frequency)} ·{" "}
                      {r.auto_post ? tr("Automatic") : tr("Confirmation required")}
                    </small>
                  </span>
                </div>
                <div className="actions">
                  <button onClick={() => setEdit(r)}>{tr("Edit")}</button>
                  <button
                    disabled={save.isPending}
                    onClick={() =>
                      save.mutate({
                        path:
                          "/recurring-transactions/" +
                          r.id +
                          (r.paused ? "/resume" : "/pause"),
                      })
                    }
                  >
                    {r.paused ? tr("Resume") : tr("Pause")}
                  </button>
                  <button onClick={() => setHistory(r)}>{tr("History")}</button>
                </div>
              </div>
            ))
          )}
        </Card>
      </div>
      {edit && (
        <Editor
          title={edit.id ? tr("Edit recurring rule") : tr("New recurring rule")}
          initial={edit}
          fields={fields}
          path={"/recurring-transactions" + (edit.id ? "/" + edit.id : "")}
          method={edit.id ? "PUT" : "POST"}
          map={(v) => ({
            ...v,
            type: cats.data?.find((c) => c.id === v.category_id)?.type,
          })}
          onClose={() => setEdit(null)}
        />
      )}
      {history && (
        <GlassModal
          title={history.name + " history"}
          onClose={() => setHistory(null)}
        >
          {h.error ? (
            <ErrorBox error={h.error} />
          ) : h.isLoading ? (
            <Busy />
          ) : h.data?.length ? (
            h.data.map((o) => (
              <div key={String(o.id)} className="item-link">
                {shortDate(o.scheduled_date)}
                <b>{label(o.status)}</b>
              </div>
            ))
          ) : (
            <Empty title={tr("No completed occurrences")} />
          )}
        </GlassModal>
      )}
    </>
  );
}
