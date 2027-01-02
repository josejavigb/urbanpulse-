import { test } from 'node:test';
import assert from 'node:assert/strict';
import { mkdtempSync, writeFileSync, readFileSync, rmSync, mkdirSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { archive, verifyArchive, scanText } from './archive.mjs';
test('copia íntegra, hashes relativos, corrupción y destino existente', () => {
  const root = mkdtempSync(join(tmpdir(), 'archive-'));
  try {
    const src = join(root, 'originales con espacios'), dest = join(root, 'E archivo'); mkdirSync(src);
    writeFileSync(join(src, 'summary.json'), '{}');
    archive(src, dest); verifyArchive(dest);
    assert.equal(readFileSync(join(src, 'summary.json'), 'utf8'), '{}');
    assert.throws(() => archive(src, dest));
    writeFileSync(join(dest, 'summary.json'), 'cambiado');
    assert.throws(() => verifyArchive(dest), /ARCHIVE/);
  } finally { rmSync(root, { recursive: true, force: true }); }
});
test('el filtro de evidencia no acepta claves ni tokens en logs', () => {
  assert.throws(() => scanText('eyJabc123.abcdef123.abcdef123'), /PRIVATE/);
  assert.throws(() => scanText('JWT_SECRET=valor'), /PRIVATE/);
  assert.doesNotThrow(() => scanText('SLO no cumplido; dropped_iterations=30'));
});
