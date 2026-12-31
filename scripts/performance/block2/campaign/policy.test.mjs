import { test } from 'node:test';
import assert from 'node:assert/strict';
import { MATRIX, POLICY, assertIdentity, fingerprint } from './policy.mjs';
test('once tandas, altas primero, tres repeticiones y cuentas separadas de VUs', () => {
  assert.equal(MATRIX.length, 11);
  assert.ok(MATRIX.slice(0, 5).every(b => b.operation === 'create_incident'));
  assert.equal(MATRIX.reduce(n => n + 3, 0), 33);
  assert.equal(MATRIX.filter(b => b.condition === 'official-map-fixed-v021').length, 4);
  assert.equal(POLICY.k6Memory, 4294967296);
});
test('identidad se comprueba sin imprimir valores sensibles', () => {
  assertIdentity({ sha: POLICY.sha, kit: '1.1.0', dirty: false });
  for (const change of [{ sha: 'secreto' }, { kit: 'nuevo' }, { dirty: true }])
    assert.throws(() => assertIdentity({ sha: POLICY.sha, kit: '1.1.0', dirty: false, ...change }), e => !e.message.includes('secreto'));
  assert.equal(fingerprint({ a: 1, b: 2 }), fingerprint({ b: 2, a: 1 }));
});
