import {useData} from "../../services/api";
import {Busy,Card,Empty,ErrorBox} from "../../components/glass/System";
import type {Datum} from "../../types";

export default function AdminHealth(){
  const endpoint="/admin/financial-health";
  const data=useData<{minimumCohort:number;version:string;trends:Datum[]}>(endpoint+"/overview");
  const buckets=useData<Datum[]>(endpoint+"/distribution");
  const adoption=useData<Datum>(endpoint+"/adoption");
  return <><div className="page-head"><div><h1>Financial Health analytics</h1><p>Aggregate monthly results by reporting currency.</p></div></div>
    {data.isLoading?<Busy/>:data.error?<ErrorBox error={data.error}/>:<Card><h2>Monthly cohort trends</h2><p>Minimum cohort size {data.data?.minimumCohort}</p>
      {data.data?.trends.length?data.data.trends.map((row,i)=><div className="item-link" key={i}><span>{row.day} · {row.currency} · {row.cohort} participants</span><strong>Average {row.average} · Median {row.median} · Coverage {row.coverage}%</strong></div>):<Empty title="No publishable cohorts"/>}</Card>}
    <Card><h2>Score distribution</h2>{buckets.error?<ErrorBox error={buckets.error}/>:buckets.isLoading?<Busy/>:!buckets.data?.length?<Empty title="No publishable score distributions"/>:buckets.data.map((r,i)=><div key={i} className="item-link">{r.day} · {r.currency} · {String(r.level).replaceAll("_"," ").toLowerCase()}<b>{r.cohort}</b></div>)}</Card>
    <Card><h2>Feature adoption</h2>{adoption.error?<ErrorBox error={adoption.error}/>:adoption.isLoading?<Busy/>:adoption.data?.adopted==null?<Empty title="Cohort too small to publish"/>:<p>{adoption.data.adopted} of {adoption.data.eligible} eligible accounts have an assessment.</p>}</Card>
  </>;
}
