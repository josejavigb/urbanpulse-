import test from 'node:test';
import assert from 'node:assert/strict';
import { analyzeRepetition, scenariosStartMs } from './spike-analysis.mjs';
import { spikeExecution } from './spike-execution.mjs';

const SETUP_END = 1_000_000;
const profile = {
  gracefulStopSeconds: 10,
  warmupSeconds: 20,
  phases: { baselineSeconds: 60, rampUpSeconds: 20, spikeSeconds: 60, rampDownSeconds: 20, recoverySeconds: 120 },
  create: { baseRate: 12, spikeRate: 40, preAllocatedVUs: 20, maxVUs: 80 },
  map: { baseRate: 15, spikeRate: 40, preAllocatedVUs: 20, maxVUs: 80 },
};
const policy = {
  windowSeconds: 10, minSamples: 100, consecutiveWindows: 3, latencyMetric: 'p95Ms',
  maxLatencyRatio: 1.2, maxErrorRateIncrease: 0.01, throughputRelativeTolerance: 0.15,
};

/**
 * Muestras sintéticas: `perSecond` peticiones por segundo y operación, con la latencia que diga `latency(op, segundo)`.
 * El segundo 0 es el principio de la fase base.
 */
function points(timeline, { perSecond = 12, latency, failed = () => 0, extra = [] }) {
  const origin = SETUP_END + timeline.offsetSeconds * 1000;
  const out = [{ metric: 'http_req_duration', time: SETUP_END, value: 50, tags: { operation: 'setup' } }];
  for (let s = -timeline.offsetSeconds + 1; s < timeline.observationEndSeconds + 10; s++) {
    for (const [scenario, op] of [['creates', 'create'], ['map', 'map']]) {
      for (let i = 0; i < perSecond; i++) {
        const time = origin + s * 1000 + Math.floor((i * 1000) / perSecond);
        const tags = { scenario, operation: op === 'create' ? 'create_incident' : 'incident_map' };
        out.push({ metric: 'http_req_duration', time, value: latency(op, s), tags });
        out.push({ metric: 'http_req_failed', time, value: i < failed(op, s) ? 1 : 0, tags });
        out.push({ metric: 'iterations', time, value: 1, tags: { scenario } });
      }
    }
  }
  return out.concat(extra);
}

test('sitúa el calendario al final de la preparación', () => {
  assert.equal(scenariosStartMs([{ time: 5, tags: { operation: 'setup' } }, { time: 9, tags: { operation: 'setup' } },
    { time: 20, tags: { operation: 'incident_map' } }]), 9);
  assert.throws(() => scenariosStartMs([{ time: 1, tags: {} }]), /preparación/);
});

test('resume cada operación por fase sin mezclar el calentamiento ni el margen final', () => {
  const { timeline } = spikeExecution(profile, 'mixed');
  const latency = (op, s) => (s >= 80 && s < 140 ? 600 : 100);
  const result = analyzeRepetition(points(timeline, { latency }), timeline, policy);
  assert.equal(result.byPhase.create.baseline.samples, 60 * 12);
  assert.equal(result.byPhase.map.spike.samples, 60 * 12);
  assert.equal(result.byPhase.create.baseline.p95Ms, 100);
  assert.equal(result.byPhase.create.spike.p95Ms, 600);
  assert.equal(result.byPhase.create.recovery.samples, 120 * 12);
  assert.equal(result.byPhase.map.baseline.errorRate, 0);
  assert.equal(result.windows.length, 28);
  assert.equal(result.windows[0].phase, 'baseline');
  assert.equal(result.windows.at(-1).phase, 'recovery');
});

test('cuenta los descartes de cada operación en su fase', () => {
  const { timeline } = spikeExecution(profile, 'mixed');
  const origin = SETUP_END + timeline.offsetSeconds * 1000;
  const extra = [{ metric: 'dropped_iterations', time: origin + 100_500, value: 7, tags: { scenario: 'creates' } }];
  const result = analyzeRepetition(points(timeline, { latency: () => 100, extra }), timeline, policy);
  assert.equal(result.byPhase.create.spike.droppedIterations, 7);
  assert.equal(result.byPhase.map.spike.droppedIterations, 0);
  assert.ok(result.byPhase.create.spike.dropRate > 0);
});

test('recuperación HTTP observada: tres ventanas seguidas dentro de la tolerancia frente a la base', () => {
  const { timeline } = spikeExecution(profile, 'mixed');
  // Pico de 80 a 140 s; la bajada termina en 160 y la latencia vuelve a la base a partir de 180
  const latency = (op, s) => (s >= 80 && s < 180 ? 900 : 100);
  const { recovery, sloReturn } = analyzeRepetition(points(timeline, { latency }), timeline, policy);
  assert.equal(recovery.http.status, 'observed');
  assert.equal(recovery.http.windowStartSeconds, 180);
  assert.equal(recovery.http.fromRampDownEndSeconds, 210 - 160);
  // Sin la edad del trabajo pendiente, la recuperación completa no se puede afirmar
  assert.equal(recovery.full.status, 'notVerifiable');
  assert.equal(sloReturn.status, 'observed');
  assert.equal(sloReturn.windowStartSeconds, 180);
});

test('sin recuperación antes del final de la observación, se censura y no es cero', () => {
  const { timeline } = spikeExecution(profile, 'mixed');
  const latency = (op, s) => (s >= 80 ? 900 : 100);
  const { recovery, sloReturn } = analyzeRepetition(points(timeline, { latency }), timeline, policy);
  assert.equal(recovery.http.status, 'notObserved');
  assert.equal(recovery.http.censoredAtSeconds, 280);
  assert.equal(sloReturn.status, 'notObserved');
});

test('un pico que no rompe los SLO lo dice, en lugar de inventar una vuelta', () => {
  const { timeline } = spikeExecution(profile, 'mixed');
  const { sloReturn } = analyzeRepetition(points(timeline, { latency: () => 100 }), timeline, policy);
  assert.equal(sloReturn.status, 'neverBroken');
});

test('los errores HTTP también cuentan para la vuelta a los SLO', () => {
  const { timeline } = spikeExecution(profile, 'mixed');
  const failed = (op, s) => (op === 'create' && s >= 80 && s < 150 ? 3 : 0);
  const { sloReturn } = analyzeRepetition(points(timeline, { latency: () => 100, failed }), timeline, policy);
  assert.equal(sloReturn.status, 'observed');
  assert.equal(sloReturn.windowStartSeconds, 150);
});

test('con pocas muestras por ventana, nada se da por recuperado', () => {
  const { timeline } = spikeExecution(profile, 'mixed');
  const { recovery, sloReturn } = analyzeRepetition(points(timeline, { perSecond: 5, latency: () => 100 }), timeline, policy);
  assert.equal(recovery.http.status, 'notVerifiable');
  assert.equal(sloReturn.status, 'notVerifiable');
});

test('rechaza fases que no caben en ventanas enteras', () => {
  const odd = JSON.parse(JSON.stringify(profile));
  odd.phases.rampUpSeconds = 15;
  const { timeline } = spikeExecution(odd, 'mixed');
  assert.throws(() => analyzeRepetition([], timeline, policy), /múltiplo/);
});

test('regresión: un p95 igual al SLO ya lo incumple, como el umbral p(95)<800 del kit', () => {
  const { timeline } = spikeExecution(profile, 'mixed');
  // El mapa tiene el SLO de p95 en 800 ms: 800 durante el pico incumple; 799 después, cumple
  const at800 = (op, s) => (op === 'map' && s >= 80 && s < 150 ? 800 : (op === 'map' ? 799 : 100));
  const broken = analyzeRepetition(points(timeline, { latency: at800 }), timeline, policy).sloReturn;
  assert.equal(broken.status, 'observed');
  assert.equal(broken.windowStartSeconds, 150);
  const at799 = (op) => (op === 'map' ? 799 : 100);
  assert.equal(analyzeRepetition(points(timeline, { latency: at799 }), timeline, policy).sloReturn.status, 'neverBroken');
});
