// Experimento 3 (pico de altas, #239): análisis de una repetición a partir de las muestras en bruto de k6. Módulo puro.
//
// Por operación y fase: p50/p95/p99, peticiones por segundo, errores HTTP y dropped_iterations (summarizeWindow). Por
// ventanas de 10 s alineadas para las dos operaciones: la vuelta a los SLO y la recuperación HTTP (findRecovery, con la
// política del manifiesto y la fase base de la misma repetición como referencia). La recuperación interna (registro de
// eventos) no sale de k6: sin ella, la completa queda "no verificable" (DD-007, 7.2).
import { findRecovery, summarizeWindow } from './analysis.mjs';
import { phaseAt } from './scenarios.mjs';
import { SPIKE_OPERATIONS, SPIKE_PHASES } from './spike-execution.mjs';
import { ERROR_RATE, sloFor } from '../kit/slo.mjs';

const SCENARIO_OPERATION = Object.freeze({ creates: 'create', map: 'map' });
const OPERATIONS = Object.freeze(Object.keys(SPIKE_OPERATIONS));

function emptyBucket() {
  return { latencies: [], failed: 0, total: 0, iterations: 0, dropped: 0 };
}

function add(bucket, point) {
  if (point.metric === 'http_req_duration') bucket.latencies.push(point.value);
  else if (point.metric === 'http_req_failed') { bucket.total += 1; if (point.value === 1) bucket.failed += 1; }
  else if (point.metric === 'iterations') bucket.iterations += point.value;
  else if (point.metric === 'dropped_iterations') bucket.dropped += point.value;
}

function summarize(bucket, durationSeconds) {
  return summarizeWindow({
    durationSeconds,
    latenciesMs: bucket.latencies,
    failedRequests: bucket.total ? bucket.failed : null,
    droppedIterations: bucket.dropped,
    scheduledIterations: bucket.iterations + bucket.dropped,
    startedIterations: bucket.iterations,
  });
}

/**
 * Instante (ms) en que empiezan los escenarios de k6: el final de setup(), es decir, la última petición de preparación
 * (operation=setup). Sin ella no se puede situar ninguna muestra en su fase.
 */
export function scenariosStartMs(points) {
  let last = -Infinity;
  for (const p of points) if (p.tags?.operation === 'setup' && p.time > last) last = p.time;
  if (last === -Infinity) throw new TypeError('Sin peticiones de preparación: no se puede situar el calendario');
  return last;
}

/** Comprueba que cada fase dura un número entero de ventanas, para que ninguna ventana mezcle dos fases. */
function checkGrid(timeline, windowSeconds) {
  for (const phase of timeline.phases) {
    if ((phase.endSeconds - phase.startSeconds) % windowSeconds !== 0) {
      throw new TypeError(`La fase ${phase.label} no dura un múltiplo de ${windowSeconds} s`);
    }
  }
}

/**
 * Analiza una repetición. `points` son los de readPoints (kit/windows.mjs); `timeline`, el de spikeExecution; `policy`,
 * la de analysis.recovery del manifiesto: { windowSeconds, minSamples, consecutiveWindows, latencyMetric,
 * maxLatencyRatio, maxErrorRateIncrease, throughputRelativeTolerance }.
 */
export function analyzeRepetition(points, timeline, policy) {
  const windowSeconds = policy.windowSeconds;
  if (!Number.isSafeInteger(windowSeconds) || windowSeconds < 1) throw new TypeError('windowSeconds no válido');
  checkGrid(timeline, windowSeconds);
  const originMs = scenariosStartMs(points) + timeline.offsetSeconds * 1000;
  const end = timeline.observationEndSeconds;
  const windowCount = end / windowSeconds;

  const phases = {};
  const windows = {};
  for (const op of OPERATIONS) {
    phases[op] = Object.fromEntries(SPIKE_PHASES.map(label => [label, emptyBucket()]));
    windows[op] = Array.from({ length: windowCount }, emptyBucket);
  }
  for (const p of points) {
    const op = SCENARIO_OPERATION[p.tags?.scenario];
    if (!op || p.tags?.operation === 'setup') continue;
    const elapsed = (p.time - originMs) / 1000;
    // Lo que termina en el margen final (gracefulStop) no es de ninguna fase
    if (elapsed < 0 || elapsed >= end) continue;
    add(phases[op][phaseAt(timeline.phases, elapsed)], p);
    add(windows[op][Math.floor(elapsed / windowSeconds)], p);
  }

  const byPhase = {};
  for (const op of OPERATIONS) {
    byPhase[op] = {};
    for (const phase of timeline.phases) {
      byPhase[op][phase.label] = summarize(phases[op][phase.label], phase.endSeconds - phase.startSeconds);
    }
  }

  const series = Array.from({ length: windowCount }, (_, i) => {
    const startSeconds = i * windowSeconds;
    const phase = phaseAt(timeline.phases, startSeconds);
    return {
      startSeconds,
      endSeconds: startSeconds + windowSeconds,
      phase,
      // Solo las fases base y de recuperación llevan la carga basal
      baselineLoad: phase === 'baseline' || phase === 'recovery',
      // La edad del trabajo pendiente no sale de k6 (DD-007): sin ella, la recuperación completa no es verificable
      asyncState: null,
      operations: Object.fromEntries(OPERATIONS.map(op => [op, summarize(windows[op][i], windowSeconds)])),
    };
  });

  const recovery = findRecovery(series, Object.assign({}, policy, {
    peakEndSeconds: timeline.peakEndSeconds,
    rampDownEndSeconds: timeline.rampDownEndSeconds,
    observationEndSeconds: timeline.observationEndSeconds,
    baseline: Object.fromEntries(OPERATIONS.map(op => [op, byPhase[op].baseline])),
  }));

  return { byPhase, windows: series, recovery, sloReturn: sloReturn(series, timeline, policy.minSamples) };
}

function meetsSlo(metrics, operation, minSamples) {
  if (!metrics || metrics.samples < minSamples || metrics.p95Ms === null || metrics.errorRate === null) return null;
  // Estricto, como el umbral del kit (p(95)<800): 800 ms ya incumple
  return metrics.p95Ms < sloFor(SPIKE_OPERATIONS[operation]).latency.p95 && metrics.errorRate < ERROR_RATE.other;
}

/**
 * Vuelta a los SLO (DD-007, 7.2): si en el pico se incumple el p95 o los errores de alguna operación, la primera ventana
 * posterior al final del pico en que las dos vuelven a cumplirlos. Sin muestras suficientes, "no verificable".
 */
export function sloReturn(series, timeline, minSamples) {
  const during = series.filter(w => w.startSeconds >= timeline.phases[1].startSeconds && w.endSeconds <= timeline.peakEndSeconds);
  const verdicts = during.flatMap(w => OPERATIONS.map(op => meetsSlo(w.operations[op], op, minSamples)));
  if (verdicts.length === 0 || verdicts.includes(null)) return { status: 'notVerifiable' };
  if (verdicts.every(Boolean)) return { status: 'neverBroken' };
  for (const w of series.filter(x => x.startSeconds >= timeline.peakEndSeconds)) {
    const ok = OPERATIONS.map(op => meetsSlo(w.operations[op], op, minSamples));
    if (ok.includes(null)) return { status: 'notVerifiable', atSeconds: w.startSeconds };
    if (ok.every(Boolean)) return { status: 'observed', windowStartSeconds: w.startSeconds,
      fromPeakEndSeconds: w.endSeconds - timeline.peakEndSeconds };
  }
  return { status: 'notObserved', censoredAtSeconds: timeline.observationEndSeconds };
}
