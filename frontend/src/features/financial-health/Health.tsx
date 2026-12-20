import { categoryName, locale, tr } from "../../i18n/core";
import {useState, type FormEvent} from "react";
import {addDays,addMonths,formatISO,parseISO} from "date-fns";
import {Link} from "react-router-dom";
import {HeartPulse, PiggyBank, ChartPie, ShieldCheck, ArrowLeftRight, HandCoins, CalendarCheck} from "lucide-react";
import {LineChart, Line, XAxis, YAxis, Tooltip, ResponsiveContainer} from "recharts";
import {api,useData,useSave} from "../../services/api";
import {Busy,Card,Empty,ErrorBox} from "../../components/glass/System";
import {useUI} from "../../stores/ui";
import {money,localToday} from "../../utils/format";
import {useWorkspace} from "../../app/context";
import type {Datum} from "../../types";
import "./health.css";
import { Mascot } from "../../components/theme/Illustrations";

type Decimal = string | number | null;
type Assessment = {
  result:{score:number|null;status:string;level:string|null;confidence:string;coverage:number;components:Component[]};
  observation:{currency:string;start:string;end:string;targetMonths:Decimal;inputs:Record<string, Decimal>};
  emergency:{months:Decimal;target:Decimal;remaining:Decimal;monthsToTarget:Decimal};
  version:string;calculatedAt:string;scoreChange?:number;comparisonStatus?:string;
};
type Component = {code:string;weight:number;score:Decimal;contribution:Decimal};
type Comparison = {current:Assessment;projected:Assessment;assumptions:string[]};
type Settings = {currency:string;target_months:Decimal;debt_status:string;debt_payment:Decimal;debt_currency:string|null;
  emergency_confirmed:boolean;obligations_confirmed:boolean;monthly_contribution:Decimal;weekly:boolean;monthly:boolean;
  walletIds:string[];goalIds:string[];categoryIds:string[]};
type Recommendation = {code:string;description:string;priority:string;path:string};
const base="/financial-health";
const indicators = {
  SAVINGS:[PiggyBank,"Savings habits","Recorded income less eligible expenses relative to income."],
  SPENDING:[ChartPie,"Spending discipline","Actual spending against a completed budget period."],
  EMERGENCY:[ShieldCheck,"Emergency readiness","Designated reserves relative to monthly essential expenses."],
  CASH_FLOW:[ArrowLeftRight,"Cash flow health","Bill coverage, completed-month cash flow and income variation."],
  DEBT:[HandCoins,"Debt management","Declared monthly repayments relative to recorded monthly income."],
  CONSISTENCY:[CalendarCheck,"Financial consistency","Completed reviews and confirmations of financial records."],
} as const;
const words=(v:string)=>tr(v.toLowerCase().replaceAll("_"," "));
const componentName=(v:string)=>tr(indicators[v as keyof typeof indicators]?.[1]||words(v));
const format=(v:Decimal|undefined)=>v==null?tr("Unavailable"):Number(v).toLocaleString(undefined,{maximumFractionDigits:2});
const cash=(v:Decimal|undefined,currency:string)=>money(v==null?null:String(v),currency);
const metrics:Record<string, [string,string,boolean][]> = {
  SAVINGS:[["Eligible income","income",true],["Eligible expenses","expenses",true]],
  SPENDING:[["Budget utilization (%)","utilization",false]],
  EMERGENCY:[["Designated reserves","emergencySavings",true],["Essential monthly expenses","essentialMonthly",true]],
  CASH_FLOW:[["Available liquid funds","liquid",true],["Upcoming obligations","obligations",true],["Historical stability (%)","stability",false]],
  DEBT:[["Monthly repayment","debtPayment",true],["Average monthly income","monthlyIncome",true]],
  CONSISTENCY:[["Review score","consistency",false]],
};

function Gauge({value}:{value:Assessment}){
  const {score,level,confidence,coverage,status}=value.result;
  return <div className="health-gauge-row" data-health-level={level??"UNKNOWN"}>
    <div className="health-gauge" role="img" aria-label={score==null?tr("Score unavailable"):score+" "+tr("out of 100")}>
      <svg aria-hidden="true" viewBox="0 0 120 120"><circle cx="60" cy="60" r="51"/><circle className="health-gauge-fill" cx="60" cy="60" r="51" pathLength="100" strokeDasharray={`${score??0} 100`}/></svg>
      <div><strong>{score??"—"}</strong><small>{tr("out of 100")}</small></div>
    </div>
    <div><h2>{level?words(level):words(status)}</h2><p>{coverage}{tr("% data coverage ·")} {words(confidence)} {tr("confidence")}</p>{status==="PRELIMINARY"&&<small>{tr("Preliminary assessment")}</small>}{value.scoreChange!=null&&<small>{value.scoreChange>0?"+":""}{value.scoreChange} {tr("points since the previous comparable day")}</small>}{value.comparisonStatus==="DIFFERENT_DATA"&&<small>{tr("Previous observation uses different data coverage or is preliminary.")}</small>}</div>
  </div>;
}

export function HealthWidget(){
  const {user}=useWorkspace();
  const enabled=!!user.permissions?.includes("FINANCIAL_HEALTH_VIEW_OWN");
  const health=useData<Assessment>(base+"/score",enabled);
  const hidden=useUI(s=>s.privacy);
  if(!enabled)return null;
  return <Card className="health-widget health-hero"><div className="health-heading"><HeartPulse size={20}/><h2>{tr("Financial Health")}</h2><Link to={base}>{tr("View details")}</Link></div>
    {hidden?<p>{tr("Score hidden in privacy mode.")}</p>:health.isLoading?<Busy/>:health.error?<ErrorBox error={health.error}/>:health.data&&<Gauge value={health.data}/>}
  </Card>;
}

function History(){
  const [days,setDays]=useState(90);
  const [kind,setKind]=useState("DAILY");
  const query=useData<Assessment[]>(base+"/history?kind="+kind+"&limit="+days);
  const observed=[...(query.data||[])].reverse();
  const known=new Map(observed.map(row=>[kind==="DAILY"?row.observation.end:row.observation.end.slice(0,7),row.result.score]));
  const rows:{date:string;score:number|null}[]=[];
  if(observed.length){
    const first=parseISO(observed[0].observation.end);
    const last=parseISO(observed[observed.length-1].observation.end);
    const monthly=kind==="MONTHLY";
    for(let date=monthly?new Date(first.getFullYear(),first.getMonth(),1):first;date<=last;date=monthly?addMonths(date,1):addDays(date,1)){
      const key=formatISO(date,{representation:"date"}).slice(0,monthly?7:10);
      rows.push({date:key,score:known.get(key)??null});
    }
  }
  return <Card><h2>{tr("Score history")}</h2><div className="actions">
    <label>{tr("Snapshot")}<select value={kind} onChange={e=>setKind(e.target.value)}><option value="DAILY">{tr("Daily")}</option><option value="MONTHLY">{tr("Monthly")}</option></select></label>
    <label>{tr("Observations")}<select value={days} onChange={e=>setDays(Number(e.target.value))}>{[30,90,365].map(n=><option key={n}>{n}</option>)}</select></label>
  </div>{query.isLoading?<Busy/>:query.error?<ErrorBox error={query.error}/>:rows.some(r=>r.score!=null)?
    <div className="health-chart" role="img" aria-label={tr("Recorded financial health scores over time")}><ResponsiveContainer><LineChart data={rows}>
      <XAxis dataKey="date" minTickGap={25}/><YAxis domain={[0,100]}/><Tooltip/><Line name={tr("Score")} dataKey="score" stroke="var(--blue)" connectNulls={false}/>
    </LineChart></ResponsiveContainer></div>:<Empty title={tr("No scored observations for this range")}/>}</Card>;
}

function Simulator({assessment}:{assessment:Assessment}){
  const [result,setResult]=useState<Comparison|null>(null);
  const [error,setError]=useState<Error|null>(null);
  const [busy,setBusy]=useState(false);
  const inputs={monthlyIncomeChange:"Monthly income change",monthlyExpenseChange:"Monthly expense change",emergencyChange:"Emergency savings change",monthlyDebtChange:"Monthly repayment change",purchase:"One-time purchase",monthlyEssentialChange:"Monthly essential expense change",monthlyContributionChange:"Monthly emergency contribution change"};
  async function submit(e:FormEvent<HTMLFormElement>){
    e.preventDefault();setError(null);setResult(null);setBusy(true);
    const body=Object.fromEntries(Array.from(new FormData(e.currentTarget).entries()).filter(([,value])=>value!==""));
    try{setResult(await api<Comparison>(base+"/simulate","POST",body));}catch(ex){setError(ex as Error);}finally{setBusy(false);}
  }
  return <Card><h2>{tr("Financial simulator")}</h2><p>{tr("Enter changes in")} {assessment.observation.currency}{tr(". Negative changes reduce the current value. Projections are illustrative.")}</p>
    <form className="form" onSubmit={submit} onReset={()=>{setResult(null);setError(null);}}>
      {Object.entries(inputs).map(([name,label])=><label key={name}>{tr(label)}<input type="number" name={name} min={name==="purchase"?0:undefined} step=".0001" placeholder="0"/></label>)}
      <div className="actions"><button className="primary" disabled={busy}>{tr("Calculate scenario")}</button><button type="reset">{tr("Reset")}</button></div>
    </form>{error&&<ErrorBox error={error}/>}
    {result&&<div className="health-comparison"><Gauge value={result.current}/><Gauge value={result.projected}/>
      <p>{tr("Current and projected scores")}{result.current.result.score!=null&&result.projected.result.score!=null? " · "+(result.projected.result.score-result.current.result.score)+" points":""}</p>
      <dl>{result.projected.result.components.map((c,i)=><div key={c.code}><dt>{componentName(c.code)}</dt><dd>{format(result.current.result.components[i]?.score)} → {format(c.score)}</dd></div>)}</dl>
      {result.assumptions.map(t=><p key={t}>{tr(t)}</p>)}</div>}
  </Card>;
}

function Configuration({initial}:{initial:Settings}){
  const wallets=useData<Datum[]>("/wallets"),goals=useData<Datum[]>("/saving-goals"),categories=useData<Datum[]>("/categories");
  const save=useSave();
  const [saved,setSaved]=useState(false);
  const lists={walletIds:(wallets.data||[]).filter(x=>!x.archived&&x.liquid),goalIds:(goals.data||[]).filter(x=>x.status!=="CANCELLED"),categoryIds:(categories.data||[]).filter(x=>x.type==="EXPENSE"&&!x.archived)};
  return <Card><h2>{tr("Financial Health settings")}</h2><form className="form" onChange={()=>setSaved(false)} onSubmit={e=>{
    e.preventDefault();const form=new FormData(e.currentTarget);
    const body=Object.fromEntries(Array.from(form.entries()).filter(([,value])=>value!==""));
    save.mutate({path:base+"/settings",method:"PATCH",body:{...body,...Object.fromEntries(Object.entries({walletIds:wallets.isSuccess,goalIds:goals.isSuccess,categoryIds:categories.isSuccess}).filter(([,ready])=>ready).map(([k])=>[k,form.getAll(k)])),
      emergencyConfirmed:form.has("emergencyConfirmed"),obligationsConfirmed:form.has("obligationsConfirmed"),weekly:form.has("weekly"),monthly:form.has("monthly")}},
      {onSuccess:()=>setSaved(true)});
  }}>
    <label>{tr("Reporting currency")}<select name="currency" defaultValue={initial.currency}><option>USD</option><option>KHR</option></select></label>
    <label>{tr("Emergency target in months")}<input name="targetMonths" type="number" min="1" max="60" step=".01" defaultValue={String(initial.target_months)}/></label>
    <label>{tr("Monthly emergency contribution")}<input name="monthlyContribution" type="number" min="0" step=".0001" defaultValue={String(initial.monthly_contribution??"")}/></label>
    <label className="check"><input type="checkbox" name="emergencyConfirmed" defaultChecked={initial.emergency_confirmed}/> {tr("I confirm my emergency reserves, including zero if none are selected")}</label>
    {([["walletIds","Emergency wallets"],["goalIds","Emergency savings goals"],["categoryIds","Essential expense categories"]] as const).map(([key,label])=><details key={key}><summary>{tr(label)}</summary>
      {lists[key].map(r=><label className="check" key={String(r.id)}><input type="checkbox" name={key} value={String(r.id)} defaultChecked={initial[key].includes(String(r.id))}/>{categoryName(String(r.name), r.builtin_category)}</label>)}</details>)}
    <label className="check"><input type="checkbox" name="obligationsConfirmed" defaultChecked={initial.obligations_confirmed}/> {tr("Confirm no upcoming obligations when none are listed")}</label>
    <label>{tr("Debt status")}<select name="debtStatus" defaultValue={initial.debt_status}><option value="UNKNOWN">{tr("Prefer to leave unspecified")}</option><option value="NONE">{tr("No debt")}</option><option value="DECLARED">{tr("I have debt")}</option></select></label>
    <label>{tr("Monthly debt payment")}<input type="number" min="0" step=".0001" name="debtPayment" defaultValue={String(initial.debt_payment??"")}/></label>
    <label>{tr("Repayment currency")}<select name="debtCurrency" defaultValue={initial.debt_currency||initial.currency}><option>USD</option><option>KHR</option></select></label>
    <label className="check"><input type="checkbox" name="weekly" defaultChecked={initial.weekly}/> {tr("Telegram weekly Financial Health reminder")}</label>
    <label className="check"><input type="checkbox" name="monthly" defaultChecked={initial.monthly}/> {tr("Telegram monthly report reminder")}</label>
    <button className="primary" disabled={save.isPending}>{tr("Save settings")}</button>
    {saved&&<p role="status">{tr("Settings saved.")}</p>}{save.error&&<ErrorBox error={save.error}/>}
  </form></Card>;
}

function Review(){
  const save=useSave();
  const {prefs}=useWorkspace();
  return <Card><h2>{tr("Review a financial period")}</h2><form className="form" onSubmit={e=>{
    e.preventDefault();const data=new FormData(e.currentTarget);
    save.mutate({path:base+"/reviews",body:{periodEnd:data.get("periodEnd"),complete:data.has("complete"),obligationsReviewed:data.has("obligations"),savingsReviewed:data.has("savings")}});
  }}>
    <label>{tr("Period ending")}<input type="date" name="periodEnd" required defaultValue={localToday(prefs.timezone)} max={localToday(prefs.timezone)}/></label>
    <label className="check"><input type="checkbox" name="complete"/> {tr("I reviewed my transaction records for completeness")}</label>
    <label className="check"><input type="checkbox" name="obligations"/> {tr("I reviewed my upcoming obligations")}</label>
    <label className="check"><input type="checkbox" name="savings"/> {tr("I reviewed my savings plan")}</label>
    <button className="primary" disabled={save.isPending}>{tr("Record review")}</button>{save.isSuccess&&<p role="status">{tr("Review recorded.")}</p>}
  </form></Card>;
}

export default function Health(){
  const hidden=useUI(s=>s.privacy);
  const [tab,setTab]=useState("Overview");
  const query=useData<Assessment>(base+"/overview");
  const recommendations=useData<Recommendation[]>(base+"/recommendations",tab==="Overview"&&!hidden);
  const settings=useData<Settings>(base+"/settings",tab==="Settings");
  const months=useData<Assessment[]>(base+"/reports",tab==="Reports"&&!hidden);
  const milestones=useData<Datum[]>(base+"/milestones",tab==="Achievements"&&!hidden);
  const save=useSave();
  const value=query.data;
  return <><div className="page-head"><div><h1>{tr("Financial Health")}</h1><p>{tr("A personal wellness indicator for reflection and planning.")}</p></div><Mascot name="heart" size={110} className="page-mascot" decor /></div>
    <div className="segments slim" aria-label={tr("Financial health sections")}>{["Overview","History","Simulator","Reports","Achievements","Settings"].map(t=><button key={t} aria-pressed={t===tab} className={t===tab?"selected":""} onClick={()=>setTab(t)}>{tr(t)}</button>)}</div>
    {tab==="Settings"&&!hidden?<div className="health-grid">{settings.error?<ErrorBox error={settings.error}/>:settings.data?<Configuration initial={settings.data}/>:<Busy/>}<Review/></div>:
      hidden?<Card><p>{tr("Financial health values are hidden in privacy mode.")}</p></Card>:
      tab==="History"?<History/>:tab==="Reports"?<Card><h2>{tr("Monthly reports")}</h2>
        {months.error?<ErrorBox error={months.error}/>:months.isLoading?<Busy/>:!months.data?.length?<Empty title={tr("No finalized monthly reports yet")}/>:months.data.map(m=>{
          const period=m.observation.end.slice(0,7);
          if (locale() === "km-KH") return (
            <button type="button" key={period} className="item-link" onClick={async () => {
              try {
                const { downloadKhmerReport } = await import("./khmerPdf");
                await downloadKhmerReport(period);
              } catch {
                useUI.getState().notify(tr("Could not download the report."));
              }
            }}>{period}<b>{tr("Download PDF")}</b></button>
          );
          return <a className="item-link" key={period} href={`/api/v1${base}/reports/${period}/pdf`}>{period}<b>{tr("Download PDF")}</b></a>;
        })}</Card>:tab==="Achievements"?<Card><h2>{tr("Achievements")}</h2>{milestones.error?<ErrorBox error={milestones.error}/>:milestones.isLoading?<Busy/>:!milestones.data?.length?<Empty title={tr("No achievements yet")}/>:milestones.data.map(m=><div className="item-link" key={String(m.code)}>{words(String(m.code))}<small>{String(m.achieved_at).slice(0,10)}</small></div>)}</Card>:
      query.error?<ErrorBox error={query.error} retry={()=>query.refetch()}/>:!value?<Busy/>:tab==="Simulator"?<Simulator assessment={value}/>:<>
        <Card className="health-hero"><div className="health-heading"><h2>{tr("Your assessment")}</h2><button disabled={save.isPending} onClick={()=>save.mutate({path:base+"/recalculate"})}>{tr("Refresh score")}</button></div><Gauge value={value}/>
          <small>{value.observation.start} {tr("to")} {value.observation.end} · {value.observation.currency} {tr("· Updated")} {new Date(value.calculatedAt).toLocaleString()}</small>
          {value.result.score==null&&<p>{tr("Start by recording")} <Link to="/transactions">{tr("income and expenses")}</Link>{tr(", reviewing your records, and setting a")} <Link to="/budgets">{tr("budget")}</Link>{tr(". You can configure emergency savings and debt in Settings.")}</p>}
        </Card>
        <div className="health-grid">{value.result.components.map(c=>{
          const [Icon,title,description]=indicators[c.code as keyof typeof indicators];
          return <Card key={c.code}><h2><Icon size={19}/>{tr(title)}</h2><p>{tr(description)}</p><strong>{c.score==null?tr("Unavailable"):format(c.score)+" / 100"}</strong><small>{tr("Weight")} {c.weight}{tr("% · Contribution")} {format(c.contribution)}</small>
            <dl>{metrics[c.code].map(([label,key,monetary])=><div key={key}><dt>{tr(label)}</dt><dd>{monetary?cash(value.observation.inputs[key],value.observation.currency):format(value.observation.inputs[key])}</dd></div>)}</dl>
          </Card>;
        })}</div>
        <Card><h2>{tr("Emergency fund")}</h2><dl>
          <div><dt>{tr("Designated emergency savings")}</dt><dd>{cash(value.observation.inputs.emergencySavings,value.observation.currency)}</dd></div>
          <div><dt>{tr("Monthly essential expenses")}</dt><dd>{cash(value.observation.inputs.essentialMonthly,value.observation.currency)}</dd></div>
          <div><dt>{tr("Months covered")}</dt><dd>{format(value.emergency.months)} / {format(value.observation.targetMonths)}</dd></div>
          <div><dt>{tr("Amount remaining")}</dt><dd>{cash(value.emergency.remaining,value.observation.currency)}</dd></div>
          <div><dt>{tr("Estimated months to target")}</dt><dd>{format(value.emergency.monthsToTarget)}</dd></div>
        </dl><button onClick={()=>setTab("Settings")}>{tr("Configure emergency fund")}</button></Card>
        <Card><h2>{tr("Improvement plan")}</h2>{recommendations.error?<ErrorBox error={recommendations.error}/>:recommendations.isLoading?<Busy/>:!recommendations.data?.length?<Empty title={tr("No open suggestions")}/>:recommendations.data.map(r=><div className="item-link" key={r.code}><div><strong>{componentName(r.code)}</strong><p>{tr(r.description)}</p><Link to={r.path} onClick={()=>{if(r.path===base)setTab("Settings");}}>{tr("Review")}</Link></div><button className="secondary" disabled={save.isPending} onClick={()=>save.mutate({path:base+"/recommendations/"+r.code+"/dismiss"})}>{tr("Dismiss")}</button></div>)}</Card>
      </>}
  </>;
}
