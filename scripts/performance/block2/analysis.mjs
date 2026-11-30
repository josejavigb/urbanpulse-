// Análisis offline. Todas las políticas y los datos se inyectan; no hay SLO por defecto.
const numeric=v=>typeof v==='number'&&Number.isFinite(v);
function metricValue(metrics,key) {
  const value=metrics?.[key];
  return numeric(value)&&value>=0&&(!['errorRate','dropRate'].includes(key)||value<=1)
    &&(key!=='droppedIterations'||Number.isSafeInteger(value))?value:null;
}
const enoughSamples=(metrics,min)=>Number.isSafeInteger(metrics?.samples)&&metrics.samples>=min;
function nonnegative(v,name) { if(!numeric(v)||v<0) throw new TypeError(name+' no válido'); return v; }
function count(v,name,min=0) { if(!Number.isSafeInteger(v)||v<min) throw new TypeError(name+' no válido'); return v; }
function quantile(sorted,p) {
  if(!sorted.length) return null;
  const position=(sorted.length-1)*p, lo=Math.floor(position), hi=Math.ceil(position);
  return sorted[lo]+(sorted[hi]-sorted[lo])*(position-lo);
}
export function summarizeWindow({durationSeconds,latenciesMs,failedRequests=null,droppedIterations=null,
  scheduledIterations=null,startedIterations=null}) {
  nonnegative(durationSeconds,'durationSeconds');
  if(durationSeconds===0||!Array.isArray(latenciesMs)) throw new TypeError('Ventana inválida');
  const sorted=latenciesMs.map(v=>nonnegative(v,'latencia')).sort((a,b)=>a-b);
  const samples=sorted.length;
  for(const [name,value] of Object.entries({failedRequests,droppedIterations,scheduledIterations,startedIterations})) {
    if(value!==null) count(value,name);
  }
  if(failedRequests>samples || (scheduledIterations!==null&&droppedIterations!==null&&droppedIterations>scheduledIterations)) {
    throw new TypeError('Conteos incompatibles');
  }
  return {samples,p50Ms:quantile(sorted,.5),p95Ms:quantile(sorted,.95),p99Ms:quantile(sorted,.99),
    throughputRps:samples/durationSeconds,errorRate:samples&&failedRequests!==null?failedRequests/samples:null,
    droppedIterations,dropRate:scheduledIterations>0&&droppedIterations!==null?droppedIterations/scheduledIterations:null,
    offeredRps:scheduledIterations===null?null:scheduledIterations/durationSeconds,startedIterations};
}
export function summarizeRepetitions(values) {
  if(!Array.isArray(values)) throw new TypeError('Repeticiones ausentes');
  values.forEach(v=>{if(v!==null) nonnegative(v,'estadístico');});
  const status=values.includes(null)?'missingData':values.length<3?'insufficientRepetitions':'complete';
  const sorted=[...values].sort((a,b)=>a-b);
  const min=status==='complete'?sorted[0]:null, max=status==='complete'?sorted.at(-1):null;
  return {status,values:[...values],median:status==='complete'?quantile(sorted,.5):null,min,max,
    range:status==='complete'?max-min:null};
}
function timeline(windows) {
  if(!Array.isArray(windows)) throw new TypeError('Ventanas ausentes');
  let previous=-1;
  for(const w of windows) {
    nonnegative(w.startSeconds,'startSeconds');nonnegative(w.endSeconds,'endSeconds');
    if(w.endSeconds<=w.startSeconds||w.startSeconds<previous) throw new TypeError('Ventanas solapadas/desordenadas');
    previous=w.endSeconds;
  }
}
const rules={maxP95Ms:['p95Ms','max'],maxP99Ms:['p99Ms','max'],maxErrorRate:['errorRate','max'],
  maxDropRate:['dropRate','max'],minThroughputRps:['throughputRps','min']};
function validateLimits(limits) {
  if(!limits||typeof limits!=='object'||!Object.keys(limits).length) throw new TypeError('Política vacía');
  for(const [key,value] of Object.entries(limits)) {
    if(!Object.hasOwn(rules,key)) throw new TypeError('Regla desconocida');
    nonnegative(value,key);
    if(['maxErrorRate','maxDropRate'].includes(key)&&value>1) throw new TypeError('Proporción fuera de rango');
  }
}
function state(metrics,limits,minSamples) {
  if(!enoughSamples(metrics,minSamples)) return 'missingData';
  let unknown=false, failed=false;
  for(const [key,limit] of Object.entries(limits)) {
    const [metric,direction]=rules[key], value=metricValue(metrics,metric);
    if(value===null) { unknown=true;continue; }
    if(direction==='max'?value>limit:value<limit) failed=true;
  }
  return failed?'breached':unknown?'missingData':'met';
}
function boundary(windows,limits,policy) {
  if(limits===null) return {status:'notConfigured'};
  validateLimits(limits);
  let candidate=null, evidence=null, evaluated=false, incompleteData=false;
  const finishEvidence=()=>{
    if(evidence&&evidence.count<policy.consecutiveWindows) incompleteData=true;
    evidence=null;
  };
  for(const w of windows) {
    if(!w.stable) {finishEvidence();candidate=null;continue;}
    const result=state(w.metrics,limits,policy.minSamples);
    if(result==='missingData') {
      finishEvidence();incompleteData=true;candidate=null;continue;
    }
    evaluated=true;
    if(!evidence||evidence.end!==w.startSeconds||evidence.load!==w.load||evidence.result!==result) {
      finishEvidence();evidence={count:0,end:w.startSeconds,load:w.load,result};
    }
    evidence.count++;evidence.end=w.endSeconds;
    if(result!=='breached') {
      candidate=null;continue;
    }
    if(!candidate||candidate.end!==w.startSeconds||candidate.load!==w.load) {
      candidate={count:0,start:w.startSeconds,end:w.startSeconds,load:w.load};
    }
    candidate.count++;candidate.end=w.endSeconds;
    if(candidate.count>=policy.consecutiveWindows) return {status:'observed',load:w.load,loadUnit:w.loadUnit,
      windowStartSeconds:candidate.start,confirmedAtSeconds:w.endSeconds,incompleteData};
  }
  finishEvidence();
  incompleteData=incompleteData||!evaluated;
  return {status:incompleteData?'notVerifiable':'notObserved',incompleteData};
}
function degradationLimits(baseline,policy,minSamples) {
  const mapping={maxP95Ratio:['p95Ms','maxP95Ms'],maxP99Ratio:['p99Ms','maxP99Ms'],
    maxErrorRateIncrease:['errorRate','maxErrorRate'],minThroughputRatio:['throughputRps','minThroughputRps']};
  if(!Object.keys(policy).length) throw new TypeError('Degradación vacía');
  for(const [key,value] of Object.entries(policy)) {
    if(!Object.hasOwn(mapping,key)) throw new TypeError('Regla de degradación desconocida');
    nonnegative(value,key);
    if(key.startsWith('maxP')&&value<1) throw new TypeError('Ratio de latencia menor que uno');
    if(key==='maxErrorRateIncrease'&&value>1) throw new TypeError('Incremento de error no válido');
  }
  if(!enoughSamples(baseline,minSamples)) return null;
  const limits={};
  for(const [key,value] of Object.entries(policy)) {
    const [metric,rule]=mapping[key], base=metricValue(baseline,metric);
    if(base===null||(key!=='maxErrorRateIncrease'&&base===0)) return null;
    limits[rule]=key==='maxErrorRateIncrease'?Math.min(1,base+value):base*value;
  }
  return limits;
}
export function findCapacityPoints(windows,policy) {
  timeline(windows);
  count(policy.minSamples,'minSamples',1);count(policy.consecutiveWindows,'consecutiveWindows',1);
  if(!['create','map'].includes(policy.operation)) throw new TypeError('Operación ausente');
  const unit=windows[0]?.loadUnit;
  for(const w of windows) {
    nonnegative(w.load,'load');
    if(typeof w.stable!=='boolean') throw new TypeError('stable debe ser booleano');
    if(w.operation!==policy.operation||!['vus','iterations/s'].includes(w.loadUnit)||w.loadUnit!==unit) {
      throw new TypeError('Operaciones/unidades de carga mezcladas');
    }
  }
  const limits=policy.degradation?degradationLimits(policy.baseline,policy.degradation,policy.minSamples):null;
  return {degradation:policy.degradation&&limits===null?{status:'missingBaseline'}:boundary(windows,limits,policy),
    slo:boundary(windows,policy.slo??null,policy)};
}
function recoveryBaselineValid(baseline,policy) {
  return ['create','map'].every(op=>{
    const m=baseline?.[op];
    return enoughSamples(m,policy.minSamples)&&metricValue(m,policy.latencyMetric)>0
      &&metricValue(m,'throughputRps')>0&&metricValue(m,'errorRate')!==null;
  });
}
function httpRecovered(window,policy) {
  return window.baselineLoad===true&&['create','map'].every(op=>{
    const m=window.operations?.[op], base=policy.baseline[op];
    return enoughSamples(m,policy.minSamples)&&metricValue(m,policy.latencyMetric)!==null
      &&m[policy.latencyMetric]<=base[policy.latencyMetric]*policy.maxLatencyRatio
      &&metricValue(m,'errorRate')!==null&&m.errorRate<=Math.min(1,base.errorRate+policy.maxErrorRateIncrease)
      &&metricValue(m,'throughputRps')!==null&&Math.abs(m.throughputRps-base.throughputRps)<=base.throughputRps*policy.throughputRelativeTolerance;
  });
}
export function findRecovery(windows,policy) {
  if(!policy) return {http:{status:'notConfigured'},full:{status:'notConfigured'}};
  timeline(windows);
  count(policy.minSamples,'minSamples',1);count(policy.consecutiveWindows,'consecutiveWindows',1);
  for(const key of ['peakEndSeconds','rampDownEndSeconds','observationEndSeconds','maxLatencyRatio',
    'maxErrorRateIncrease','throughputRelativeTolerance']) nonnegative(policy[key],key);
  if(policy.peakEndSeconds>policy.rampDownEndSeconds||policy.rampDownEndSeconds>policy.observationEndSeconds
    ||policy.maxLatencyRatio<1||policy.maxErrorRateIncrease>1||policy.throughputRelativeTolerance>=1
    ||!['p50Ms','p95Ms','p99Ms'].includes(policy.latencyMetric)) throw new TypeError('Política de recuperación inválida');
  if(!recoveryBaselineValid(policy.baseline,policy)) return {http:{status:'missingBaseline'},full:{status:'missingBaseline'}};
  const confirmed={}, sequences={http:null,full:null};let missingAsync=!windows.length, previous=null;
  let incompleteData=!windows.length, sawEligible=false;
  for(const w of windows) {
    if(w.endSeconds>policy.observationEndSeconds) throw new TypeError('Ventana fuera de observación');
    if(previous!==null&&previous!==w.startSeconds) {
      sequences.http=sequences.full=null;incompleteData=true;missingAsync=true;
    }
    previous=w.endSeconds;
    const eligible=w.phase==='recovery'&&w.startSeconds>=policy.rampDownEndSeconds;
    if(eligible&&!sawEligible) {
      if(w.startSeconds!==policy.rampDownEndSeconds) incompleteData=true;
      sawEligible=true;
    }
    if(eligible&&['create','map'].some(op=>!enoughSamples(w.operations?.[op],policy.minSamples)
      ||[policy.latencyMetric,'errorRate','throughputRps'].some(key=>metricValue(w.operations?.[op],key)===null))) {
      incompleteData=true;
    }
    if(eligible&&!['baseline','elevated'].includes(w.asyncState)) missingAsync=true;
    const http=eligible&&httpRecovered(w,policy), full=http&&w.asyncState==='baseline';
    for(const [key,good] of Object.entries({http,full})) {
      if(!good) {sequences[key]=null;continue;}
      sequences[key]??={count:0,start:w.startSeconds};
      sequences[key].count++;
      if(!confirmed[key]&&sequences[key].count>=policy.consecutiveWindows) {
        confirmed[key]={status:'observed',windowStartSeconds:sequences[key].start,confirmedAtSeconds:w.endSeconds,
          fromPeakEndSeconds:w.endSeconds-policy.peakEndSeconds,
          fromRampDownEndSeconds:w.endSeconds-policy.rampDownEndSeconds};
      }
    }
  }
  if(previous!==policy.observationEndSeconds||!sawEligible) incompleteData=true;
  return {http:confirmed.http?{...confirmed.http,incompleteData}:{status:incompleteData?'notVerifiable':'notObserved',incompleteData,censoredAtSeconds:policy.observationEndSeconds},
    full:confirmed.full??{status:missingAsync||incompleteData?'notVerifiable':'notObserved',censoredAtSeconds:policy.observationEndSeconds}};
}
const matching=['appSha','snapshotId','hardwareId','kitVersion','writeProfileId','mapQueryId',
  'timelineId','measurementId','operation','phase','repetition'];
export function compareControl(control,mixed) {
  const present=(context,key)=>key==='repetition'?Number.isSafeInteger(context?.[key])&&context[key]>=1
    :typeof context?.[key]==='string'&&context[key].trim().length>0;
  const mismatch=matching.filter(key=>!present(control?.context,key)||!present(mixed?.context,key)
    ||control.context[key]!==mixed.context[key]);
  if(!['create','map'].includes(control?.context?.operation)) mismatch.push('operation');
  if(control?.variant!=='create-control'||mixed?.variant!=='mixed') mismatch.push('variant');
  if(mismatch.length) return {status:'notComparable',mismatches:mismatch};
  const deltas={};
  for(const key of ['p50Ms','p95Ms','p99Ms','throughputRps','errorRate','droppedIterations','dropRate']) {
    const a=metricValue(control.metrics,key),b=metricValue(mixed.metrics,key);
    if(a===null||b===null) deltas[key]={absolute:null,relative:null};
    else deltas[key]={absolute:b-a,relative:a===0?null:(b-a)/a};
  }
  return {status:'comparable',operation:control.context.operation,phase:control.context.phase,deltas};
}
