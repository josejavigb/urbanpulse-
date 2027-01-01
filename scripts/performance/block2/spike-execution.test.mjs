import test from 'node:test';
import assert from 'node:assert/strict';
import { CREATE_POSITIONS, incidentPayload, spikeExecution } from './spike-execution.mjs';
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
  assert.throws(() => spikeExecution(long, 'mixed'), /posiciones/);
});

test('las altas del calentamiento y las de las fases no comparten posiciones', () => {
  const { createOffsets, createUpperBound } = spikeExecution(profile(), 'mixed');
  assert.equal(createOffsets.creates_warmup, 0);
  assert.equal(createOffsets.creates, 31);
  assert.ok(createUpperBound <= CREATE_POSITIONS);
});

test('el cuerpo del alta es repetible y no repite posición dentro de las 10.000', () => {
  const categories = [3, 5];
  assert.deepEqual(incidentPayload(categories, 7), incidentPayload(categories, 7));
  const seen = new Set();
  for (let n = 0; n < CREATE_POSITIONS; n++) {
    const body = incidentPayload(categories, n);
    seen.add(`${body.latitude},${body.longitude}`);
  }
  assert.equal(seen.size, CREATE_POSITIONS);
  assert.equal(incidentPayload(categories, 1).categoryId, 5);
  assert.equal(incidentPayload(categories, 1).locationSource, 'MAP');
  assert.throws(() => incidentPayload(categories, CREATE_POSITIONS), /posiciones/);
  assert.throws(() => incidentPayload([], 0), /categorías/);
});

test('el manifiesto de exp3-spike es válido en las dos condiciones y cabe en ventanas enteras', async () => {
  const { readFileSync } = await import('node:fs');
  const manifest = JSON.parse(readFileSync(new URL('../exp3-spike/operations.json', import.meta.url), 'utf8'));
  assert.deepEqual(Object.keys(manifest.conditions), ['control', 'mixed']);
  for (const condition of Object.keys(manifest.conditions)) {
    const { scenarios, timeline } = spikeExecution(manifest.parameters.profile, condition);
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
