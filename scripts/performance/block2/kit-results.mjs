// Integración de los JSON reales del kit (#338). No ejecuta k6, HTTP, autenticación ni restauración.
import { createHash } from 'node:crypto';
import { summarizeRepetitions } from './analysis.mjs';

export const KIT_OPERATIONS = Object.freeze({ create: 'create_incident', map: 'incident_map' });
const internal = operation => {
  const found = Object.keys(KIT_OPERATIONS).find(k => KIT_OPERATIONS[k] === operation);
  if (!found) throw new TypeError('Unsupported kit operation');
  return found;
};
const finite = n => typeof n === 'number' && Number.isFinite(n) && n >= 0;
const integer = n => Number.isSafeInteger(n) && n >= 0;
const present = s => typeof s === 'string' && s.length > 0;
const clone = x => structuredClone(x);
const instant = x => typeof x === 'string' && /(?:Z|[+-]\d\d:\d\d)$/.test(x) && Number.isFinite(Date.parse(x));
function canonical(x) {
  if (Array.isArray(x)) return x.map(canonical);
  if (x && typeof x === 'object') return Object.fromEntries(Object.keys(x).sort().map(k => [k, canonical(x[k])]));
  return x;
}
const fingerprint = x => createHash('sha256').update(JSON.stringify(canonical(x))).digest('hex');
const units = new Set(['vus', 'iterations/s']);
const latency = ['p50Ms', 'p95Ms', 'p99Ms'];
const optionalMetrics = [...latency, 'throughputRps', 'errorRate', 'droppedIterations', 'dropRate'];

/** Conserva los valores del exportador; los intervalos parciales no acreditan ventanas completas de 10 s. */
export function normalizeKitWindows(windows, { minSamples = 100 } = {}) {
  if (!Array.isArray(windows) || !integer(minSamples) || minSamples < 100) throw new TypeError('Invalid windows policy');
  const origin = windows.length ? windows.reduce((min, w) => Math.min(min, w.startMs), Infinity) : 0;
  const normalized = windows.map(w => {
    const operation = internal(w.operation);
    if (!finite(w.load)) throw new TypeError('Invalid load');
    if (!units.has(w.loadUnit)) throw new TypeError('Invalid load unit');
    if (!integer(w.startMs) || !integer(w.endMs) || w.endMs <= w.startMs
      || typeof w.stable !== 'boolean' || typeof w.verifiable !== 'boolean' || !present(w.phase)) {
      throw new TypeError('Invalid kit window');
    }
    if (!integer(w.metrics?.samples)) throw new TypeError('Invalid sample count');
    const metrics = { samples: w.metrics.samples };
    for (const key of optionalMetrics) {
      const value = w.metrics[key] ?? null;
      if (value !== null && (!finite(value) || (['errorRate', 'dropRate'].includes(key) && value > 1)
        || (key === 'droppedIterations' && !integer(value)))) throw new TypeError('Invalid metric');
      metrics[key] = value;
    }
    const reasons = [];
    if (w.scenario != null && !present(w.scenario)) throw new TypeError('Invalid scenario');
    if (w.complete !== undefined && typeof w.complete !== 'boolean') throw new TypeError('Invalid completeness');
    if (!w.verifiable || metrics.samples < minSamples) reasons.push('insufficientSamples');
    if (w.complete === false || w.endMs - w.startMs !== 10000) reasons.push('partialWindow');
    if ([...latency, 'throughputRps', 'errorRate'].some(k => metrics[k] === null)) reasons.push('missingMetrics');
    const reportedMetrics = clone(metrics);
    if (reasons.length) {
      for (const key of [...latency, 'throughputRps', 'errorRate', 'dropRate']) metrics[key] = null;
    }
    return { operation, officialOperation: w.operation, scenario: w.scenario ?? null,
      complete: w.complete ?? w.endMs - w.startMs === 10000, phase: w.phase, load: w.load, loadUnit: w.loadUnit,
      stable: w.phase === 'measure' && w.stable, startMs: w.startMs, endMs: w.endMs,
      startSeconds: (w.startMs - origin) / 1000, endSeconds: (w.endMs - origin) / 1000,
      verifiable: reasons.length === 0, reasons, metrics, reportedMetrics,
      source: 'k6-kit-windows', officialMeasurement: false };
  }).sort((a, b) => a.operation.localeCompare(b.operation) || a.phase.localeCompare(b.phase) || a.startMs - b.startMs);
  const ends = new Map();
  for (const w of normalized) {
    const key = JSON.stringify([w.operation, w.phase, w.scenario, w.load, w.loadUnit, w.stable]);
    if ((ends.get(key) ?? -1) > w.startMs) throw new TypeError('Kit windows overlap');
    ends.set(key, w.endMs);
  }
  return normalized;
}

function manifest(meta) {
  if (meta?.schema !== 1 || !present(meta.kitVersion) || !present(meta.sloVersion)
    || !present(meta.runId) || !present(meta.experiment) || !present(meta.condition)
    || !integer(meta.repetition) || meta.repetition < 1
    || !instant(meta.startedAt) || !instant(meta.endedAt) || Date.parse(meta.endedAt) <= Date.parse(meta.startedAt)
    || !/^[a-f\d]{40}$/.test(meta.git?.sha ?? '') || meta.git.dirty !== false
    || !/^[a-f\d]{64}$/.test(meta.dataset?.fingerprint ?? '') || !instant(meta.dataset.verifiedAt)
    || !present(meta.machine?.id) || !finite(meta.machine.cpus) || meta.machine.cpus === 0
    || !finite(meta.machine.memoryBytes) || meta.machine.memoryBytes === 0
    || !['k6', 'java', 'postgres'].every(k => present(meta.versions?.[k]))
    || !meta.containers || !meta.backend || !present(meta.parameters?.accounts)) {
    throw new TypeError('Incomplete kit meta: completed run, clean SHA, verified dataset, machine and accounts required');
  }
  return fingerprint({ operation: meta.parameters.operations, kitVersion: meta.kitVersion, sloVersion: meta.sloVersion,
    experiment: meta.experiment, condition: meta.condition, git: meta.git,
    dataset: meta.dataset.fingerprint, versions: meta.versions, machine: meta.machine, containers: meta.containers,
    backend: meta.backend, parameters: meta.parameters });
}

/** summary.json es la única fuente de percentiles oficiales; no se promedian percentiles ni se sustituyen métricas. */
export function normalizeKitRun({ meta, summary, operation, scenario = null, measureSeconds = null }) {
  const name = internal(operation), contextId = manifest(meta);
  if (!meta.parameters.operations?.includes(operation)) throw new TypeError('Operation absent from meta');
  const selected = scenario === null ? null : meta.parameters.capacity?.levels?.find(l => l.scenario === scenario);
  if (scenario !== null && (!selected || !present(scenario))) throw new TypeError('Scenario absent from meta');
  if (measureSeconds !== null && measureSeconds !== undefined && (!finite(measureSeconds) || measureSeconds === 0)) {
    throw new TypeError('Invalid measure duration');
  }
  // El kit registra measure (p. ej. 2m); los experimentos pueden registrar measureSeconds explícitos.
  const recorded = meta.parameters.measure;
  const match = typeof recorded === 'string' ? /^(?:(\d+)m)?(?:(\d+)s)?$/.exec(recorded) : null;
  const fromText = match && (match[1] !== undefined || match[2] !== undefined)
    ? Number(match[1] ?? 0) * 60 + Number(match[2] ?? 0) : null;
  const durationSeconds = selected?.measureSeconds ?? meta.parameters.measureSeconds ?? (typeof recorded === 'number' ? recorded : fromText);
  const knownDuration = finite(durationSeconds) && durationSeconds > 0;
  if (knownDuration && measureSeconds != null && measureSeconds !== durationSeconds) {
    throw new TypeError('Measure duration differs from meta');
  }
  const metric = key => summary?.metrics?.[`${key}{operation:${operation},phase:measure${scenario === null ? '' : `,scenario:${scenario}`}}`];
  const duration = metric('http_req_duration'), errors = metric('http_req_failed'), checks = metric('checks');
  const value = (metric, key, predicate = finite) => predicate(metric?.values?.[key]) ? metric.values[key] : null;
  const samples = value(duration, 'count', integer);
  const metrics = { samples, p50Ms: value(duration, 'med'), p95Ms: value(duration, 'p(95)'),
    p99Ms: value(duration, 'p(99)'), errorRate: value(errors, 'rate', n => finite(n) && n <= 1),
    functionalFailures: value(checks, 'fails', integer),
    throughputRps: samples !== null && knownDuration ? samples / durationSeconds : null,
    droppedIterations: null, dropRate: null };
  const required = [duration, errors, checks];
  const thresholdEvidence = Object.keys(duration?.thresholds ?? {}).length >= 3 && required.every(m => m?.thresholds && Object.keys(m.thresholds).length
    && Object.values(m.thresholds).every(t => typeof t?.ok === 'boolean'));
  const dataEvidence = samples >= 100 && [...latency, 'errorRate', 'functionalFailures'].every(k => metrics[k] !== null);
  const sloStatus = !thresholdEvidence || !dataEvidence ? 'notVerifiable'
    : required.every(m => Object.values(m.thresholds).every(t => t.ok)) ? 'met' : 'breached';
  if (scenario !== null) {
    const drops = summary?.metrics?.[`dropped_iterations{scenario:${scenario}}`];
    const iterations = summary?.metrics?.[`iterations{scenario:${scenario}}`];
    metrics.droppedIterations = value(drops, 'count', integer);
    const completed = value(iterations, 'count', integer);
    if (completed !== null && metrics.droppedIterations !== null && completed + metrics.droppedIterations > 0) {
      metrics.dropRate = metrics.droppedIterations / (completed + metrics.droppedIterations);
    }
  }
  const declared = selected ? { ...selected, singleLevel: true } : meta.parameters.capacity;
  const singleLevel = declared?.singleLevel === true && finite(declared.load) && units.has(declared.loadUnit);
  const campaignParameters = clone(meta.parameters);
  delete campaignParameters.capacity;
  // En llegada fija la tasa ofrecida es el eje del ensayo; los demás parámetros/recursos siguen siendo comparables.
  if (campaignParameters.profile?.model === 'constant-arrival-rate') delete campaignParameters.profile.rate;
  const campaignId = fingerprint({ operation, experiment: meta.experiment, condition: meta.condition,
    sha: meta.git.sha, dataset: meta.dataset.fingerprint, machine: meta.machine, containers: meta.containers,
    backend: meta.backend, versions: meta.versions, parameters: campaignParameters,
    kitVersion: meta.kitVersion, sloVersion: meta.sloVersion });
  return { operation: name, officialOperation: operation, scenario, source: 'k6-summary', metrics, sloStatus,
    load: singleLevel ? declared.load : null, loadUnit: singleLevel ? declared.loadUnit : null, campaignId,
    repetition: meta.repetition, runId: meta.runId, contextId,
    provenance: { sha: meta.git.sha, datasetFingerprint: meta.dataset.fingerprint,
      kitVersion: meta.kitVersion, sloVersion: meta.sloVersion }, officialMeasurement: false };
}

/** Capacidad observada: último nivel ensayado que cumple todos los SLO en tres repeticiones comparables. */
export function evaluateCapacityLevels(levels, { repetitions = 3 } = {}) {
  if (!Array.isArray(levels) || !integer(repetitions) || repetitions < 3) throw new TypeError('Three repetitions required');
  const seen = new Set(), unit = levels[0]?.loadUnit;
  const evaluated = levels.map(level => {
    if (!finite(level.load) || !units.has(level.loadUnit) || level.loadUnit !== unit || seen.has(level.load)
      || !Array.isArray(level.runs)) throw new TypeError('Invalid capacity level');
    seen.add(level.load);
    const { runs } = level;
    const reasons = [];
    if (runs.length < repetitions) reasons.push('insufficientRepetitions');
    if (new Set(runs.map(r => r.repetition)).size !== runs.length || new Set(runs.map(r => r.runId)).size !== runs.length) {
      reasons.push('duplicateRepetition');
    }
    if (new Set(runs.map(r => r.contextId)).size !== 1 || !runs.every(r => present(r.contextId))) reasons.push('incompatibleContext');
    if (new Set(runs.map(r => r.operation)).size !== 1 || !runs.every(r => Object.hasOwn(KIT_OPERATIONS, r.operation))) {
      reasons.push('mixedOperations');
    }
    if (runs.some(r => !['met', 'breached'].includes(r.sloStatus))) reasons.push('missingEvidence');
    if (!runs.every(r => r.load === level.load && r.loadUnit === level.loadUnit)) reasons.push('unprovenLoad');
    const status = reasons.length ? 'notVerifiable' : runs.every(r => r.sloStatus === 'met') ? 'met' : 'breached';
    const variability = Object.fromEntries(latency.map(key => [key, summarizeRepetitions(runs.map(r => r.metrics?.[key] ?? null))]));
    return { load: level.load, loadUnit: level.loadUnit, status, reasons, variability,
      runIds: runs.map(r => r.runId), repetitions: runs.map(r => r.repetition) };
  }).sort((a, b) => a.load - b.load);
  const campaigns = new Set(levels.flatMap(l => l.runs.map(r => r.campaignId)));
  const sameCampaign = campaigns.size === 1 && levels.every(l => l.runs.every(r => present(r.campaignId)));
  const complete = sameCampaign && evaluated.length > 0 && evaluated.every(l => l.status !== 'notVerifiable');
  return { status: complete ? 'complete' : 'notVerifiable', levels: evaluated,
    reasons: sameCampaign ? [] : ['incompatibleCampaign'],
    observedCapacityLoad: complete ? evaluated.filter(l => l.status === 'met').at(-1)?.load ?? null : null,
    firstObservedBreachLoad: complete ? evaluated.find(l => l.status === 'breached')?.load ?? null : null,
    loadUnit: unit ?? null, officialMeasurement: false };
}
