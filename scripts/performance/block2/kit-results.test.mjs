import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { normalizeKitWindows, normalizeKitRun, evaluateCapacityLevels } from './kit-results.mjs';

const metric = (name, values, thresholds = { check: { ok: true } }) => [name, { values, thresholds }];
function fixture(repetition = 1, overrides = {}) {
  const operation = 'incident_map';
  return {
    operation, measureSeconds: 30,
    meta: {
      schema: 1, kitVersion: '1.0-fixture', sloVersion: 'fixture-not-a-production-SLO',
      runId: `fixture-r${repetition}`, experiment: 'exp2-capacity', condition: 'fixture', repetition,
      startedAt: '2026-01-01T00:00:00Z', endedAt: '2026-01-01T00:01:00Z',
      git: { sha: 'a'.repeat(40), dirty: false },
      dataset: { fingerprint: 'b'.repeat(64), verifiedAt: '2025-12-01T00:00:00Z' },
      machine: { id: 'fixture-machine', cpus: 4, memoryBytes: 1024 },
      versions: { k6: 'fixture', java: 'fixture', postgres: 'fixture' },
      containers: { backend: { cpus: 2 } }, backend: { profiles: 'dev,perf' },
      parameters: { accounts: 'volume', operations: [operation], profile: 'fixture',
        measure: '30s',
        capacity: { load: 10, loadUnit: 'vus', singleLevel: true } },
    },
    summary: { metrics: Object.fromEntries([
      metric(`http_req_duration{operation:${operation},phase:measure}`, { med: 2, 'p(95)': 5, 'p(99)': 9, count: 300 },
        { 'fixture-p50': { ok: true }, 'fixture-p95': { ok: true }, 'fixture-p99': { ok: true } }),
      metric(`http_req_failed{operation:${operation},phase:measure}`, { rate: 0 }),
      metric(`checks{operation:${operation},phase:measure}`, { passes: 300, fails: 0, rate: 1 }),
    ]) }, ...overrides,
  };
}
const window = (extra = {}) => ({ operation: 'incident_map', phase: 'measure', load: 10, loadUnit: 'vus',
  stable: true, startMs: 10000, endMs: 20000, verifiable: true,
  metrics: { samples: 100, p50Ms: 2, p95Ms: 5, p99Ms: 9, throughputRps: 10, errorRate: 0, droppedIterations: 3, dropRate: .03 },
  ...extra });

test('regression: scenario separates overlapping levels and complete=false never certifies a window', () => {
  const rows = normalizeKitWindows([window({ scenario: 'a', complete: true }),
    window({ scenario: 'b', load: 20, complete: false })]);
  assert.deepEqual(rows.map(w => w.scenario), ['a', 'b']);
  assert.equal(rows[1].complete, false);
  assert.equal(rows[1].verifiable, false);
  assert.throws(() => normalizeKitWindows([window({ scenario: 'a' }), window({ scenario: 'a' })]), /overlap/);
});

test('scenario summaries prove each declared level, use its duration and retain drops', () => {
  const f = fixture();
  f.scenario = 'capacity_1_measure';
  delete f.measureSeconds;
  f.meta.parameters.capacity = { levels: [{ scenario: f.scenario, load: 20, loadUnit: 'vus', measureSeconds: 60 }] };
  f.summary.metrics = Object.fromEntries(Object.entries(f.summary.metrics).map(([k, v]) =>
    [k.slice(0, -1) + `,scenario:${f.scenario}}`, v]));
  f.summary.metrics[`dropped_iterations{scenario:${f.scenario}}`] = { values: { count: 7 } };
  f.summary.metrics[`iterations{scenario:${f.scenario}}`] = { values: { count: 300 } };
  const row = normalizeKitRun(f);
  assert.equal(row.scenario, f.scenario);
  assert.equal(row.load, 20);
  assert.equal(row.metrics.throughputRps, 5);
  assert.equal(row.metrics.droppedIterations, 7);
  assert.equal(row.metrics.dropRate, 7 / 307);
  assert.equal(row.sloStatus, 'met');
  assert.throws(() => normalizeKitRun({ ...f, scenario: 'unknown' }), /Scenario absent/);
});

test('regression: fixed-arrival levels vary only offered load while retaining comparable resources', () => {
  const levels = [10, 20].map(load => ({ load, loadUnit: 'iterations/s', runs: [1, 2, 3].map(n => {
    const f = fixture(n);
    f.meta.parameters.profile = { model: 'constant-arrival-rate', rate: load, maxVUs: 5, durationSeconds: 30 };
    f.meta.parameters.capacity = { singleLevel: true, load, loadUnit: 'iterations/s' };
    return normalizeKitRun(f);
  }) }));
  assert.equal(evaluateCapacityLevels(levels).status, 'complete');
  const changed = fixture(1);
  changed.meta.parameters.profile = { model: 'constant-arrival-rate', rate: 10, maxVUs: 6, durationSeconds: 30 };
  assert.notEqual(normalizeKitRun(changed).campaignId, levels[0].runs[0].campaignId);
});

test('fixture produced by the real #338 exporter integrates without percentile recalculation', () => {
  const fixture = JSON.parse(readFileSync(new URL('./fixtures/kit-338-windows.json', import.meta.url), 'utf8'));
  assert.match(fixture.notice, /SYNTHETIC/);
  const normalized = normalizeKitWindows(fixture.windows);
  assert.equal(normalized[0].verifiable, true);
  assert.equal(normalized[0].metrics.p95Ms, fixture.windows[0].metrics.p95Ms);
  assert.equal(normalized[0].metrics.samples, 100);
  assert.equal(normalized[1].verifiable, false);
  assert.equal(normalized[1].metrics.p95Ms, null);
});

test('real kit names become internal names without recalculating percentiles or mutating input', () => {
  const input = [window(), window({ operation: 'create_incident', loadUnit: 'iterations/s' })];
  const original = JSON.stringify(input);
  const result = normalizeKitWindows(input);
  assert.deepEqual(result.map(w => w.operation), ['create', 'map']);
  assert.equal(result[1].metrics.p95Ms, 5);
  assert.equal(result[1].metrics.droppedIterations, 3);
  assert.equal(result[1].startSeconds, 0);
  assert.equal(result[1].endSeconds, 10);
  assert.equal(JSON.stringify(input), original);
});

test('partial, insufficient and explicitly unverifiable windows cannot certify SLO', () => {
  for (const extra of [{ endMs: 15000 }, { verifiable: false }, { metrics: { ...window().metrics, samples: 99 } }]) {
    const [result] = normalizeKitWindows([window(extra)]);
    assert.equal(result.verifiable, false);
    assert.equal(result.metrics.p95Ms, null);
    assert.equal(result.reportedMetrics.p95Ms, 5);
    assert.equal(result.metrics.droppedIterations, 3);
  }
});

test('missing drops stay unknown; unsupported phases/operations are not silently relabelled', () => {
  const [result] = normalizeKitWindows([window({ metrics: { ...window().metrics, droppedIterations: undefined } })]);
  assert.equal(result.metrics.droppedIterations, null);
  assert.throws(() => normalizeKitWindows([window({ operation: 'staff_inbox' })]), /operation/);
  assert.throws(() => normalizeKitWindows([window({ load: null })]), /load/);
  assert.throws(() => normalizeKitWindows([window({ loadUnit: 'requests' })]), /unit/);
  assert.equal(normalizeKitWindows([window({ phase: 'warmup' })])[0].stable, false);
});

test('overlapping windows and invalid metrics are rejected rather than sorted into a result', () => {
  assert.throws(() => normalizeKitWindows([window(), window({ startMs: 15000, endMs: 25000 })]), /overlap/);
  assert.throws(() => normalizeKitWindows([window({ metrics: { ...window().metrics, errorRate: 2 } })]), /metric/);
});

test('official run uses summary.json percentiles and separates HTTP from functional failures', () => {
  const run = normalizeKitRun(fixture());
  assert.equal(run.operation, 'map');
  assert.equal(run.metrics.p50Ms, 2);
  assert.equal(run.metrics.p95Ms, 5);
  assert.equal(run.metrics.p99Ms, 9);
  assert.equal(run.metrics.throughputRps, 10);
  assert.equal(run.metrics.errorRate, 0);
  assert.equal(run.metrics.functionalFailures, 0);
  assert.equal(run.metrics.droppedIterations, null);
  assert.equal(run.sloStatus, 'met');
  assert.equal(run.officialMeasurement, false);
});

test('absent error/checks/threshold evidence is not a zero or an SLO success', () => {
  for (const key of ['http_req_failed', 'checks', 'http_req_duration']) {
    const input = fixture();
    delete input.summary.metrics[`${key}{operation:incident_map,phase:measure}`];
    const result = normalizeKitRun(input);
    assert.equal(result.sloStatus, 'notVerifiable');
    if (key === 'http_req_failed') assert.equal(result.metrics.errorRate, null);
    if (key === 'checks') assert.equal(result.metrics.functionalFailures, null);
  }
  const input = fixture();
  input.summary.metrics['checks{operation:incident_map,phase:measure}'].thresholds = {};
  assert.equal(normalizeKitRun(input).sloStatus, 'notVerifiable');
});

test('functional failure is retained even when kit thresholds accept it in capacity', () => {
  const input = fixture();
  input.summary.metrics['checks{operation:incident_map,phase:measure}'].values.fails = 1;
  const result = normalizeKitRun(input);
  assert.equal(result.metrics.errorRate, 0);
  assert.equal(result.metrics.functionalFailures, 1);
  assert.equal(result.sloStatus, 'met');
});

test('no duration means no throughput; an unfinished/unverified run is rejected', () => {
  const missing = fixture(1, { measureSeconds: undefined }); delete missing.meta.parameters.measure;
  assert.equal(normalizeKitRun(missing).metrics.throughputRps, null);
  for (const mutate of [m => m.endedAt = null, m => m.dataset.verifiedAt = null,
    m => m.git.dirty = true, m => m.parameters.accounts = null, m => m.machine.id = null]) {
    const input = fixture(); mutate(input.meta);
    assert.throws(() => normalizeKitRun(input), /meta/);
  }
});

test('throughput duration comes from the manifest, not an arbitrary CLI denominator', () => {
  assert.throws(() => normalizeKitRun(fixture(1, { measureSeconds: 1 })), /duration.*meta/i);
  assert.equal(normalizeKitRun(fixture(1, { measureSeconds: undefined })).metrics.throughputRps, 10);
  const missing = fixture(); delete missing.meta.parameters.measure;
  assert.equal(normalizeKitRun(missing).metrics.throughputRps, null);
});

test('capacity needs three unique comparable repetitions and uses official threshold verdicts', () => {
  const runs = [1, 2, 3].map(n => normalizeKitRun(fixture(n)));
  const result = evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs }]);
  assert.equal(result.status, 'complete');
  assert.equal(result.observedCapacityLoad, 10);
  assert.equal(result.levels[0].variability.p95Ms.median, 5);
  assert.equal(evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs: runs.slice(0, 2) }]).status, 'notVerifiable');
  assert.equal(evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs: [runs[0], runs[0], runs[0]] }]).status, 'notVerifiable');
  assert.equal(evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs: [...runs, normalizeKitRun(fixture(4))] }]).status, 'complete');
});

test('different provenance is not combined, including dataset, SHA, accounts, SLO and machine', () => {
  for (const mutate of [m => m.git.sha = 'c'.repeat(40), m => m.dataset.fingerprint = 'c'.repeat(64),
    m => m.parameters.accounts = 'dev', m => m.sloVersion = 'other', m => m.machine.id = 'other',
    m => m.parameters.profile = 'other', m => m.versions.k6 = 'other']) {
    const bad = fixture(3); mutate(bad.meta);
    const runs = [normalizeKitRun(fixture(1)), normalizeKitRun(fixture(2)), normalizeKitRun(bad)];
    const result = evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs }]);
    assert.equal(result.status, 'notVerifiable');
    assert.equal(result.observedCapacityLoad, null);
  }
});

test('missing evidence never becomes a capacity point and no result is an official campaign', () => {
  const bad = fixture(3);
  bad.summary.metrics['http_req_duration{operation:incident_map,phase:measure}'].thresholds['fixture-p95'].ok = false;
  const runs = [normalizeKitRun(fixture(1)), normalizeKitRun(fixture(2)), normalizeKitRun(bad)];
  const result = evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs }]);
  assert.equal(result.observedCapacityLoad, null);
  assert.equal(result.firstObservedBreachLoad, 10);
  assert.equal(result.officialMeasurement, false);
});

test('a summary spanning several loads cannot certify any individual load', () => {
  const input = fixture(); delete input.meta.parameters.capacity;
  const run = normalizeKitRun(input);
  const result = evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs: [run, run, run] }]);
  assert.equal(result.status, 'notVerifiable');
  assert.ok(result.levels[0].reasons.includes('unprovenLoad'));
});

test('different campaigns cannot be ranked as one capacity curve', () => {
  const runsAt = (load, sha = 'a'.repeat(40)) => [1, 2, 3].map(n => {
    const input = fixture(n); input.meta.git.sha = sha; input.meta.parameters.capacity.load = load;
    return normalizeKitRun(input);
  });
  const good = evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs: runsAt(10) },
    { load: 20, loadUnit: 'vus', runs: runsAt(20) }]);
  assert.equal(good.observedCapacityLoad, 20);
  const bad = evaluateCapacityLevels([{ load: 10, loadUnit: 'vus', runs: runsAt(10) },
    { load: 20, loadUnit: 'vus', runs: runsAt(20, 'c'.repeat(40)) }]);
  assert.equal(bad.status, 'notVerifiable');
  assert.equal(bad.observedCapacityLoad, null);
});
