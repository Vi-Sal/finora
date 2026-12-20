import { tr } from "../../i18n/core";
import { useState } from "react";
import { Link } from "react-router-dom";
import {
  addMonths,
  addWeeks,
  startOfMonth,
  endOfMonth,
  startOfWeek,
  endOfWeek,
  eachDayOfInterval,
} from "date-fns";
import { ChevronLeft, ChevronRight, Plus } from "lucide-react";
import { useData, params } from "../../services/api";
import { useWorkspace } from "../../app/context";
import { useUI } from "../../stores/ui";
import { Card, Busy, Empty, ErrorBox } from "../../components/glass/System";
import { displayDate, iso, localToday, money, shortDate, label } from "../../utils/format";
import type { Datum } from "../../types";
export default function Calendar() {
  const { prefs, add } = useWorkspace(),
    hide = useUI((s) => s.privacy),
    [day, setDay] = useState(localToday(prefs.timezone)),
    [view, setView] = useState("Month"),
    d = new Date(day + "T12:00:00"),
    week = {
      weekStartsOn: (prefs.week_start % 7) as 0 | 1 | 2 | 3 | 4 | 5 | 6,
    },
    first = startOfWeek(view === "Week" ? d : startOfMonth(d), week),
    last = endOfWeek(view === "Week" ? d : endOfMonth(d), week),
    days = eachDayOfInterval({ start: first, end: last }),
    query = params({ from: iso(first), to: iso(last) }),
    q = useData<Datum[]>("/calendar" + query),
    totals = useData<Datum[]>("/calendar/daily-summary" + query),
    daily = totals.data?.find((r) => r.date === day);
  return (
    <>
      <div className="page-head">
        <div>
          <p className="eyebrow">{tr("SCHEDULE")}</p>
          <h1>{tr("Financial calendar")}</h1>
          <p>{tr("Payments, plans, and recorded activity.")}</p>
        </div>
        <button className="primary" onClick={() => add(undefined, day)}>
          <Plus size={16} />
          {tr("Add transaction")}
        </button>
      </div>
      <Card>
        <div className="toolbar">
          <div className="actions">
            <button
              className="icon"
              aria-label={tr("Previous period")}
              onClick={() =>
                setDay(
                  iso(view === "Week" ? addWeeks(d, -1) : addMonths(d, -1)),
                )
              }
            >
              <ChevronLeft size={16} />
            </button>
            <h2>{displayDate(d, "MMMM yyyy")}</h2>
            <button
              className="icon"
              aria-label={tr("Next period")}
              onClick={() =>
                setDay(iso(view === "Week" ? addWeeks(d, 1) : addMonths(d, 1)))
              }
            >
              <ChevronRight size={16} />
            </button>
          </div>
          <div className="segments">
            {["Month", "Week", "Agenda"].map((v) => (
              <button
                className={v === view ? "selected" : ""}
                key={v}
                onClick={() => setView(v)}
              >
                {tr(v)}
              </button>
            ))}
          </div>
        </div>
        {q.error ? (
          <ErrorBox error={q.error} />
        ) : q.isLoading ? (
          <Busy />
        ) : view === "Agenda" ? (
          <>
            {q.data?.length ? (
              q.data.map((e, i) => (
                <Link key={i} className="item-link" to={String(e.path)}>
                  {shortDate(e.date)} · {e.title}
                  <b>{money(e.amount, e.currency, hide)}</b>
                </Link>
              ))
            ) : (
              <Empty title={tr("No events this month")} />
            )}
          </>
        ) : (
          <>
            <div className="calendar-grid">
              {days.slice(0, 7).map((v) => (
                <strong key={iso(v)}>{displayDate(v, "EEE")}</strong>
              ))}
              {days.map((v) => {
                const key = iso(v),
                  events = q.data?.filter((e) => e.date === key) || [];
                return (
                  <button
                    aria-label={key + " · " + events.length + " events"}
                    className={
                      (key === day ? "current " : "") +
                      (v.getMonth() !== d.getMonth() ? "outside" : "")
                    }
                    key={key}
                    onClick={() => setDay(key)}
                  >
                    {v.getDate()}
                    <div>
                      {events.slice(0, 3).map((e, i) => (
                        <i key={i} className={String(e.type).toLowerCase()} />
                      ))}
                    </div>
                  </button>
                );
              })}
            </div>
            <h2>{shortDate(day)}</h2>
            <p>
              {tr("Income")} {money(daily ? daily.income : "0", prefs.currency, hide)} {tr("· Expenses")}{" "}
              {money(daily ? daily.expenses : "0", prefs.currency, hide)}
            </p>
            {q.data?.some((e) => e.date === day) ? (
              q.data
                .filter((e) => e.date === day)
                .map((e, i) => (
                  <Link
                    className="item-link"
                    to={
                      String(e.path) +
                      (e.path === "/transactions" ? "?id=" + e.id : "")
                    }
                    key={i}
                  >
                    <span>
                      {e.title}
                      <small>{label(e.type)}</small>
                    </span>
                    <b>{money(e.amount, e.currency, hide)}</b>
                  </Link>
                ))
            ) : (
              <Empty title={tr("No events for this day")} />
            )}
          </>
        )}
      </Card>
    </>
  );
}
