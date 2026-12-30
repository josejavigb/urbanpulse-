// meta.json de una repetición (spec shared/002, decisión 8): con qué versión, datos, máquina y parámetros se midió.
//
//   node scripts/performance/kit/meta.mjs start <meta.json> --experiment … --condition … --repetition … --run-id …
//        [--size 10000] [--database urbanpulse_bench] [--profiles dev,perf] [--params '{"vus":10}'] [--operations a,b]
//        [--accounts volume|dev] [--database-changes <prepared.json>]
//   node scripts/performance/kit/meta.mjs finish <meta.json>      → pone endedAt
//
// Lee git, dataset_info (con docker compose exec postgres psql), las versiones de k6, Java y PostgreSQL y los límites de
// los contenedores. Si no puede leer dataset_info, falla: la repetición no se mide (criterio 6). Nunca escribe tokens ni
// contraseñas.
import { execFileSync } from 'node:child_process';
import { createHash } from 'node:crypto';
import { readFileSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';
import { SLO_VERSION } from './slo.mjs';
import { KIT_VERSION } from './version.mjs';

export const META_SCHEMA = 1;

/** Arma meta.json a partir de lo ya leído. Puro. */
export function buildMeta({ run, git, dataset, versions, machine, containers, backend, parameters, startedAt, databaseChanges }) {
  if (!dataset || !dataset.fingerprint) {
    throw new Error('Falta dataset_info (o su huella): la base de mediciones no viene de una plantilla verificada de scripts/volume-data');
  }
  for (const field of ['experiment', 'condition', 'repetition', 'runId']) {
    if (run?.[field] === undefined || run[field] === '') throw new Error(`Falta ${field} en la repetición`);
  }
  return {
    schema: META_SCHEMA,
    kitVersion: KIT_VERSION,
    sloVersion: SLO_VERSION,
    runId: run.runId,
    experiment: run.experiment,
    condition: run.condition,
    repetition: Number(run.repetition),
    startedAt: toUtc(startedAt),
    endedAt: null,
    git,
    dataset,
    versions,
    machine,
    containers,
    backend,
    parameters,
    // Lo que la condición cambió en la base tras restaurarla (índices borrados, siembra de C5): solo si cambió algo
    ...(databaseChanges ? { databaseChanges } : {}),
  };
}

export function finishMeta(meta, endedAt) {
  return Object.assign({}, meta, { endedAt: toUtc(endedAt) });
}

function toUtc(date) {
  return new Date(date).toISOString();
}

/** dataset_info tal como lo deja scripts/volume-data, con los nombres del meta.json. */
export function datasetFrom(row, database) {
  if (!row) return null;
  return {
    database,
    template: `urbanpulse_ref_${row.size}`,
    size: row.size,
    seed: row.seed,
    referenceDate: row.reference_date,
    scriptVersion: row.script_version,
    flywayVersion: row.flyway_version,
    generatedAt: row.generated_at,
    verifiedAt: row.verified_at,
    fingerprint: row.fingerprint,
    tableCounts: row.table_counts,
  };
}

/** Identificador estable de la máquina, sin exponer su nombre: los 12 primeros caracteres del SHA-256. */
export function machineId(hostname, cpuModel) {
  return createHash('sha256').update(`${hostname}|${cpuModel}`).digest('hex').slice(0, 12);
}

// ---------------------------------------------------------------- lectura del entorno (no es pura)

function run(cmd, args, { optional = false } = {}) {
  try {
    return execFileSync(cmd, args, { encoding: 'utf8', stdio: ['ignore', 'pipe', 'pipe'] }).trim();
  } catch (e) {
    if (optional) return null;
    throw new Error(`Falló ${cmd} ${args.join(' ')}: ${e.stderr?.toString().trim() || e.message}`);
  }
}

function collect({ database, profiles, springApplicationJson }) {
  const describe = run('git', ['describe', '--tags', '--always', '--dirty'], { optional: true });
  const git = {
    sha: run('git', ['rev-parse', 'HEAD']),
    describe,
    tag: run('git', ['describe', '--tags', '--exact-match'], { optional: true }),
    dirty: run('git', ['status', '--porcelain'], { optional: true }) !== '',
  };
  const raw = run('docker', ['compose', 'exec', '-T', 'postgres', 'psql', '-U', process.env.DB_USER || 'urbanpulse', '-d', database,
    '-Atc', 'select row_to_json(d) from dataset_info d'], { optional: true });
  const dataset = datasetFrom(raw ? JSON.parse(raw) : null, database);
  const versions = {
    k6: run('docker', ['compose', '--profile', 'loadtest', 'run', '--rm', '--no-deps', '-e', 'K6_OUT=', 'k6', 'version'], { optional: true }),
    // java -version escribe en stderr
    java: run('docker', ['compose', 'exec', '-T', 'backend', 'sh', '-c', 'java -version 2>&1 | head -1'], { optional: true }),
    postgres: run('docker', ['compose', 'exec', '-T', 'postgres', 'psql', '-U', process.env.DB_USER || 'urbanpulse', '-Atc', 'show server_version'], { optional: true }),
    docker: run('docker', ['version', '--format', '{{.Server.Version}}'], { optional: true }),
  };
  const cpus = os.cpus();
  const machine = {
    id: machineId(os.hostname(), cpus[0]?.model ?? ''),
    os: `${os.type()} ${os.release()}`,
    arch: os.arch(),
    cpuModel: cpus[0]?.model ?? null,
    cpus: cpus.length,
    memoryBytes: os.totalmem(),
  };
  const containers = {};
  // k6 corre en un contenedor por operación, que aún no existe: su límite sale de la configuración de Compose
  const compose = run('docker', ['compose', '--profile', 'loadtest', 'config', '--format', 'json'], { optional: true });
  if (compose) {
    const k6 = JSON.parse(compose).services?.k6 ?? {};
    containers.k6 = { cpus: k6.cpus ? Number(k6.cpus) : 'sin límite', memoryBytes: k6.mem_limit ? Number(k6.mem_limit) : 'sin límite', image: k6.image };
  }
  for (const name of ['urbanpulse-backend', 'urbanpulse-db']) {
    const inspected = run('docker', ['inspect', name, '--format', '{{.HostConfig.NanoCpus}} {{.HostConfig.Memory}} {{.Config.Image}}'], { optional: true });
    if (!inspected) continue;
    const [nanoCpus, memory, image] = inspected.split(' ');
    containers[name] = { cpus: Number(nanoCpus) ? Number(nanoCpus) / 1e9 : 'sin límite', memoryBytes: Number(memory) || 'sin límite', image };
  }
  const backend = { profiles, springApplicationJson: springApplicationJson || null };
  return { git, dataset, versions, machine, containers, backend };
}

function main(argv) {
  const [command, file, ...rest] = argv;
  if (command === 'finish') {
    const meta = JSON.parse(readFileSync(file, 'utf8'));
    writeFileSync(file, `${JSON.stringify(finishMeta(meta, new Date()), null, 2)}\n`);
    return;
  }
  if (command !== 'start' || !file) throw new Error('Uso: meta.mjs start <meta.json> --experiment … | meta.mjs finish <meta.json>');
  const { values } = parseArgs({ args: rest, options: {
    experiment: { type: 'string' }, condition: { type: 'string' }, repetition: { type: 'string' }, 'run-id': { type: 'string' },
    size: { type: 'string', default: '10000' }, database: { type: 'string', default: 'urbanpulse_bench' },
    profiles: { type: 'string', default: 'dev,perf' }, params: { type: 'string', default: '{}' },
    operations: { type: 'string', default: '' }, 'spring-application-json': { type: 'string', default: '' },
    accounts: { type: 'string', default: 'volume' }, 'database-changes': { type: 'string', default: '' },
  } });
  const env = collect({ database: values.database, profiles: values.profiles, springApplicationJson: values['spring-application-json'] });
  const meta = buildMeta({
    run: { experiment: values.experiment, condition: values.condition, repetition: values.repetition, runId: values['run-id'] },
    ...env,
    parameters: Object.assign(JSON.parse(values.params), {
      size: Number(values.size), operations: values.operations ? values.operations.split(',') : [],
      // volume: una cuenta generada por VU; dev: las del perfil dev, compartidas (solo para ensayar)
      accounts: values.accounts }),
    startedAt: new Date(),
    databaseChanges: values['database-changes'] ? JSON.parse(readFileSync(values['database-changes'], 'utf8')).changes : undefined,
  });
  if (env.dataset.size !== Number(values.size)) {
    throw new Error(`La base ${values.database} tiene ${env.dataset.size} incidencias y se pidió --size ${values.size}`);
  }
  writeFileSync(file, `${JSON.stringify(meta, null, 2)}\n`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    main(process.argv.slice(2));
  } catch (e) {
    console.error(`meta.mjs: ${e.message}`);
    process.exit(1);
  }
}
