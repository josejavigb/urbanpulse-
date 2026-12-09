import { test } from 'node:test';
import assert from 'node:assert/strict';
import { assessIdle, histogramProblem, nextStreak } from './idle.mjs';

const since = 1000;
const fresh = { up: 1, upTimestamp: since + 20, pending: 0, active: 0 };

test('en reposo: backend arriba con una lectura reciente, sin pendientes ni peticiones en curso', () => {
  assert.deepEqual(assessIdle(fresh, { since }), { idle: true, reason: 'en reposo' });
});

test('sin serie del registro de eventos, con lectura reciente, es reposo: ningún listener ha tenido pendientes', () => {
  assert.equal(assessIdle(Object.assign({}, fresh, { pending: null }), { since }).idle, true);
});

test('sin serie de peticiones en curso no se puede comprobar: no verificable, no reposo', () => {
  const a = assessIdle(Object.assign({}, fresh, { active: null }), { since });
  assert.equal(a.idle, false);
  assert.match(a.reason, /no verificable/);
});

test('con publicaciones pendientes no hay reposo, y dice de qué listener', () => {
  const a = assessIdle(Object.assign({}, fresh, { pending: 3, pendingListeners: ['DuplicateDetectionListener=3'] }), { since });
  assert.equal(a.idle, false);
  assert.match(a.reason, /quedan 3 publicaciones pendientes.*DuplicateDetectionListener=3/);
});

test('con peticiones en curso no hay reposo', () => {
  assert.match(assessIdle(Object.assign({}, fresh, { active: 2 }), { since }).reason, /2 peticiones en curso/);
});

test('una lectura anterior al refresco no vale: no se da por bueno un dato viejo', () => {
  const a = assessIdle(Object.assign({}, fresh, { upTimestamp: since + 5 }), { since });
  assert.equal(a.idle, false);
  assert.match(a.reason, /lectura reciente/);
});

test('sin el backend en Prometheus, o caído, no hay reposo', () => {
  assert.match(assessIdle(Object.assign({}, fresh, { up: null }), { since }).reason, /Prometheus no tiene el backend/);
  assert.match(assessIdle(Object.assign({}, fresh, { up: 0 }), { since }).reason, /no responde/);
});

test('hacen falta dos lecturas seguidas en reposo de scrapes distintos', () => {
  const idle = { idle: true };
  let s = { count: 0, lastTimestamp: null };
  s = nextStreak(s, idle, 1020);
  s = nextStreak(s, idle, 1020);
  assert.equal(s.count, 1);
  s = nextStreak(s, idle, 1035);
  assert.equal(s.count, 2);
  s = nextStreak(s, { idle: false }, 1050);
  assert.deepEqual(s, { count: 0, lastTimestamp: null });
});

test('la condición sin-histogramas exige que el backend no publique buckets, y base que sí', () => {
  assert.equal(histogramProblem(null, false), null);
  assert.equal(histogramProblem(0, false), null);
  assert.match(histogramProblem(240, false), /no se ha aplicado su configuración/);
  assert.equal(histogramProblem(240, true), null);
  assert.match(histogramProblem(null, true), /no publica/);
});
