import { existsSync, mkdirSync, openSync, writeFileSync, fsyncSync, closeSync, renameSync, readFileSync, unlinkSync } from 'node:fs';
import { join } from 'node:path';
import { randomUUID } from 'node:crypto';
import { hostname } from 'node:os';
import { fingerprint, fail } from './policy.mjs';
export function atomicJSON(file, value) {
  const tmp = file + '.' + randomUUID() + '.tmp';
  const fd = openSync(tmp, 'wx', 0o600);
  try { writeFileSync(fd, JSON.stringify(value, null, 2) + '\n'); fsyncSync(fd); } finally { closeSync(fd); }
  renameSync(tmp, file);
}
export const saveState = (dir, state) => atomicJSON(join(dir, 'state.json'), state);
export function readState(dir) {
  const file = join(dir, 'state.json');
  if (!existsSync(file)) return null;
  try { const s = JSON.parse(readFileSync(file, 'utf8')); if (s.schema !== 1 || !s.fingerprint || !s.batches) fail('STATE'); return s; }
  catch { fail('STATE_CORRUPT'); }
}
export function lock(dir) {
  mkdirSync(dir, { recursive: true });
  const file = join(dir, 'campaign.lock'), owner = { pid: process.pid, host: fingerprint(hostname()), nonce: randomUUID() };
  if (existsSync(file)) {
    let old; try { old = JSON.parse(readFileSync(file)); } catch { fail('LOCK_CORRUPT'); }
    if (old.host !== owner.host || !Number.isSafeInteger(old.pid) || old.pid < 1) fail('LOCK_OWNER');
    try { process.kill(old.pid, 0); fail('LOCK_ACTIVE'); }
    catch (e) { if (e.code !== 'ESRCH') throw e; }
    unlinkSync(file);
  }
  const fd = openSync(file, 'wx', 0o600); writeFileSync(fd, JSON.stringify(owner)); closeSync(fd);
  return () => { if (JSON.parse(readFileSync(file)).nonce !== owner.nonce) fail('LOCK_CHANGED'); unlinkSync(file); };
}
