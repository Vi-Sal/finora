import { tr } from "../../i18n/core";
import {useData} from "../../services/api";
import {Busy,Card,Empty,ErrorBox} from "../../components/glass/System";
import type {Datum} from "../../types";

export default function AdminHealth(){
  const endpoint="/admin/financial-health";
  const data=useData<{minimumCohort:number;version:string;trends:Datum[]}>(endpoint+"/overview");
  const buckets=useData<Datum[]>(endpoint+"/distribution");
  const adoption=useData<Datum>(endpoint+"/adoption");
  return <><div className="page-head"><div><h1>{tr("Financial Health analytics")}</h1><p>{tr("Aggregate monthly results by reporting currency.")}</p></div></div>
    {data.isLoading?<Busy/>:data.error?<ErrorBox error={data.error}/>:<Card><h2>{tr("Monthly cohort trends")}</h2><p>{tr("Minimum cohort size")} {data.data?.minimumCohort}</p>
      {data.data?.trends.length?data.data.trends.map((row,i)=><div className="item-link" key={i}><span>{row.day} · {row.currency} · {row.cohort} {tr("participants")}</span><strong>{tr("Average")} {row.average} {tr("· Median")} {row.median} {tr("· Coverage")} {row.coverage}%</strong></div>):<Empty title={tr("No publishable cohorts")}/>}</Card>}
    <Card><h2>{tr("Score distribution")}</h2>{buckets.error?<ErrorBox error={buckets.error}/>:buckets.isLoading?<Busy/>:!buckets.data?.length?<Empty title={tr("No publishable score distributions")}/>:buckets.data.map((r,i)=><div key={i} className="item-link">{r.day} · {r.currency} · {tr(String(r.level).replaceAll("_"," ").toLowerCase())}<b>{r.cohort}</b></div>)}</Card>
    <Card><h2>{tr("Feature adoption")}</h2>{adoption.error?<ErrorBox error={adoption.error}/>:adoption.isLoading?<Busy/>:adoption.data?.adopted==null?<Empty title={tr("Cohort too small to publish")}/>:<p>{adoption.data.adopted} {tr("of")} {adoption.data.eligible} {tr("eligible accounts have an assessment.")}</p>}</Card>
  </>;
}
