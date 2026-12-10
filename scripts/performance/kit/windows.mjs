// Ventanas de tiempo a partir de las muestras en bruto de k6 (spec shared/002, decisión 10; DD-007, "Contrato del kit").
//
//   node scripts/performance/kit/windows.mjs <samples.json.gz> [--window 10] [--min-samples 100]   → JSON por stdout
//
// Por escenario (con su operación, fase y nivel de carga) y ventana: muestras, p50/p95/p99 (el mismo estimador que k6), peticiones por segundo, tasa de
// errores HTTP, dropped_iterations y su tasa. Los campos son los que consume el adaptador de Juanjo
// (scripts/performance/block2/ANALYSIS.md): {operation, loadUnit, load, stable, startSeconds, endSeconds, metrics}, más
// scenario, phase, startMs/endMs (UTC), complete y verifiable. Cada escenario, fase y nivel de carga va por separado. Una ventana con menos de --min-samples muestras sale "no verificable": sus
// percentiles se dan, pero no sirven para decidir nada. Nunca se interpolan ventanas desde Prometheus (lee cada 15 s).
import { createReadStream } from 'node:fs';
import { createInterface } from 'node:readline';
import { createGunzip } from 'node:zlib';
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';

export const DEFAULT_WINDOW_SECONDS = 10;
export const DEFAULT_MIN_SAMPLES = 100;

/** Percentil con interpolación lineal entre rangos sobre valores ordenados, como el TrendSink de k6. p en [0, 1]. */
export function percentile(sorted, p) {
  if (sorted.length === 0) return null;
  if (sorted.length === 1) return sorted[0];
  const i = p * (sorted.length - 1);
  const lo = sorted[Math.floor(i)];
  const hi = sorted[Math.ceil(i)];
  return lo + (hi - lo) * (i - Math.floor(i));
}

const round = (x, digits = 3) => (x === null ? null : Number(x.toFixed(digits)));

function minMax(points) {
  let min = Infinity;
  let max = -Infinity;
  for (const p of points) {
    if (p.time < min) min = p.time;
    if (p.time > max) max = p.time;
  }
  return { min, max };
}

// Identidad de una serie de ventanas: el escenario (o la operación, si el punto no trae escenario), su fase y su nivel
// de carga. Dos niveles de un mismo experimento nunca se mezclan, aunque compartan operación y fase (revisión de Juanjo
// en #338). Puro.
export function seriesKey(tags = {}) {
  return [tags.scenario ?? '', tags.operation ?? '', tags.phase ?? 'none', tags.load ?? '', tags.load_unit ?? '', tags.stable ?? '']
    .join('\u0000');
}

/**
 * Calcula las ventanas a partir de puntos ya leídos: { metric, time (ms), value, tags }. Puro.
 *
 * - Cada serie es un escenario con su fase y su nivel de carga (seriesKey). La operación de los puntos que no la llevan
 *   (iterations, dropped_iterations) sale del escenario.
 * - El intervalo de una serie va del primer al último punto de cualquier métrica suya, también de los descartes: una
 *   serie saturada que solo tiene dropped_iterations conserva sus ventanas, sin latencias (no verificable) pero con sus
 *   descartes.
 * - Las peticiones de preparación (operation=setup) no cuentan.
 * - Una sola pasada por los puntos y sin spread: los experimentos 2 y 3 generan cientos de miles de muestras.
 */
export function computeWindows(points, { windowSeconds = DEFAULT_WINDOW_SECONDS, minSamples = DEFAULT_MIN_SAMPLES } = {}) {
  if (points.length === 0) return [];
  const windowMs = windowSeconds * 1000;
  const testStart = minMax(points).min;
  const wanted = new Set(['http_req_duration', 'http_req_failed', 'iterations', 'dropped_iterations']);
  // Escenario → operación, de las peticiones medidas
  const operationOf = new Map();
  for (const p of points) {
    if (p.metric === 'http_req_duration' && p.tags?.scenario && p.tags.operation && p.tags.operation !== 'setup') {
      operationOf.set(p.tags.scenario, p.tags.operation);
    }
  }

  const series = new Map();
  for (const p of points) {
    if (!wanted.has(p.metric)) continue;
    const tags = p.tags ?? {};
    if (tags.operation === 'setup') continue;
    const operation = tags.operation ?? operationOf.get(tags.scenario);
    if (!operation) continue;
    const key = seriesKey(Object.assign({}, tags, { operation }));
    if (!series.has(key)) series.set(key, { operation, tags: Object.assign({}, tags), points: [] });
    series.get(key).points.push(p);
  }

  const windows = [];
  for (const s of series.values()) {
    const { min: start, max: end } = minMax(s.points);
    const count = Math.floor((end - start) / windowMs) + 1;
    const buckets = Array.from({ length: count }, () => ({ durations: [], failed: 0, total: 0, iterations: 0, dropped: 0 }));
    for (const p of s.points) {
      const b = buckets[Math.floor((p.time - start) / windowMs)];
      if (p.metric === 'http_req_duration') b.durations.push(p.value);
      else if (p.metric === 'http_req_failed') { b.total += 1; if (p.value === 1) b.failed += 1; }
      else if (p.metric === 'iterations') b.iterations += p.value;
      else b.dropped += p.value;
    }
    const phase = s.tags.phase ?? 'none';
    const stable = s.tags.stable !== undefined ? s.tags.stable === 'true' : phase === 'measure';
    buckets.forEach((b, w) => {
      const from = start + w * windowMs;
      const to = Math.min(from + windowMs, end + 1);
      const durations = b.durations.sort((x, y) => x - y);
      const spanSeconds = Math.max((to - from) / 1000, 0.001);
      windows.push({
        operation: s.operation,
        scenario: s.tags.scenario ?? null,
        phase,
        loadUnit: s.tags.load_unit ?? null,
        load: s.tags.load !== undefined ? Number(s.tags.load) : null,
        stable,
        startSeconds: round((from - testStart) / 1000),
        endSeconds: round((to - testStart) / 1000),
        startMs: from,
        endMs: to,
        // Una ventana más corta que la pedida (la última de una serie) tampoco acredita sus 10 s
        complete: to - from >= windowMs,
        verifiable: durations.length >= minSamples,
        metrics: {
          samples: durations.length,
          p50Ms: round(percentile(durations, 0.5)),
          p95Ms: round(percentile(durations, 0.95)),
          p99Ms: round(percentile(durations, 0.99)),
          throughputRps: round(durations.length / spanSeconds),
          errorRate: b.total ? round(b.failed / b.total, 6) : null,
          droppedIterations: b.dropped,
          dropRate: b.iterations + b.dropped > 0 ? round(b.dropped / (b.iterations + b.dropped), 6) : null,
        },
      });
    });
  }
  return windows.sort((a, b) => a.operation.localeCompare(b.operation) || a.phase.localeCompare(b.phase)
    || (a.load ?? 0) - (b.load ?? 0) || String(a.scenario).localeCompare(String(b.scenario)) || a.startMs - b.startMs);
}

/** Lee samples.json(.gz) línea a línea y devuelve solo los puntos que hacen falta. */
export async function readPoints(file) {
  const wanted = new Set(['http_req_duration', 'http_req_failed', 'iterations', 'dropped_iterations']);
  const input = createReadStream(file);
  const stream = file.endsWith('.gz') ? input.pipe(createGunzip()) : input;
  const points = [];
  for await (const line of createInterface({ input: stream, crlfDelay: Infinity })) {
    if (!line) continue;
    const entry = JSON.parse(line);
    if (entry.type !== 'Point' || !wanted.has(entry.metric)) continue;
    points.push({ metric: entry.metric, time: Date.parse(entry.data.time), value: entry.data.value, tags: entry.data.tags ?? {} });
  }
  return points;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const { values, positionals } = parseArgs({ allowPositionals: true, options: {
    window: { type: 'string', default: String(DEFAULT_WINDOW_SECONDS) },
    'min-samples': { type: 'string', default: String(DEFAULT_MIN_SAMPLES) },
  } });
  if (positionals.length !== 1) {
    console.error('Uso: windows.mjs <samples.json.gz> [--window 10] [--min-samples 100]');
    process.exit(2);
  }
  const windows = computeWindows(await readPoints(positionals[0]),
    { windowSeconds: Number(values.window), minSamples: Number(values['min-samples']) });
  process.stdout.write(`${JSON.stringify(windows, null, 2)}\n`);
}
