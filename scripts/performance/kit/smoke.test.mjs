import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { setupProblems, smokeProblems } from './smoke.mjs';

const FIXTURE = JSON.parse(readFileSync(new URL('./fixtures/smoke-staff_inbox.summary.json', import.meta.url), 'utf8'));

test('el humo real de staff_inbox pasa, con su 404 a propósito en la preparación (criterios 2 y 13)', () => {
  assert.deepEqual(smokeProblems(FIXTURE, 'staff_inbox'), []);
  assert.equal(FIXTURE.metrics['http_req_failed{operation:setup}'].values.rate, 0);
});

test('sin resumen, con errores HTTP o con fallos funcionales, el humo falla', () => {
  assert.match(smokeProblems(null, 'login')[0], /no hay summary.json/);
  const broken = structuredClone(FIXTURE);
  broken.metrics['http_req_failed{operation:staff_inbox,phase:measure}'].values.rate = 0.1;
  broken.metrics['checks{operation:staff_inbox,phase:measure}'].values = { rate: 0.9, fails: 1, passes: 9 };
  const problems = smokeProblems(broken, 'staff_inbox');
  assert.ok(problems.some(p => /errores HTTP \(10\.0 %\)/.test(p)));
  assert.ok(problems.some(p => /fallos funcionales \(1\)/.test(p)));
});

test('un error en la preparación también falla, y setupProblems lo dice al medir', () => {
  const broken = structuredClone(FIXTURE);
  broken.metrics['http_req_failed{operation:setup}'].values.rate = 0.5;
  assert.match(smokeProblems(broken, 'staff_inbox')[0], /preparación/);
  assert.match(setupProblems(broken)[0], /preparación/);
  assert.deepEqual(setupProblems(FIXTURE), []);
});

test('la latencia no cuenta en el humo', () => {
  const slow = structuredClone(FIXTURE);
  slow.metrics['http_req_duration{operation:staff_inbox,phase:measure}'].values['p(95)'] = 99999;
  assert.deepEqual(smokeProblems(slow, 'staff_inbox'), []);
});
