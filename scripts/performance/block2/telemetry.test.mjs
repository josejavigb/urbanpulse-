import test from 'node:test';
import assert from 'node:assert/strict';
import { alignObservability } from './telemetry.mjs';
const windows=[{startMs:0,endMs:1000},{startMs:1000,endMs:2000}];
const point=(atMs,value,extra={})=>({seriesId:'fixture-cpu',metric:'fixture.cpu',unit:'percent',kind:'gauge',
 source:'observability',atMs,value,...extra});
test('server points align to half-open UTC windows, holes remain missing',()=>{
 const result=alignObservability(windows,[point(0,10),point(1000,20)]);
 assert.equal(result[0].series[0].samples,1);assert.equal(result[1].series[0].min,20);
 assert.equal(result[0].series[0].source,'observability');
 const empty=alignObservability(windows,[point(1000,20)])[0].series[0];
 assert.equal(empty.samples,0);assert.equal(empty.min,null);
});
test('counters preserve coverage and invalidate resets instead of inventing rates',()=>{
 const counter=(t,v)=>point(t,v,{seriesId:'fixture-count',metric:'fixture.events',kind:'counter',unit:'events'});
 const a=alignObservability([{startMs:0,endMs:2000}],[counter(0,10),counter(1000,14)])[0].series[0];
 assert.equal(a.delta,4);assert.equal(a.ratePerSecond,4);assert.equal(a.coverageSeconds,1);
 const b=alignObservability([{startMs:0,endMs:2000}],[counter(0,10),counter(1000,2)])[0].series[0];
 assert.equal(b.resetDetected,true);assert.equal(b.delta,null);assert.equal(b.ratePerSecond,null);
});
test('different instances stay separate; inconsistent units, duplicate times and k6 source are rejected',()=>{
 assert.equal(alignObservability(windows,[point(0,10),point(0,20,{seriesId:'fixture-other-instance'})])[0].series.length,2);
 assert.throws(()=>alignObservability(windows,[point(0,10),point(1,1,{unit:'cores'})]));
 assert.throws(()=>alignObservability(windows,[point(0,10),point(0,20)]));
 assert.throws(()=>alignObservability(windows,[point(0,10,{source:'k6'})]));
 assert.throws(()=>alignObservability(windows,[point(0,NaN)]));
});
test('counter reset across a window boundary is retained in the receiving window',()=>{
 const points=[point(900,10,{kind:'counter'}),point(1100,2,{kind:'counter'}),point(1500,4,{kind:'counter'})];
 const r=alignObservability(windows,points);
 assert.equal(r[1].series[0].resetDetected,true);
 assert.equal(r[1].series[0].ratePerSecond,null);
});
