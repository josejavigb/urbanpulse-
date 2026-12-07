// Alineación offline de series ya recogidas por observabilidad; no colector ni exportador.
function instant(value) {
  if(!Number.isSafeInteger(value)||value<0) throw new TypeError('UTC epoch ms no válido');
}
export function alignObservability(windows,samples) {
  let lastEnd=-1;const series=new Map();
  for(const w of windows) {
    instant(w.startMs);instant(w.endMs);
    if(w.endMs<=w.startMs||w.startMs<lastEnd) throw new TypeError('Ventanas inválidas');
    lastEnd=w.endMs;
  }
  for(const p of samples) {
    instant(p.atMs);
    if(p.source!=='observability'||!['gauge','counter'].includes(p.kind)
      ||typeof p.seriesId!=='string'||!p.seriesId||typeof p.metric!=='string'||!p.metric
      ||typeof p.unit!=='string'||!p.unit||!Number.isFinite(p.value)||(p.kind==='counter'&&p.value<0)) {
      throw new TypeError('Serie de observabilidad inválida');
    }
    if(!series.has(p.seriesId)) series.set(p.seriesId,{seriesId:p.seriesId,metric:p.metric,unit:p.unit,
      kind:p.kind,source:p.source,points:[]});
    const entry=series.get(p.seriesId);
    if(entry.metric!==p.metric||entry.unit!==p.unit||entry.kind!==p.kind) throw new TypeError('Serie incompatible');
    entry.points.push({atMs:p.atMs,value:p.value});
  }
  for(const entry of series.values()) {
    entry.points.sort((a,b)=>a.atMs-b.atMs);
    if(entry.points.some((p,i)=>i>0&&p.atMs===entry.points[i-1].atMs)) throw new TypeError('Timestamp repetido');
    entry.resets=entry.kind==='counter'?entry.points.filter((p,i)=>i>0&&p.value<entry.points[i-1].value).map(p=>p.atMs):[];
  }
  return windows.map(w=>({startMs:w.startMs,endMs:w.endMs,series:[...series.values()].map(entry=>{
    const points=entry.points.filter(p=>p.atMs>=w.startMs&&p.atMs<w.endMs);
    const resetDetected=entry.resets.some(t=>t>=w.startMs&&t<w.endMs);
    const coverageSeconds=points.length>1?(points.at(-1).atMs-points[0].atMs)/1000:0;
    const delta=entry.kind==='counter'&&points.length>1&&!resetDetected?points.at(-1).value-points[0].value:null;
    return {seriesId:entry.seriesId,metric:entry.metric,source:entry.source,kind:entry.kind,unit:entry.unit,
      samples:points.length,min:points.length?points.reduce((v,p)=>Math.min(v,p.value),Infinity):null,
      max:points.length?points.reduce((v,p)=>Math.max(v,p.value),-Infinity):null,points,coverageSeconds,resetDetected,delta,
      ratePerSecond:delta===null?null:delta/coverageSeconds};
  })}));
}
