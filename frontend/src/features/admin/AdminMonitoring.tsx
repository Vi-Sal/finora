import { useEffect, useState } from "react";
import { Link } from "react-router-dom";
import { Search } from "lucide-react";
import { Card, Empty, ErrorBox, GlassSkeleton } from "../../components/glass/System";
import { GlassModal } from "../../components/ui/dialog";
import { useData } from "../../services/api";
import type { Datum } from "../../types";
import { Facts } from "./AdminDashboard";
import { count, Kpi, Pager, qs, StatusPill, when } from "./common";

type Page = { content: Datum[]; page: number; total_pages: number; total_elements: number };

/** Append-only administrator audit trail with search and filters. */
export function AuditLogs() {
  const [search, setSearch] = useState(""),
    [q, setQ] = useState(""),
    [result, setResult] = useState(""),
    [from, setFrom] = useState(""),
    [to, setTo] = useState(""),
    [page, setPage] = useState(0),
    [open, setOpen] = useState<string | null>(null);
  useEffect(() => {
    const t = setTimeout(() => {
      setQ(search.trim());
      setPage(0);
    }, 350);
    return () => clearTimeout(t);
  }, [search]);
  const logs = useData<Page>("/admin/audit-logs" + qs({ q, result, from, to, page, size: 20 }));
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">MONITORING</p>
          <h1>Activity Logs</h1>
          <p>Every administrative action, append-only. Entries can't be edited or deleted.</p>
        </div>
      </div>
      <Card>
        <div className="admin-filters">
          <label className="search-field">
            <Search size={15} />
            <input aria-label="Search logs" placeholder="Action, username or reason" value={search} onChange={(e) => setSearch(e.target.value)} />
          </label>
          <select aria-label="Result" value={result} onChange={(e) => { setResult(e.target.value); setPage(0); }}>
            <option value="">Any result</option>
            <option value="SUCCESS">Success</option>
            <option value="FAILURE">Failure</option>
            <option value="DENIED">Denied</option>
          </select>
          <input aria-label="From" type="date" value={from} onChange={(e) => { setFrom(e.target.value); setPage(0); }} />
          <input aria-label="To" type="date" value={to} onChange={(e) => { setTo(e.target.value); setPage(0); }} />
        </div>
        {logs.error ? <ErrorBox error={logs.error} retry={() => logs.refetch()} /> : logs.isLoading ? <GlassSkeleton /> : !logs.data?.content.length ? (
          <Empty title="No entries">Nothing matches these filters.</Empty>
        ) : (
          <div className="table-scroll">
            <table className="admin-table">
              <thead><tr><th>Time</th><th>Action</th><th>Module</th><th>Actor</th><th>Target</th><th>Result</th><th>Reason</th></tr></thead>
              <tbody>
                {logs.data.content.map((l) => (
                  <tr key={String(l.id)} className="clickable" onClick={() => setOpen(String(l.id))}>
                    <td>{when(l.created_at)}</td>
                    <td>{String(l.action).toLowerCase().replace(/_/g, " ")}</td>
                    <td>{l.module}</td>
                    <td>{l.actor_username || "System"}</td>
                    <td>{l.target_user_id ? <Link to={`/admin/users/${l.target_user_id}`} onClick={(e) => e.stopPropagation()}>{l.target_username || "user"}</Link> : "—"}</td>
                    <td><StatusPill status={String(l.result)} /></td>
                    <td>{l.reason || "—"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
        {logs.data && <Pager page={logs.data.page} pages={logs.data.total_pages} total={logs.data.total_elements} onPage={setPage} />}
      </Card>
      {open && <AuditDetail id={open} onClose={() => setOpen(null)} />}
    </div>
  );
}

function AuditDetail({ id, onClose }: { id: string; onClose: () => void }) {
  const d = useData<Datum>(`/admin/audit-logs/${id}`);
  return (
    <GlassModal title="Activity details" onClose={onClose}>
      {!d.data ? <GlassSkeleton /> : (
        <dl className="admin-dl">
          {(["action", "module", "result", "actor_username", "target_username", "resource_type", "resource_id", "reason", "request_id"] as const).map((k) => (
            <div key={k}><dt>{k.replace(/_/g, " ")}</dt><dd>{d.data![k] == null ? "—" : String(d.data![k])}</dd></div>
          ))}
          <div><dt>Time</dt><dd>{when(d.data.created_at)}</dd></div>
          <div><dt>Before</dt><dd><code>{String(d.data.before_json ?? "—")}</code></dd></div>
          <div><dt>After</dt><dd><code>{String(d.data.after_json ?? "—")}</code></dd></div>
        </dl>
      )}
    </GlassModal>
  );
}

export function TelegramPage() {
  const s = useData<Datum & { recent_errors?: Datum[] }>("/admin/telegram/statistics"),
    history = useData<Datum[]>("/admin/telegram/delivery-history");
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">MONITORING</p>
          <h1>Telegram</h1>
          <p>Finora Bot integration status. Tokens, webhook secrets and message contents are never shown.</p>
        </div>
      </div>
      {s.error && <ErrorBox error={s.error} retry={() => s.refetch()} />}
      <div className="admin-kpis">
        {!s.data ? [0, 1, 2, 3].map((i) => <div className="card admin-kpi" key={i}><GlassSkeleton /></div>) : (
          <>
            <Kpi label="Bot" value={s.data.configured ? "Configured" : "Not configured"} hint={`${s.data.mode} mode`} />
            <Kpi label="Connected users" value={count(s.data.connected_users)} hint={`${s.data.adoption_percentage}% adoption`} />
            <Kpi label="Delivered" value={count(s.data.sent)} hint={`${count(s.data.pending)} pending`} />
            <Kpi label="Failed deliveries" value={count(s.data.failed)} hint={`${count(s.data.failed_updates)} failed updates`} />
          </>
        )}
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>Integration status</h2>
          <Facts data={s.data ? { mode: s.data.mode, webhook_configured: s.data.webhook_configured, last_update_processed: s.data.last_update_processed } : undefined} />
        </Card>
        <Card>
          <h2>Recent errors</h2>
          {!s.data?.recent_errors?.length ? <Empty title="No recent errors">Deliveries are healthy.</Empty> : (
            <ul className="admin-list">
              {s.data.recent_errors.map((e, i) => (
                <li key={i}><span><strong>{e.error}</strong><small>{count(e.times)}× · last {when(e.last_seen)}</small></span></li>
              ))}
            </ul>
          )}
        </Card>
      </div>
      <Card>
        <h2>Delivery history</h2>
        {history.isLoading ? <GlassSkeleton /> : (
          <div className="table-scroll">
            <table className="admin-table">
              <thead><tr><th>Queued</th><th>Type</th><th>Status</th><th>Retries</th><th>Sent</th><th>Error</th></tr></thead>
              <tbody>
                {(history.data || []).map((h, i) => (
                  <tr key={i}>
                    <td>{when(h.created_at)}</td><td>{h.type}</td><td><StatusPill status={String(h.status)} /></td>
                    <td>{count(h.retries)}</td><td>{when(h.sent_at)}</td><td>{h.error || "—"}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Card>
    </div>
  );
}

export function SystemPage() {
  const health = useData<Datum & { recent_errors?: Datum[] }>("/admin/system/health"),
    info = useData<Datum>("/admin/system/information"),
    jobs = useData<Datum[]>("/admin/system/jobs");
  return (
    <div className="admin-page">
      <div className="page-head">
        <div>
          <p className="eyebrow">MONITORING</p>
          <h1>System Health</h1>
          <p>Sanitized status only: no secrets, configuration values or stack traces.</p>
        </div>
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>Status</h2>
          <Facts data={health.data ? { status: health.data.status, database: health.data.database, database_latency_ms: health.data.database_latency_ms, telegram: health.data.telegram, uptime: health.data.uptime } : undefined} />
        </Card>
        <Card>
          <h2>Application</h2>
          <Facts data={info.data} />
        </Card>
      </div>
      <div className="dashboard-pair">
        <Card>
          <h2>Background jobs</h2>
          {jobs.isLoading ? <GlassSkeleton /> : !jobs.data?.length ? <Empty title="No runs yet">Jobs report here after their first run.</Empty> : (
            <ul className="admin-list">
              {jobs.data.map((j) => (
                <li key={String(j.job)}>
                  <span>
                    <strong>{j.job}</strong>
                    <small>Last success {when(j.last_success)}{j.last_failure ? ` · last failure ${when(j.last_failure)} (${j.last_error})` : ""}</small>
                  </span>
                </li>
              ))}
            </ul>
          )}
        </Card>
        <Card>
          <h2>Recent system errors</h2>
          {!health.data?.recent_errors?.length ? <Empty title="No recent errors">Nothing has failed since the last restart.</Empty> : (
            <ul className="admin-list">
              {health.data.recent_errors.map((e, i) => (
                <li key={i}><span><strong>{e.type}</strong><small>{e.source} · {when(e.at)}</small></span></li>
              ))}
            </ul>
          )}
        </Card>
      </div>
      {health.error && <ErrorBox error={health.error} retry={() => health.refetch()} />}
    </div>
  );
}
