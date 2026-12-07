import test from 'node:test';
import assert from 'node:assert/strict';
import { summarizeWindow,summarizeRepetitions,findCapacityPoints,findRecovery,compareControl } from './analysis.mjs';

// Todas las cifras son fixtures sintéticas: no SLO ni resultados reales.
const metric=(overrides={})=>({samples:100,p50Ms:5,p95Ms:10,p99Ms:12,throughputRps:10,
 errorRate:0,droppedIterations:0,dropRate:0,...overrides});
const cap=(start,load,metrics=metric(),extra={})=>({operation:'create',loadUnit:'vus',load,
 stable:true,startSeconds:start,endSeconds:start+10,metrics,...extra});
const capPolicy={operation:'create',minSamples:10,consecutiveWindows:2,baseline:metric(),
 degradation:{maxP95Ratio:1.5},slo:{maxP95Ms:30}};
const recoveryPolicy={peakEndSeconds:10,rampDownEndSeconds:20,observationEndSeconds:60,
 minSamples:10,consecutiveWindows:2,latencyMetric:'p95Ms',maxLatencyRatio:1.2,
 maxErrorRateIncrease:0.01,throughputRelativeTolerance:0.1,
 baseline:{create:metric(),map:metric()}};
const recovery=(start,extra={})=>({startSeconds:start,endSeconds:start+10,phase:'recovery',
 baselineLoad:true,operations:{create:metric(),map:metric()},asyncState:'baseline',...extra});

test('raw samples use type-7 quantiles and explicit rate denominators without mutation',()=>{
 const latenciesMs=[100,0,20,10];const before=[...latenciesMs];
 const r=summarizeWindow({durationSeconds:2,latenciesMs,failedRequests:1,droppedIterations:2,
  scheduledIterations:8,startedIterations:6});
 assert.equal(r.p50Ms,15);assert.equal(r.p95Ms,87.99999999999997);
 assert.ok(Math.abs(r.p99Ms-97.6)<1e-9);
 assert.equal(r.throughputRps,2);assert.equal(r.errorRate,0.25);
 assert.equal(r.dropRate,0.25);assert.equal(r.offeredRps,4);
 assert.deepEqual(latenciesMs,before);
});
test('empty samples and absent arrival denominator are null, not zero performance',()=>{
 const r=summarizeWindow({durationSeconds:10,latenciesMs:[],failedRequests:0,droppedIterations:2});
 assert.equal(r.p95Ms,null);assert.equal(r.errorRate,null);assert.equal(r.dropRate,null);
 assert.equal(r.throughputRps,0);assert.equal(r.droppedIterations,2);
 const single=summarizeWindow({durationSeconds:1,latenciesMs:[0],failedRequests:0,droppedIterations:0});
 assert.equal(single.p99Ms,0);assert.equal(single.errorRate,0);
});
test('invalid samples/counts/duration are rejected',()=>{
 for(const fields of [{durationSeconds:0},{latenciesMs:[NaN]},{latenciesMs:[-1]},
  {failedRequests:2},{droppedIterations:-1},{scheduledIterations:0,droppedIterations:1}]) {
  assert.throws(()=>summarizeWindow({durationSeconds:1,latenciesMs:[1],failedRequests:0,droppedIterations:0,...fields}));
 }
});
test('replicate variability preserves every statistic and never manufactures a pooled p95',()=>{
 assert.deepEqual(summarizeRepetitions([9,1,5]),{status:'complete',values:[9,1,5],median:5,min:1,max:9,range:8});
 assert.equal(summarizeRepetitions([1,2]).status,'insufficientRepetitions');
 assert.equal(summarizeRepetitions([1,null,3]).status,'missingData');
 assert.equal(summarizeRepetitions([1,null,3]).median,null);
});
test('capacity distinguishes degradation from SLO and confirms same-level sustained windows',()=>{
 const r=findCapacityPoints([cap(0,1),cap(10,2,metric({p95Ms:20})),cap(20,2,metric({p95Ms:20})),
  cap(30,3,metric({p95Ms:40})),cap(40,3,metric({p95Ms:40}))],capPolicy);
 assert.equal(r.degradation.load,2);assert.equal(r.degradation.confirmedAtSeconds,30);
 assert.equal(r.slo.load,3);assert.equal(r.slo.confirmedAtSeconds,50);
});
test('ramps, gaps, changing levels, missing data and small samples reset capacity confirmation',()=>{
 for(const middle of [cap(10,2,metric(),{stable:false}),cap(10,2,null),
  cap(10,2,metric({samples:1})),cap(10,3,metric({p95Ms:20}))]) {
  const r=findCapacityPoints([cap(0,2,metric({p95Ms:20})),middle,cap(20,2,metric({p95Ms:20}))],capPolicy);
  assert.equal(r.degradation.status,'notVerifiable');
 }
 assert.equal(findCapacityPoints([cap(0,2,metric({p95Ms:20})),cap(20,2,metric({p95Ms:20}))],capPolicy)
  .degradation.status,'notVerifiable');
});
test('no policy or baseline is not a passed SLO or a degradation point',()=>{
 const r=findCapacityPoints([cap(0,2)],{...capPolicy,slo:null,degradation:null});
 assert.equal(r.slo.status,'notConfigured');assert.equal(r.degradation.status,'notConfigured');
 assert.equal(findCapacityPoints([cap(0,2)],{...capPolicy,baseline:null}).degradation.status,'missingBaseline');
 assert.throws(()=>findCapacityPoints([cap(0,2,{})],{...capPolicy,slo:{typo:1}}));
 assert.throws(()=>findCapacityPoints([cap(0,2),cap(5,2)],capPolicy));
});
test('regression: ramps alone are insufficient evidence, not an evaluated capacity',()=>{
 const r=findCapacityPoints([cap(0,1,metric({samples:0}),{stable:false,operation:'map'})],
  {...capPolicy,operation:'map',minSamples:1});
 assert.deepEqual(r.slo,{status:'notVerifiable',incompleteData:true});
});
test('regression: fewer than K contiguous windows cannot establish a negative result',()=>{
 for(const windows of [[cap(0,1)],[cap(0,1,metric({p95Ms:40}))],
  [cap(0,1),cap(20,1)],[cap(0,1),cap(10,2)]]) {
  assert.deepEqual(findCapacityPoints(windows,capPolicy).slo,{status:'notVerifiable',incompleteData:true});
 }
 assert.deepEqual(findCapacityPoints([cap(0,1),cap(10,1)],capPolicy).slo,
  {status:'notObserved',incompleteData:false});
});
test('capacity null metrics never count as met and equality does not breach a maximum',()=>{
 const r=findCapacityPoints([cap(0,2,metric({p95Ms:null})),cap(10,2,metric({p95Ms:30}))],capPolicy);
 assert.equal(r.slo.status,'notVerifiable');assert.equal(r.slo.incompleteData,true);
});
test('recovery needs both operations and K contiguous windows and reports confirmation times',()=>{
 const r=findRecovery([recovery(20),recovery(30)],recoveryPolicy);
 assert.equal(r.http.status,'observed');assert.equal(r.full.status,'observed');
 assert.equal(r.http.windowStartSeconds,20);assert.equal(r.http.confirmedAtSeconds,40);
 assert.equal(r.http.fromPeakEndSeconds,30);assert.equal(r.http.fromRampDownEndSeconds,20);
});
test('internal recovery cannot be inferred from good HTTP with absent/elevated async metrics',()=>{
 const missing=findRecovery([recovery(20,{asyncState:null}),recovery(30,{asyncState:null})],recoveryPolicy);
 assert.equal(missing.http.status,'observed');assert.equal(missing.full.status,'notVerifiable');
 const lag=findRecovery([recovery(20,{asyncState:'elevated'}),recovery(30,{asyncState:'elevated'})],
  {...recoveryPolicy,observationEndSeconds:40});
 assert.equal(lag.http.status,'observed');assert.equal(lag.full.status,'notObserved');
});
test('censor recovery, never use just one operation or bridge a gap',()=>{
 for(const windows of [
  [recovery(20,{operations:{create:metric(),map:metric({p95Ms:30})}}),recovery(30)],
  [recovery(20),recovery(40)],
  [recovery(20,{baselineLoad:false}),recovery(30)],
  [recovery(20,{operations:{create:metric(),map:null}}),recovery(30)],
 ]) {
  const r=findRecovery(windows,recoveryPolicy);
  assert.equal(r.http.status,'notVerifiable');assert.equal(r.http.censoredAtSeconds,60);
 }
 assert.equal(findRecovery([],null).http.status,'notConfigured');
});
test('zero/missing baseline is not enough to declare recovery',()=>{
 const r=findRecovery([recovery(20),recovery(30)],{...recoveryPolicy,baseline:{create:metric(),map:metric({throughputRps:0})}});
 assert.equal(r.http.status,'missingBaseline');
});
const context={appSha:'fixture-sha',snapshotId:'fixture-db',hardwareId:'fixture-host',kitVersion:'fixture-v0',
 writeProfileId:'fixture-writes',mapQueryId:'fixture-map',timelineId:'fixture-phases',measurementId:'fixture-convention',operation:'create',phase:'spike',repetition:1};
test('control/mixed compare same context, preserve zero-relative as null',()=>{
 const a={variant:'create-control',context,metrics:metric()};
 const b={variant:'mixed',context:{...context},metrics:metric({p95Ms:20,errorRate:0.1})};
 const r=compareControl(a,b);
 assert.equal(r.status,'comparable');assert.equal(r.deltas.p95Ms.absolute,10);
 assert.equal(r.deltas.p95Ms.relative,1);assert.equal(r.deltas.errorRate.relative,null);
 assert.equal(compareControl(a,{...b,context:{...context,snapshotId:'different'}}).status,'notComparable');
 assert.equal(compareControl(a,{...b,context:{...context,hardwareId:null}}).status,'notComparable');
 assert.equal(compareControl(a,{...b,context:{...context,hardwareId:''}}).status,'notComparable');
});

test('missing rates stay unknown; invalid normalized proportions cannot confirm a result',()=>{
 const raw=summarizeWindow({durationSeconds:1,latenciesMs:[1],droppedIterations:null});
 assert.equal(raw.errorRate,null);assert.equal(raw.dropRate,null);
 const r=findCapacityPoints([cap(0,2,metric({errorRate:2})),cap(10,2,metric({errorRate:2}))],
  {...capPolicy,slo:{maxErrorRate:0.1}});
 assert.equal(r.slo.status,'notVerifiable');assert.equal(r.slo.incompleteData,true);
 assert.throws(()=>findCapacityPoints([cap(0,2,metric(),{stable:'false'})],capPolicy));
});
test('recovery marks absent evidence, and late complete recovery is distinct from earlier HTTP',()=>{
 const absent=findRecovery([],recoveryPolicy);
 assert.equal(absent.http.incompleteData,true);assert.equal(absent.full.status,'notVerifiable');
 const r=findRecovery([recovery(20,{asyncState:'elevated'}),recovery(30,{asyncState:'elevated'}),
  recovery(40),recovery(50)],recoveryPolicy);
 assert.equal(r.http.confirmedAtSeconds,40);assert.equal(r.full.confirmedAtSeconds,60);
});
test('regression: absent evidence is not verifiable while complete non-recovery is not observed',()=>{
 assert.equal(findCapacityPoints([],capPolicy).slo.status,'notVerifiable');
 const absent=findRecovery([],recoveryPolicy);
 assert.equal(absent.http.status,'notVerifiable');
 const incomplete=findRecovery([recovery(20,{operations:{create:metric(),map:null}})],recoveryPolicy);
 assert.equal(incomplete.http.status,'notVerifiable');
 assert.equal(incomplete.full.status,'notVerifiable');
 const noRecovery=[20,30,40,50].map(start=>recovery(start,{phase:'warmup'}));
 assert.equal(findRecovery(noRecovery,recoveryPolicy).http.status,'notVerifiable');
 const late=[30,40,50].map(start=>recovery(start,{
  operations:{create:metric(),map:metric({p95Ms:30})}}));
 assert.equal(findRecovery(late,recoveryPolicy).http.status,'notVerifiable');
 const windows=[20,30,40,50].map(start=>recovery(start,{
  operations:{create:metric(),map:metric({p95Ms:30})},asyncState:'elevated'}));
 const complete=findRecovery(windows,recoveryPolicy);
 assert.equal(complete.http.status,'notObserved');
 assert.equal(complete.http.incompleteData,false);
 assert.equal(complete.full.status,'notObserved');
});
