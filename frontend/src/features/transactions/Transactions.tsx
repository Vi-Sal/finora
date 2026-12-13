import { Receipts } from "../../components/forms/Receipt";
import { useEffect, useState } from "react";
import { useSearchParams } from "react-router-dom";
import {
  Plus,
  Search,
  Download,
  SlidersHorizontal,
  ChevronLeft,
  ChevronRight,
  Trash2,
} from "lucide-react";
import { useData, useSave, params } from "../../services/api";
import { useWorkspace } from "../../app/context";
import { useUI } from "../../stores/ui";
import { Card, Busy, Empty, ErrorBox } from "../../components/glass/System";
import { GlassModal } from "../../components/ui/dialog";
import { label, money, shortDate } from "../../utils/format";
import type { Datum, Page } from "../../types";
/** Wallet-side direction of a movement: transfers out are neutral, reversed rows are muted. */
const sign = (r: Datum) =>
  r.status === "REVERSED" || r.type === "TRANSFER"
    ? ""
    : Number(r.direction) > 0
      ? "+"
      : Number(r.direction) < 0
        ? "−"
        : "";
const tone = (r: Datum) =>
  r.status === "REVERSED"
    ? "muted"
    : r.type === "TRANSFER"
      ? ""
      : Number(r.direction) > 0
        ? "positive"
        : Number(r.direction) < 0
          ? "negative"
          : "";
export default function Transactions() {
  const { add } = useWorkspace(),
    hide = useUI((s) => s.privacy),
    [url, setUrl] = useSearchParams(),
    [search, setSearch] = useState(url.get("search") || ""),
    [filters, setFilters] = useState(false),
    [group, setGroup] = useState("None"),
    [page, setPage] = useState(0),
    save = useSave();
  const put = (k: string, v: string) => {
    const next = new URLSearchParams(url);
    if (v) next.set(k, v);
    else next.delete(k);
    setUrl(next, { replace: true });
    setPage(0);
  };
  useEffect(() => {
    const t = setTimeout(() => {
      if (search !== (url.get("search") || "")) put("search", search);
    }, 300);
    return () => clearTimeout(t);
  }, [search]);
  const id = url.get("id"),
    query = Object.fromEntries(url);
  delete query.id;
  const tx = useData<Page>("/transactions" + params({ ...query, page })),
    w = useData<Datum[]>("/wallets"),
    c = useData<Datum[]>("/categories"),
    d = useData<Datum>("/transactions/" + id, !!id);
  const action = async (path: string, method = "POST") => {
    try {
      await save.mutateAsync({ path, method });
      put("id", "");
      useUI
        .getState()
        .notify(method === "DELETE" ? "Transaction deleted" : "Transaction updated");
    } catch {
      /* mutation toast */
    }
  };
  const groups: Record<string, Datum[]> = {};
  tx.data?.items.forEach((r) => {
    const g =
      group === "None"
        ? ""
        : String(r.transaction_date).slice(0, group === "Daily" ? 10 : 7);
    (groups[g] ??= []).push(r);
  });
  return (
    <>
      <div className="page-head">
        <div>
          <p className="eyebrow">ACTIVITY</p>
          <h1>Transactions</h1>
          <p>Your income, expenses, and transfers.</p>
        </div>
        <button className="primary" onClick={() => add()}>
          <Plus size={16} /> Add transaction
        </button>
      </div>
      <Card>
        <div className="toolbar">
          <div className="segments">
            {["", "INCOME", "EXPENSE", "TRANSFER"].map((t) => (
              <button
                key={t}
                className={(url.get("type") || "") === t ? "selected" : ""}
                onClick={() => put("type", t)}
              >
                {t ? label(t) : "All"}
              </button>
            ))}
          </div>
          <a
            className="secondary"
            href={"/api/v1/transactions/export" + params(query)}
          >
            <Download size={15} /> CSV
          </a>
        </div>
        <div className="toolbar">
          <label className="search">
            <Search size={16} />
            <input
              placeholder="Search transactions"
              value={search}
              onChange={(e) => setSearch(e.target.value)}
            />
          </label>
          <button className="secondary" onClick={() => setFilters(!filters)}>
            <SlidersHorizontal size={16} /> Filters
          </button>
        </div>
        {filters && (
          <div className="filters">
            {[
              ["wallet", "Wallet", w.data],
              ["category", "Category", c.data],
            ].map(([k, l, rows]) => (
              <label key={String(k)}>
                {String(l)}
                <select
                  value={url.get(String(k)) || ""}
                  onChange={(e) => put(String(k), e.target.value)}
                >
                  <option value="">All</option>
                  {((rows as Datum[]) || []).map((r) => (
                    <option key={String(r.id)} value={String(r.id)}>
                      {r.name}
                    </option>
                  ))}
                </select>
              </label>
            ))}
            {["from", "to", "min", "max"].map((k) => (
              <label key={k}>
                {label(k)}
                <input
                  type={["from", "to"].includes(k) ? "date" : "number"}
                  value={url.get(k) || ""}
                  onChange={(e) => put(k, e.target.value)}
                />
              </label>
            ))}
            <label>
              Currency
              <select
                value={url.get("currency") || ""}
                onChange={(e) => put("currency", e.target.value)}
              >
                <option value="">All</option>
                <option>USD</option>
                <option>KHR</option>
              </select>
            </label>
            <label>
              Source
              <select
                value={url.get("source") || ""}
                onChange={(e) => put("source", e.target.value)}
              >
                <option value="">All</option>
                <option value="WEB">Web</option>
                <option value="TELEGRAM">Telegram</option>
                <option value="RECURRING">Recurring</option>
              </select>
            </label>
            <label>
              Sort
              <select
                value={url.get("sort") || "newest"}
                onChange={(e) => put("sort", e.target.value)}
              >
                {["newest", "oldest", "amount"].map((v) => (
                  <option key={v}>{v}</option>
                ))}
              </select>
            </label>
            <label>
              Group
              <select value={group} onChange={(e) => setGroup(e.target.value)}>
                {["None", "Daily", "Monthly"].map((v) => (
                  <option key={v}>{v}</option>
                ))}
              </select>
            </label>
          </div>
        )}
        {tx.isLoading ? (
          <Busy />
        ) : tx.error ? (
          <ErrorBox error={tx.error} />
        ) : !tx.data?.items.length ? (
          <Empty title="No matching transactions" mascot="budget">
            Add a movement or change your filters.
          </Empty>
        ) : (
          Object.entries(groups).map(([g, rows]) => (
            <div key={g}>
              {g && <h3>{g}</h3>}
              <div className="tx-table">
                <div className="table-label">
                  <span>Date</span>
                  <span>Description</span>
                  <span>Wallet</span>
                  <span>Amount</span>
                </div>
                {rows.map((r) => (
                  <button
                    className="table-row"
                    key={String(r.id)}
                    onClick={() => put("id", String(r.id))}
                  >
                    <span>{shortDate(r.transaction_date)}</span>
                    <span>
                      <strong>{r.title}</strong>
                      <small>
                        {r.source === "TELEGRAM" && (
                          <span className="source-pill" title="Recorded from Telegram">
                            Telegram ·{" "}
                          </span>
                        )}
                        {r.source === "RECURRING" && (
                          <span className="source-pill" title="Posted from a recurring rule">
                            Recurring ·{" "}
                          </span>
                        )}
                        {label(r.type)}
                        {r.status === "REVERSED"
                          ? " · Reversed"
                          : r.type === "TRANSFER" && r.destination_name
                            ? " → " + r.destination_name
                            : r.category_name
                              ? " · " + r.category_name
                              : ""}
                      </small>
                    </span>
                    <span>{r.wallet_name}</span>
                    <b className={tone(r)}>
                      {hide ? "••••" : sign(r) + money(r.amount, r.currency)}
                    </b>
                  </button>
                ))}
              </div>
            </div>
          ))
        )}
        {tx.data && tx.data.total > 0 && (
          <div className="pagination">
            <span>
              {tx.data.total} records · Page {page + 1}
            </span>
            <button
              aria-label="Previous page"
              className="icon"
              disabled={!page}
              onClick={() => setPage(page - 1)}
            >
              <ChevronLeft size={16} />
            </button>
            <button
              aria-label="Next page"
              className="icon"
              disabled={(page + 1) * 25 >= tx.data.total}
              onClick={() => setPage(page + 1)}
            >
              <ChevronRight size={16} />
            </button>
          </div>
        )}
      </Card>
      {id && (
        <GlassModal title="Transaction details" onClose={() => put("id", "")}>
          {d.error ? (
            <ErrorBox error={d.error} />
          ) : !d.data ? (
            <Busy />
          ) : (
            <>
              <h3>{d.data.title}</h3>
              <dl>
                {[
                  "amount",
                  "type",
                  "wallet_name",
                  "destination_name",
                  "destination_amount",
                  "fee",
                  "category_name",
                  "transaction_date",
                  "description",
                  "tag_names",
                  "source",
                  "status",
                ]
                  .filter((k) => d.data![k] != null && d.data![k] !== "")
                  .map((k) => (
                    <div key={k}>
                      <dt>{label(k)}</dt>
                      <dd>
                        {["amount", "fee", "destination_amount"].includes(k)
                          ? money(
                              d.data![k],
                              k === "destination_amount"
                                ? d.data!.destination_currency
                                : d.data!.currency,
                              hide,
                            )
                          : String(d.data![k])}
                      </dd>
                    </div>
                  ))}
              </dl>
              <Receipts id={id} />
              <div className="actions wrap">
                {d.data.status === "POSTED" &&
                  ["INCOME", "EXPENSE", "TRANSFER", "REFUND"].includes(
                    String(d.data.type),
                  ) && (
                    <>
                      <button
                        className="primary"
                        onClick={() => {
                          put("id", "");
                          add(d.data);
                        }}
                      >
                        Edit
                      </button>
                      <button
                        className="secondary"
                        disabled={save.isPending}
                        onClick={() =>
                          action("/transactions/" + id + "/duplicate")
                        }
                      >
                        Duplicate
                      </button>
                    </>
                  )}
                {d.data.status === "POSTED" &&
                  ["INCOME", "EXPENSE"].includes(String(d.data.type)) && (
                    <button
                      className="secondary"
                      onClick={() => {
                        put("id", "");
                        add({
                          type: "REFUND",
                          parent_id: id,
                          wallet_id: d.data!.wallet_id,
                          amount: d.data!.amount,
                          title: "Refund · " + d.data!.title,
                        });
                      }}
                    >
                      Refund
                    </button>
                  )}
                {d.data.type !== "FEE" && (
                  <button
                    className="danger"
                    disabled={save.isPending}
                    onClick={() => {
                      if (
                        confirm(
                          "Delete this record permanently? Wallet balances, budgets and reports will be recalculated." +
                            (d.data!.type === "TRANSFER"
                              ? " Its transfer fee is deleted too."
                              : ""),
                        )
                      )
                        void action("/transactions/" + id, "DELETE");
                    }}
                  >
                    <Trash2 size={14} /> Delete
                  </button>
                )}
              </div>
            </>
          )}
        </GlassModal>
      )}
    </>
  );
}
