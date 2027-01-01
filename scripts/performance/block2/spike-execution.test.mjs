import test from 'node:test';
import assert from 'node:assert/strict';
import { incidentPayload, requireCreatePositions, spikeExecution } from './spike-execution.mjs';
import { buildOptions } from '../kit/scenarios.mjs';

const profile = () => ({
  gracefulStopSeconds: 10,
  warmupSeconds: 30,
  phases: { baselineSeconds: 90, rampUpSeconds: 30, spikeSeconds: 90, rampDownSeconds: 30, recoverySeconds: 240 },
  create: { baseRate: 12, spikeRate: 40, preAllocatedVUs: 20, maxVUs: 80 },
  map: { baseRate: 15, spikeRate: 40, preAllocatedVUs: 20, maxVUs: 80 },
});

test('control: altas con pico y mapa a su tasa base durante las cinco fases', () => {
  const { scenarios } = spikeExecution(profile(), 'control', { experiment: 'exp3-spike' });
  assert.deepEqual(scenarios.creates.stages.map(s => s.target), [12, 40, 40, 12, 12]);
  assert.deepEqual(scenarios.map.stages.map(s => s.target), [15, 15, 15, 15, 15]);
  assert.equal(scenarios.creates.tags.operation, 'create_incident');
  assert.equal(scenarios.map.tags.operation, 'incident_map');
  assert.equal(scenarios.map.tags.experiment, 'exp3-spike');
});

test('mixto: la misma carga de altas y el mapa también con pico', () => {
  const control = spikeExecution(profile(), 'control').scenarios;
  const mixed = spikeExecution(profile(), 'mixed').scenarios;
  assert.deepEqual(mixed.creates.stages, control.creates.stages);
  assert.deepEqual(mixed.map.stages.map(s => s.target), [15, 40, 40, 15, 15]);
});

test('el calentamiento va antes y las fases empiezan cuando termina, con su margen', () => {
  const { scenarios, timeline } = spikeExecution(profile(), 'mixed');
  assert.equal(scenarios.creates_warmup.duration, '30s');
  assert.equal(scenarios.creates_warmup.tags.phase, 'warmup');
  assert.equal(scenarios.creates.startTime, '40s');
  assert.equal(scenarios.map.startTime, '40s');
  assert.equal(timeline.offsetSeconds, 40);
  assert.deepEqual(timeline.phases.map(p => [p.label, p.startSeconds, p.endSeconds]), [
    ['baseline', 0, 90], ['ramp-up', 90, 120], ['spike', 120, 210], ['ramp-down', 210, 240], ['recovery', 240, 480]]);
  assert.equal(timeline.peakEndSeconds, 210);
  assert.equal(timeline.rampDownEndSeconds, 240);
  assert.equal(timeline.observationEndSeconds, 480);
});

test('sin calentamiento, las fases empiezan en 0', () => {
  const { scenarios, timeline } = spikeExecution(Object.assign(profile(), { warmupSeconds: 0 }), 'control');
  assert.equal(scenarios.creates_warmup, undefined);
  assert.equal(scenarios.creates.startTime, '0s');
  assert.equal(timeline.offsetSeconds, 0);
});

test('cabe en la hora de los tokens con las opciones del kit', () => {
  const { scenarios } = spikeExecution(profile(), 'mixed');
  assert.doesNotThrow(() => buildOptions({ scenarios, operations: ['create_incident', 'incident_map'], baseline: false }));
});

test('rechaza una condición desconocida y un perfil sin pico', () => {
  assert.throws(() => spikeExecution(profile(), 'otra'), /Condición no válida/);
  const flat = profile();
  flat.create.spikeRate = flat.create.baseRate;
  assert.throws(() => spikeExecution(flat, 'mixed'), /spikeRate/);
});

test('rechaza un perfil con más altas que posiciones distintas', () => {
  const long = profile();
  long.phases.recoverySeconds = 900;
  assert.throws(() => requireCreatePositions(spikeExecution(long, 'mixed'), 10000), /posiciones/);
  assert.ok(requireCreatePositions(spikeExecution(profile(), 'mixed'), 10000));
  assert.throws(() => requireCreatePositions(spikeExecution(profile(), 'mixed'), undefined), /posiciones/);
});

test('con el pool de 43.750 posiciones, el pico de altas puede llegar a 260/s', () => {
  const high = profile();
  high.create.spikeRate = 260;
  assert.ok(requireCreatePositions(spikeExecution(high, 'mixed'), 43750));
  high.create.spikeRate = 270;
  assert.throws(() => requireCreatePositions(spikeExecution(high, 'mixed'), 43750), /posiciones/);
});

test('las altas del calentamiento y las de las fases no comparten posiciones', () => {
  const { createOffsets } = spikeExecution(profile(), 'mixed');
  assert.equal(createOffsets.creates_warmup, 0);
  assert.equal(createOffsets.creates, 31);
});

test('el cuerpo del alta toma la posición y la categoría de su muestra', () => {
  const sample = { id: 'p-7', categoryId: 5, latitude: 36.72, longitude: -4.42 };
  assert.deepEqual(incidentPayload(sample, 7, 'r1'), incidentPayload(sample, 7, 'r1'));
  const body = incidentPayload(sample, 7, 'r1');
  assert.equal(body.categoryId, 5);
  assert.equal(body.latitude, 36.72);
  assert.equal(body.longitude, -4.42);
  assert.equal(body.locationSource, 'MAP');
  assert.match(body.title, /r1\/7$/);
  assert.match(body.description, /p-7/);
  assert.throws(() => incidentPayload(undefined, 0, 'r1'), /Muestra/);
});

test('el manifiesto de exp3-spike es válido en las dos condiciones y cabe en ventanas enteras', async () => {
  const { readFileSync } = await import('node:fs');
  const manifest = JSON.parse(readFileSync(new URL('../exp3-spike/operations.json', import.meta.url), 'utf8'));
  assert.deepEqual(Object.keys(manifest.conditions), ['control', 'mixed']);
  assert.match(manifest.parameters.samplesSha256, /^[0-9a-f]{64}$/);
  for (const condition of Object.keys(manifest.conditions)) {
    const execution = spikeExecution(manifest.parameters.profile, condition);
    const { scenarios, timeline } = execution;
    assert.ok(requireCreatePositions(execution, 43750));
    assert.doesNotThrow(() => buildOptions({ scenarios, operations: ['create_incident', 'incident_map'], baseline: false }));
    for (const phase of timeline.phases) {
      assert.equal((phase.endSeconds - phase.startSeconds) % manifest.parameters.analysis.windowSeconds, 0);
    }
    // Cada ventana de la fase base y de la recuperación tiene que llegar al mínimo de muestras
    for (const op of ['create', 'map']) {
      assert.ok(manifest.parameters.profile[op].baseRate * manifest.parameters.analysis.windowSeconds
        >= manifest.parameters.analysis.minSamples);
    }
  }
});

test('la rampa de calibración de altas cabe en el pool de 43.750 posiciones', async () => {
  const { readFileSync } = await import('node:fs');
  const { capacityConfig } = await import('./capacity-config.mjs');
  const calibration = JSON.parse(readFileSync(new URL('../exp3-spike/calibration-create.json', import.meta.url), 'utf8'));
  const pool = Array.from({ length: 43750 }, (_, i) => ({ id: `p-${i}`, categoryId: 1, latitude: 36.6 + i * 1e-6, longitude: -4.4 }));
  const config = capacityConfig(calibration, pool, 'exp3-calibration');
  assert.deepEqual(config.parameters.capacity.levels.map(l => l.load), [60, 120, 180, 240]);
});
