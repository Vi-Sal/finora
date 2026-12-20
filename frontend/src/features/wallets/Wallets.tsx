import { tr } from "../../i18n/core";
import { FinanceChart } from "../../components/charts/FinanceChart";
import { GlassModal } from "../../components/ui/dialog";
import { range } from "../../utils/format";
import { params } from "../../services/api";
import { useState } from "react";
import { Link } from "react-router-dom";
import {
  Wallet,
  Plus,
  ArrowLeftRight,
  Landmark,
  Archive,
  Settings2,
} from "lucide-react";
import { useData, useSave } from "../../services/api";
import { useWorkspace } from "../../app/context";
import { useUI } from "../../stores/ui";
import { Card, Busy, Empty, ErrorBox } from "../../components/glass/System";
import { Editor, opts, type Field } from "../../components/forms/Fields";
import { money, label, subtractDecimal } from "../../utils/format";
import type { Datum } from "../../types";
import { Mascot } from "../../components/theme/Illustrations";
export default function Wallets() {
  const data = useData<Datum[]>("/wallets"),
    save = useSave(),
    { add, prefs } = useWorkspace(),
    hide = useUI((s) => s.privacy),
    [edit, setEdit] = useState<Datum | null>(null),
    [adj, setAdj] = useState<Datum | null>(null),
    [recon, setRecon] = useState<Datum | null>(null),
    [selected, setSelected] = useState<Datum | null>(null),
    [archived, setArchived] = useState(false);
  const trend = useData<Datum[]>(
    "/dashboard/balance-trend" +
      params({
        ...range("Last 3 months", prefs.timezone),
        wallet: selected?.id,
        currency: selected?.currency,
      }),
    !!selected,
  );
  const fields: Field[] = [
    { key: "name", label: "Wallet name", required: true },
    {
      key: "type",
      label: "Wallet type",
      type: "select",
      options: opts([
        "CASH",
        "BANK_ACCOUNT",
        "SAVINGS_ACCOUNT",
        "E_WALLET",
        "INVESTMENT_ACCOUNT",
        "OTHER",
      ]),
    },
    {
      key: "currency",
      label: "Currency",
      type: "select",
      options: opts(edit?.id ? [String(edit.currency)] : ["USD", "KHR"]),
      value: prefs.currency,
    },
    ...(!edit?.id
      ? [
          {
            key: "opening_balance",
            label: "Opening balance",
            type: "number" as const,
            min: "0",
            value: "0",
          },
        ]
      : []),
    { key: "description", label: "Description" },
    { key: "color", label: "Color", type: "color", value: "#2563eb" },
    {
      key: "icon",
      label: "Icon",
      type: "select",
      options: opts(["Wallet", "Landmark"]),
    },
    { key: "position", label: "Display order", type: "number", value: "0" },
    {
      key: "liquid",
      label: "Include in liquid balance",
      type: "checkbox",
      value: true,
    },
  ];
  const rows = data.data?.filter((w) => Boolean(w.archived) === archived) || [];
  return (
    <>
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("ACCOUNTS")}</p>
          <h1>{tr("Wallets")}</h1>
          <p>{tr("Balances and movements across your accounts.")}</p>
        </div>
        <Mascot name="wallet" size={104} className="page-mascot" decor />
        <button className="primary" onClick={() => setEdit({})}>
          <Plus size={16} />
          {tr("New wallet")}
        </button>
      </div>
      <div className="segments slim">
        {["Active", "Archived"].map((v, i) => (
          <button
            className={archived === !!i ? "selected" : ""}
            key={v}
            onClick={() => setArchived(!!i)}
          >
            {tr(v)}
          </button>
        ))}
      </div>
      {data.isLoading ? (
        <Busy />
      ) : data.error ? (
        <ErrorBox error={data.error} />
      ) : !rows.length ? (
        <Empty title={tr("No wallets here")} mascot="wallet" />
      ) : (
        <div className="resource-grid wallet-grid">
          {rows.map((w) => (
            <Card key={String(w.id)}>
              <div className="card-head">
                <span className="glyph" style={{ color: String(w.color) }}>
                  {w.icon === "Landmark" ? <Landmark /> : <Wallet />}
                </span>
                <span className="pill">{w.currency}</span>
              </div>
              <h2>{w.name}</h2>
              <small>{label(w.type)}</small>
              <h3>{money(w.balance, w.currency, hide)}</h3>
              <dl>
                <div>
                  <dt>{tr("Reserved for goals")}</dt>
                  <dd>{money(w.reserved, w.currency, hide)}</dd>
                </div>
                <div>
                  <dt>{tr("Available")}</dt>
                  <dd>
                    {money(
                      subtractDecimal(String(w.balance), String(w.reserved)),
                      w.currency,
                      hide,
                    )}
                  </dd>
                </div>
              </dl>
              <div className="actions wrap">
                <Link className="secondary" to={"/transactions?wallet=" + w.id}>
                  {tr("History")}
                </Link>
                <button onClick={() => setSelected(w)}>{tr("Balance trend")}</button>
                {!archived && (
                  <>
                    <button
                      className="secondary"
                      onClick={() => add({ type: "TRANSFER", wallet_id: w.id })}
                    >
                      <ArrowLeftRight size={14} />
                      {tr("Transfer")}
                    </button>
                    <button
                      className="icon"
                      title={tr("Edit wallet")}
                      onClick={() => setEdit(w)}
                    >
                      <Settings2 size={15} />
                    </button>
                    <button
                      className="text-button"
                      onClick={() => setRecon(w)}
                    >
                      {tr("Reconcile")}
                    </button>
                    <button className="text-button" onClick={() => setAdj(w)}>
                      {tr("Adjust balance")}
                    </button>
                    <button
                      className="icon"
                      title={tr("Archive wallet")}
                      onClick={() => {
                        if (confirm(tr("Archive this empty wallet?")))
                          save.mutate({
                            path: "/wallets/" + w.id + "/archive",
                          });
                      }}
                    >
                      <Archive size={15} />
                    </button>
                  </>
                )}
              </div>
            </Card>
          ))}
        </div>
      )}
      {selected && (
        <GlassModal
          title={selected.name + " balance trend"}
          onClose={() => setSelected(null)}
        >
          {trend.error ? (
            <ErrorBox error={trend.error} />
          ) : trend.isLoading ? (
            <Busy />
          ) : (
            <FinanceChart
              kind="balance"
              data={trend.data || []}
              currency={String(selected.currency)}
            />
          )}
        </GlassModal>
      )}
      {edit && (
        <Editor
          title={edit.id ? tr("Edit wallet") : tr("New wallet")}
          fields={fields}
          initial={edit}
          path={"/wallets" + (edit.id ? "/" + edit.id : "")}
          method={edit.id ? "PUT" : "POST"}
          onClose={() => setEdit(null)}
        />
      )}
      {recon && (
        <Editor
          title={tr("Reconcile ") + recon.name}
          submit={tr("Record counted balance")}
          fields={[
            {
              key: "actual_balance",
              label:
                tr("Counted balance (") +
                recon.currency +
                tr(") · ledger shows ") +
                money(recon.balance, recon.currency, hide),
              type: "number",
              min: "0",
              required: true,
            },
            { key: "note", label: "Note (optional)" },
          ]}
          path={"/wallets/" + recon.id + "/reconcile"}
          onClose={() => setRecon(null)}
        />
      )}
      {adj && (
        <Editor
          title={tr("Adjust ") + adj.name}
          fields={[
            {
              key: "delta",
              label: tr("Signed adjustment (") + adj.currency + ")",
              type: "number",
              required: true,
            },
            { key: "reason", label: "Reason for adjustment", required: true },
          ]}
          path={"/wallets/" + adj.id + "/adjustments"}
          onClose={() => setAdj(null)}
        />
      )}
    </>
  );
}
