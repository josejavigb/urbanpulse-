import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

// run.sh antes de tocar Docker: lee la condición y comprueba el entorno. Estas pruebas no necesitan Docker ni k6.
const SCRIPT = fileURLToPath(new URL('./run.sh', import.meta.url));
const SOURCE = readFileSync(SCRIPT, 'utf8');
const bash = spawnSync('bash', ['-c', 'echo ok'], { encoding: 'utf8' });
const hasBash = bash.status === 0 && bash.stdout.trim() === 'ok';
const run = args => {
  const env = { ...process.env };
  delete env.JWT_SECRET;
  return spawnSync('bash', [SCRIPT, ...args], { encoding: 'utf8', env });
};

test('la sintaxis de run.sh es válida', { skip: !hasBash }, () => {
  const result = spawnSync('bash', ['-n', SCRIPT], { encoding: 'utf8' });
  assert.equal(result.status, 0, result.stderr);
});

test('exporta MSYS_NO_PATHCONV=1 antes de llamar a docker, para Git Bash en Windows', () => {
  const export1 = SOURCE.indexOf('export MSYS_NO_PATHCONV=1');
  assert.ok(export1 > 0);
  const firstDocker = SOURCE.search(/^[^#\n]*docker compose/m); // la primera línea de código, no de comentario
  assert.ok(export1 < firstDocker, 'tiene que ir antes de la primera llamada a docker');
});

test('las condiciones del experimento 4 se leen enteras: llega a pedir JWT_SECRET', { skip: !hasBash }, () => {
  for (const condition of ['base', 'sin-indices']) {
    const result = run(['exp4-volume', '1', '--condition', condition]);
    assert.equal(result.status, 1);
    assert.match(result.stderr, /exporta JWT_SECRET/);
  }
});

test('una condición desconocida se rechaza al leer operations.json', { skip: !hasBash }, () => {
  const result = run(['exp4-volume', '1', '--condition', 'otra']);
  assert.equal(result.status, 1);
  assert.match(result.stderr, /Condición desconocida: otra \(base, sin-indices\)/);
});

test('el experimento 1 sigue leyéndose igual: sin los campos nuevos, llega a pedir JWT_SECRET', { skip: !hasBash }, () => {
  for (const condition of ['base', 'sin-histogramas']) {
    const result = run(['exp1-baseline', '1', '--condition', condition]);
    assert.equal(result.status, 1);
    assert.match(result.stderr, /exporta JWT_SECRET/);
  }
  const config = JSON.parse(readFileSync(new URL('./exp1-baseline/operations.json', import.meta.url), 'utf8'));
  for (const condition of Object.values(config.conditions)) {
    assert.equal(condition.dropQueryIndexes, undefined);
    assert.equal(condition.seedC5, undefined);
  }
});

test('el paso de preparación solo corre si la condición pide algo', () => {
  assert.match(SOURCE, /\[\[ "\$DROP_INDEXES" == true \]\] && PREPARE_ARGS\+=\(--drop-indexes\)/);
  assert.match(SOURCE, /if \[\[ \$\{#PREPARE_ARGS\[@\]\} -gt 0 \]\]; then/);
});
