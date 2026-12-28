// Verificación offline: no restaura, arranca servicios ni imprime configuración sensible.
import { execFileSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

export const DATASET_FINGERPRINT = '8ff0b4faa780df8c8d20f4352dfca22554bcc95ce55494033173d5ca2dee180f';
export const BASE_SHA = '0caed20e6d7322adeb5eec5608a46eb3f54c324b';
const protectedPaths = ['src', 'frontend', 'pom.xml', 'Dockerfile', 'docker-compose.yml', '.env.example', 'observability', 'scripts/volume-data'];
// Exp4 amplía EXPLAIN, no generate/restore/verify ni sus SQL. Fallar ante cualquier otro cambio de datos.
const analysisOnly = new Set(['README.md', 'explain.mjs', 'lib/explain.test.mjs', 'lib/query-indexes.mjs', 'lib/query-indexes.test.mjs']);
export function protectedChanges(paths) {
  return paths.filter(path => !path.startsWith('scripts/volume-data/')
    || !analysisOnly.has(path.slice('scripts/volume-data/'.length)));
}
const canonical = value => JSON.stringify(value && typeof value === 'object'
  ? Array.isArray(value) ? value.map(v => JSON.parse(canonical(v)))
    : Object.fromEntries(Object.keys(value).sort().map(k => [k, JSON.parse(canonical(value[k]))])) : value);
function equal(a, b, label) {
  if (a === undefined || b === undefined || canonical(a) !== canonical(b)) throw new Error('Unverified or changed: ' + label);
}
export function verifyMetadata(baseline, candidate) {
  equal(baseline.git?.sha, BASE_SHA, 'baseline SHA');
  equal(baseline.git?.dirty, false, 'baseline clean');
  equal(candidate.git?.dirty, false, 'candidate clean');
  equal(candidate.git?.tag, 'v0.2.1', 'candidate tag');
  if (!/^[a-f0-9]{40}$/.test(candidate.git?.sha ?? '')) throw new Error('Unverified candidate SHA');
  equal(baseline.kitVersion, '1.0.0', 'baseline kit');
  equal(candidate.kitVersion, '1.1.0', 'candidate kit');
  for (const meta of [baseline, candidate]) {
    equal(meta.dataset?.fingerprint, DATASET_FINGERPRINT, 'dataset fingerprint');
    equal(Number(meta.dataset?.size), 10000, 'dataset size');
    equal(Number(meta.dataset?.seed), 42, 'dataset seed');
    equal(String(meta.dataset?.scriptVersion), '2', 'dataset version');
    equal(meta.dataset?.referenceDate, '2026-11-01', 'dataset date');
  }
  for (const key of ['flywayVersion', 'tableCounts']) equal(baseline.dataset?.[key], candidate.dataset?.[key], 'dataset ' + key);
  equal(baseline.backend, candidate.backend, 'backend profiles/configuration');
  equal(baseline.sloVersion, candidate.sloVersion, 'SLO');
  equal(baseline.machine?.id, candidate.machine?.id, 'machine');
  for (const key of ['java', 'postgres', 'k6']) equal(baseline.versions?.[key], candidate.versions?.[key], 'version ' + key);
  for (const name of ['urbanpulse-backend', 'urbanpulse-db']) {
    equal(baseline.containers?.[name], candidate.containers?.[name], 'container ' + name);
    equal(candidate.containers[name].cpus, 2, 'CPU quota ' + name);
    equal(candidate.containers[name].memoryBytes, 2147483648, 'RAM quota ' + name);
  }
  return { metadataIdentity: true, configurationCoverage: 'Only recorded fields; also compare effective Compose locally' };
}
export function verifyCompose(baseline, candidate) {
  for (const name of ['backend', 'postgres']) {
    const a = baseline.services?.[name], b = candidate.services?.[name];
    if (!a || !b) throw new Error('Unverified Compose service');
    // Las rutas de build cambian entre worktrees; el entorno y los volúmenes de datos deben coincidir.
    for (const key of ['environment', 'cpus', 'mem_limit', 'command', 'entrypoint', 'image', 'healthcheck', 'volumes']) {
      equal(a[key] ?? null, b[key] ?? null, 'Compose ' + name + ' ' + key);
    }
  }
  return { effectiveComposeIdentity: true };
}
export function verifyGit(candidate = 'HEAD') {
  const git = args => execFileSync('git', args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();
  equal(git(['rev-parse', 'v0.2.0^{commit}']), BASE_SHA, 'frozen tag');
  const sha = git(['rev-parse', candidate + '^{commit}']);
  const changed = git(['diff', '--name-only', BASE_SHA, sha, '--', ...protectedPaths]);
  if (protectedChanges(changed.split('\n').filter(Boolean)).length) throw new Error('Protected application/dataset/configuration files changed');
  if (!git(['show', sha + ':scripts/performance/kit/version.mjs']).includes("KIT_VERSION = '1.1.0'")) {
    throw new Error('Unexpected candidate kit version');
  }
  return { baseSha: BASE_SHA, candidateSha: sha, protectedFilesIdentical: true, runtimeVerified: false };
}
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    const [mode, first, second] = process.argv.slice(2);
    let result;
    if (mode === 'git') result = verifyGit(first ?? 'HEAD');
    else if (['meta', 'compose'].includes(mode) && first && second) {
      const read = path => JSON.parse(readFileSync(path, 'utf8'));
      result = mode === 'meta' ? verifyMetadata(read(first), read(second)) : verifyCompose(read(first), read(second));
      if (mode === 'meta') equal(read(second).git.sha, verifyGit('v0.2.1').candidateSha, 'released candidate SHA');
    } else if (mode === 'compose-live' && first && second) {
      const readCompose = cwd => {
        try {
          return JSON.parse(execFileSync('docker', ['compose', '--profile', 'app', '--profile', 'observability',
            '--profile', 'loadtest', 'config', '--format', 'json'], { cwd, encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }));
        } catch { throw new Error('Unable to inspect effective Compose; verify local settings'); }
      };
      result = verifyCompose(readCompose(first), readCompose(second));
    } else throw new Error('Usage: reference.mjs git [ref] | meta baseline.json candidate.json | compose baseline.json candidate.json');
    console.log(JSON.stringify(result, null, 2));
  } catch (error) { console.error(error.message); process.exitCode = 2; }
}
