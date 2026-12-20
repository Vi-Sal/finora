import { tr } from "../../i18n/core";
import { useState } from "react";
import { Plus, Calculator } from "lucide-react";
import { useData, api } from "../../services/api";
import { useUI } from "../../stores/ui";
import { useWorkspace } from "../../app/context";
import { Card, Busy, Empty, ErrorBox } from "../../components/glass/System";
import { GlassModal } from "../../components/ui/dialog";
import {
  Editor,
  choices,
  opts,
  type Field,
} from "../../components/forms/Fields";
import {
  money,
  shortDate,
  label,
  localToday,
  dayAfter,
} from "../../utils/format";
import { GoalProgress } from "../dashboard/Overview";
import { FinanceChart } from "../../components/charts/FinanceChart";
import type { Datum } from "../../types";
import { Mascot } from "../../components/theme/Illustrations";
function Simulator({ onClose }: { onClose: () => void }) {
  const { prefs } = useWorkspace(),
    hidden = useUI((s) => s.privacy),
    [con, update] = useState("100"),
    [result, setResult] = useState<{
      remaining: string;
      required: string | null;
      projected: string;
      completion: string | null;
      points: Datum[];
      assumed_returns: boolean;
    } | null>(null),
    [error, err] = useState(""),
    [pending, busy] = useState(false);
  return (
    <GlassModal title={tr("Saving simulator")} onClose={onClose}>
      <form
        className="form"
        onChange={() => setResult(null)}
        onSubmit={async (e) => {
          e.preventDefault();
          const body = Object.fromEntries(new FormData(e.currentTarget));
          busy(true);
          err("");
          try {
            setResult(await api("/saving-goals/simulate", "POST", body));
          } catch (ex) {
            err((ex as Error).message);
          } finally {
            busy(false);
          }
        }}
      >
        <div className="pair">
          {[
            ["target", "Target amount", "1000"],
            ["current", "Current savings", "0"],
          ].map(([k, l, v]) => (
            <label key={k}>
              {tr(l)}
              <input
                name={k}
                type="number"
                step=".0001"
                min={k === "target" ? ".0001" : "0"}
                required
                defaultValue={v}
              />
            </label>
          ))}
        </div>
        <label>
          {tr("Contribution per period")}
          <input
            name="contribution"
            type="number"
            min="0"
            step=".0001"
            value={con}
            onChange={(e) => update(e.target.value)}
            required
          />
        </label>
        <input
          aria-label={tr("Adjust contribution")}
          type="range"
          min="0"
          max="2000"
          value={con}
          onChange={(e) => update(e.target.value)}
        />
        <div className="pair">
          <label>
            {tr("Frequency")}
            <select name="frequency">
              <option value="MONTHLY">{tr("MONTHLY")}</option>
              <option value="WEEKLY">{tr("WEEKLY")}</option>
              <option value="DAILY">{tr("DAILY")}</option>
            </select>
          </label>
          <label>
            {tr("Target date")}
            <input
              name="target_date"
              type="date"
              defaultValue={dayAfter(localToday(prefs.timezone), 365)}
              required
            />
          </label>
        </div>
        <label>
          {tr("Assumed annual interest (%)")}
          <input
            name="annual_interest"
            min="0"
            max="50"
            step=".01"
            type="number"
            defaultValue="0"
            required
          />
        </label>
        <button className="primary" disabled={pending}>
          {tr("Calculate projection")}
        </button>
        {error && <p className="error">{error}</p>}
      </form>
      {result && (
        <>
          <h3>{money(result.projected, prefs.currency, hidden)}</h3>
          <p>
            {result.assumed_returns
              ? tr("Projected balance using your assumed return.")
              : tr("Projected balance with zero interest.")}
          </p>
          <dl>
            <div>
              <dt>{tr("Required per period")}</dt>
              <dd>{money(result.required, prefs.currency, hidden)}</dd>
            </div>
            <div>
              <dt>{tr("Target reached")}</dt>
              <dd>
                {result.completion
                  ? shortDate(result.completion)
                  : tr("Beyond projection")}
              </dd>
            </div>
          </dl>
          <FinanceChart
            data={result.points}
            kind="balance"
            currency={prefs.currency}
          />
        </>
      )}
    </GlassModal>
  );
}
export default function Savings() {
  const q = useData<Datum[]>("/saving-goals"),
    wallets = useData<Datum[]>("/wallets"),
    { prefs } = useWorkspace(),
    hidden = useUI((s) => s.privacy);
  const [edit, setEdit] = useState<Datum | null>(null),
    [alloc, setAlloc] = useState<{ goal: Datum; withdraw: boolean } | null>(
      null,
    ),
    [hist, setHist] = useState<Datum | null>(null),
    [sim, setSim] = useState(false),
    [fund, setFund] = useState<Datum | null>(null),
    history = useData<Datum[]>(
      "/saving-goals/" + hist?.id + "/history",
      !!hist,
    );
  const fields: Field[] = [
    { key: "name", label: "Goal name", required: true },
    {
      key: "currency",
      label: "Currency",
      type: "select",
      value: prefs.currency,
      options: opts(edit?.id ? [String(edit.currency)] : ["USD", "KHR"]),
    },
    {
      key: "target_amount",
      label: "Target amount",
      type: "number",
      min: ".0001",
      required: true,
    },
    { key: "target_date", label: "Target date", type: "date", required: true },
    {
      key: "planned_amount",
      label: "Planned contribution",
      type: "number",
      min: "0",
      value: "0",
    },
    {
      key: "frequency",
      label: "Frequency",
      type: "select",
      options: opts(["MONTHLY", "WEEKLY", "DAILY"]),
    },
    {
      key: "linked_wallet_id",
      label: "Preferred funding wallet",
      type: "select",
      options: [
        { value: "", label: tr("Any matching wallet") },
        ...choices((wallets.data || []).filter((w) => !w.archived)),
      ],
    },
    {
      key: "cover",
      label: "Cover image",
      type: "select",
      options: [
        { value: "", label: tr("None") },
        { value: "glacier", label: tr("Glacier") },
      ],
    },
    {
      key: "priority",
      label: "Priority (1 is highest)",
      type: "number",
      value: "1",
      min: "1",
    },
    { key: "description", label: "Description" },
    ...(edit?.id
      ? [
          {
            key: "status",
            label: "Status",
            type: "select" as const,
            options: opts(["ACTIVE", "COMPLETED", "PAUSED", "CANCELLED"]),
          },
        ]
      : []),
  ];
  return (
    <>
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("FINANCIAL PLANNING")}</p>
          <h1>{tr("Saving goals")}</h1>
          <p>{tr("Set money aside for what matters to you.")}</p>
        </div>
        <Mascot name="penny" size={104} className="page-mascot" decor />
        <div className="actions">
          <button className="secondary" onClick={() => setSim(true)}>
            <Calculator size={16} />
            {tr("Simulator")}
          </button>
          <button className="primary" onClick={() => setEdit({})}>
            <Plus size={16} />
            {tr("New goal")}
          </button>
        </div>
      </div>
      {q.isLoading ? (
        <Busy />
      ) : q.error ? (
        <ErrorBox error={q.error} />
      ) : !q.data?.length ? (
        <Empty title={tr("Create your first saving goal")} mascot="penny">
          {tr("Choose a target, then allocate available wallet funds.")}
        </Empty>
      ) : (
        <div className="resource-grid">
          {q.data.map((g) => (
            <Card key={String(g.id)}>
              <div className="card-head">
                <span className="pill">{label(g.status)}</span>
                <small>{shortDate(g.target_date)}</small>
              </div>
              {g.cover && (
                <img
                  className="goal-cover"
                  src="/brand/glacier-cover.webp"
                  alt={tr("Glacier landscape")}
                />
              )}
              <GoalProgress goal={g} />
              <dl>
                <div>
                  <dt>{tr("Remaining")}</dt>
                  <dd>{money(g.remaining, g.currency, hidden)}</dd>
                </div>
                <div>
                  <dt>{tr("Required per month")}</dt>
                  <dd>{money(g.required_monthly, g.currency, hidden)}</dd>
                </div>
                <div>
                  <dt>{tr("Estimated completion")}</dt>
                  <dd>
                    {shortDate(g.estimated_date)}
                    {g.estimated_date
                      ? String(g.estimated_date) <= String(g.target_date)
                        ? " · On track"
                        : " · Behind schedule"
                      : ""}
                  </dd>
                </div>
                <div>
                  <dt>{tr("Contribution plan")}</dt>
                  <dd>
                    {money(g.planned_amount, g.currency, hidden)} ·{" "}
                    {label(g.frequency)}
                  </dd>
                </div>
              </dl>
              <div className="actions wrap">
                {g.status === "ACTIVE" && (
                  <button
                    className="primary"
                    onClick={() => setAlloc({ goal: g, withdraw: false })}
                  >
                    {tr("Contribute")}
                  </button>
                )}
                {g.status === "ACTIVE" &&
                  (wallets.data || []).filter((w) => !w.archived).length >
                    1 && (
                    <button onClick={() => setFund(g)}>
                      {tr("Transfer & reserve")}
                    </button>
                  )}
                {Number(g.allocated) > 0 && (
                  <button
                    className="secondary"
                    onClick={() => setAlloc({ goal: g, withdraw: true })}
                  >
                    {tr("Withdraw")}
                  </button>
                )}
                <button onClick={() => setEdit(g)}>{tr("Edit")}</button>
                <button onClick={() => setHist(g)}>{tr("History")}</button>
              </div>
            </Card>
          ))}
        </div>
      )}
      {edit && (
        <Editor
          title={edit.id ? tr("Edit goal") : tr("New saving goal")}
          path={"/saving-goals" + (edit.id ? "/" + edit.id : "")}
          method={edit.id ? "PUT" : "POST"}
          initial={edit}
          fields={fields}
          onClose={() => setEdit(null)}
        />
      )}
      {alloc && (
        <Editor
          title={
            alloc.withdraw ? tr("Release earmarked funds") : tr("Add contribution")
          }
          fields={[
            {
              key: "wallet_id",
              label: "Funding wallet",
              type: "select",
              value: String(
                alloc.goal.linked_wallet_id ||
                  choices(
                    (wallets.data || []).filter(
                      (w) => !w.archived && w.currency === alloc.goal.currency,
                    ),
                  )[0]?.value ||
                  "",
              ),
              required: true,
              options: choices(
                (wallets.data || []).filter(
                  (w) => !w.archived && w.currency === alloc.goal.currency,
                ),
              ),
            },
            {
              key: "amount",
              label: tr("Amount (") + alloc.goal.currency + ")",
              type: "number",
              min: ".0001",
              required: true,
            },
          ]}
          path={
            "/saving-goals/" +
            alloc.goal.id +
            (alloc.withdraw ? "/withdrawals" : "/contributions")
          }
          onClose={() => setAlloc(null)}
        />
      )}
      {hist && (
        <GlassModal
          title={hist.name + " history"}
          onClose={() => setHist(null)}
        >
          {history.isLoading ? (
            <Busy />
          ) : history.error ? (
            <ErrorBox error={history.error} />
          ) : history.data?.length ? (
            history.data.map((h) => (
              <div className="item-link" key={String(h.id)}>
                <span>
                  {h.wallet_name}
                  <small>{shortDate(h.contribution_date)}</small>
                </span>
                <b>{money(h.signed_amount, hist.currency, hidden)}</b>
              </div>
            ))
          ) : (
            <Empty title={tr("No allocations yet")} />
          )}
        </GlassModal>
      )}
      {fund && (
        <Editor
          title={tr("Transfer and reserve funds")}
          path={"/saving-goals/" + fund.id + "/fund-with-transfer"}
          onClose={() => setFund(null)}
          fields={[
            {
              key: "source_wallet_id",
              label: "Source wallet",
              type: "select",
              required: true,
              options: choices((wallets.data || []).filter((w) => !w.archived)),
            },
            {
              key: "destination_wallet_id",
              label: tr("Destination wallet (") + fund.currency + ")",
              type: "select",
              required: true,
              options: choices(
                (wallets.data || []).filter(
                  (w) => !w.archived && w.currency === fund.currency,
                ),
              ),
            },
            {
              key: "amount",
              label: "Amount in source currency",
              type: "number",
              min: ".0001",
              required: true,
            },
            {
              key: "agreed_rate",
              label: "Cross-currency rate (destination units per source unit)",
              type: "number",
              min: ".00000001",
            },
            {
              key: "fee",
              label: "Optional fee in source currency",
              type: "number",
              min: "0",
              value: "0",
            },
            {
              key: "transaction_date",
              label: "Date",
              type: "date",
              required: true,
              value: localToday(prefs.timezone),
            },
          ]}
        />
      )}
      {sim && <Simulator onClose={() => setSim(false)} />}
    </>
  );
}
