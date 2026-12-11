import { test } from 'node:test';
import assert from 'node:assert/strict';
import { DEV_PASSWORD, accountFor, accountSet, volumeEmail } from './accounts.mjs';

test('correo de un usuario generado por la carga por SQL', () => {
  assert.equal(volumeEmail('citizen', 1), 'carga-citizen-0000001@volumen.urbanpulse.invalid');
  assert.equal(volumeEmail('operator', 10), 'carga-operator-0000010@volumen.urbanpulse.invalid');
  assert.throws(() => volumeEmail('admin', 1), /Rol sin usuarios generados/);
  assert.throws(() => volumeEmail('citizen', 0), /no válido/);
});

test('volume: diez ciudadanos y diez operadores generados, con la contraseña del perfil dev', () => {
  const set = accountSet('volume');
  assert.equal(set.citizen.length, 10);
  assert.equal(set.operator.length, 10);
  assert.equal(set.citizen[9].email, 'carga-citizen-0000010@volumen.urbanpulse.invalid');
  assert.ok([...set.citizen, ...set.operator].every(a => a.password === DEV_PASSWORD));
});

test('dev: las cuentas del perfil dev', () => {
  const set = accountSet('dev');
  assert.deepEqual(set.citizen.map(a => a.email), ['ciudadano@urbanpulse.dev']);
  assert.equal(set.operator.length, 4);
});

test('cada VU toma su cuenta, y vuelve a empezar si hay más VUs que cuentas', () => {
  const list = ['a', 'b', 'c'];
  assert.equal(accountFor(list, 1), 'a');
  assert.equal(accountFor(list, 3), 'c');
  assert.equal(accountFor(list, 4), 'a');
  assert.throws(() => accountFor([], 1), /No hay cuentas/);
  assert.throws(() => accountFor(list, 0), /no válido/);
});

test('un conjunto desconocido es un error', () => {
  assert.throws(() => accountSet('demo'), /Conjunto de cuentas desconocido/);
});
