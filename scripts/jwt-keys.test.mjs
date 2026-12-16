// Generador del par de claves del token (spec identity/015, criterios 12 y 13).
import { test } from 'node:test';
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { createPrivateKey, createPublicKey, sign, verify } from 'node:crypto';
import { mkdtempSync, rmSync, symlinkSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const script = fileURLToPath(new URL('./jwt-keys.mjs', import.meta.url));

function run() {
  const result = spawnSync(process.execPath, [script], { encoding: 'utf8' });
  assert.equal(result.status, 0, result.stderr);
  return result.stdout;
}

function parse(output) {
  return Object.fromEntries(output.trimEnd().split('\n').map(line => {
    const index = line.indexOf('=');
    return [line.slice(0, index), line.slice(index + 1)];
  }));
}

test('escribe dos líneas para .env, cada clave en Base64 en una sola línea', () => {
  const output = run();
  const lines = output.trimEnd().split('\n');

  assert.equal(lines.length, 2);
  assert.match(lines[0], /^JWT_PRIVATE_KEY=[A-Za-z0-9+/]+=*$/);
  assert.match(lines[1], /^JWT_PUBLIC_KEY=[A-Za-z0-9+/]+=*$/);
});

test('el par es RSA de 2048 bits y firma y verifica', () => {
  const keys = parse(run());
  const privateKey = createPrivateKey({ key: Buffer.from(keys.JWT_PRIVATE_KEY, 'base64'), format: 'der', type: 'pkcs8' });
  const publicKey = createPublicKey({ key: Buffer.from(keys.JWT_PUBLIC_KEY, 'base64'), format: 'der', type: 'spki' });

  assert.equal(privateKey.asymmetricKeyType, 'rsa');
  assert.equal(publicKey.asymmetricKeyDetails.modulusLength, 2048);
  const data = Buffer.from('urbanpulse');
  assert.ok(verify('sha256', data, publicKey, sign('sha256', data, privateKey)));
});

test('cada ejecución da un par nuevo', () => {
  assert.notEqual(parse(run()).JWT_PRIVATE_KEY, parse(run()).JWT_PRIVATE_KEY);
});

test('al importarlo no escribe nada', () => {
  const result = spawnSync(process.execPath, ['--input-type=module', '-e', `await import(${JSON.stringify(new URL('./jwt-keys.mjs', import.meta.url).href)})`], { encoding: 'utf8' });
  assert.equal(result.status, 0, result.stderr);
  assert.equal(result.stdout, '');
});

test('funciona también invocado por un enlace simbólico', () => {
  const dir = mkdtempSync(join(tmpdir(), 'jwt-keys-'));
  try {
    const link = join(dir, 'jwt-keys.mjs');
    symlinkSync(script, link);
    const result = spawnSync(process.execPath, [link], { encoding: 'utf8' });
    assert.equal(result.status, 0, result.stderr);
    assert.match(result.stdout, /^JWT_PRIVATE_KEY=.+\nJWT_PUBLIC_KEY=.+\n$/);
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
});
