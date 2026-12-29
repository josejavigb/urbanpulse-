// Experimento 3 (pico de altas, #239): tabla de las dos condiciones a partir de sus repeticiones.
//
//   node scripts/performance/block2/spike-report.mjs <results/exp3-spike/control> <results/exp3-spike/mixed> [--json out.json]
//
// Cada carpeta de repetición tiene su meta.json y spike/samples.json.gz (run.sh). Por operación y fase, la mediana con
// el mínimo y el máximo entre repeticiones (nunca la media de percentiles, DD-007), y por repetición la vuelta a los SLO
// y la recuperación HTTP. Si las repeticiones no son comparables (código, datos, kit, máquina…), lo dice y no da tabla.
import { existsSync, readdirSync, readFileSync, statSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';
import { summarizeRepetitions } from './analysis.mjs';
import { analyzeRepetition } from './spike-analysis.mjs';
import { SPIKE_PHASES, spikeExecution } from './spike-execution.mjs';
import { COMPARABLE, comparabilityProblems } from '../kit/report.mjs';
import { readPoints } from '../kit/windows.mjs';

const OPERATIONS = Object.freeze({ create: 'Altas (create_incident)', map: 'Mapa (incident_map)' });
const STATS = Object.freeze([['p50Ms', 'p50'], ['p95Ms', 'p95'], ['p99Ms', 'p99'], ['throughputRps', 'pet./s'],
  ['errorRate', 'errores'], ['droppedIterations', 'descartes']]);

const present = v => typeof v === 'string' && v.trim() !== '';
const instant = v => present(v) && Number.isFinite(Date.parse(v));
const positive = v => Number.isFinite(v) && v > 0;

/**
 * Lo que tiene que traer el meta.json de una repetición para que cuente: terminada, con código limpio, datos
 * verificados, máquina y versiones (los mismos requisitos que el adaptador del experimento 2, kit-results.mjs). Un
 * campo que falta no se da por igual en todas: sin él no se acredita de dónde sale la medida. Puro.
 */
export function metaProblems(meta) {
  const missing = [];
  if (meta?.schema !== 1) missing.push('schema');
  for (const field of ['kitVersion', 'sloVersion', 'runId', 'experiment', 'condition']) if (!present(meta?.[field])) missing.push(field);
  if (!Number.isSafeInteger(Number(meta?.repetition)) || Number(meta?.repetition) < 1) missing.push('repetition');
  if (!instant(meta?.startedAt)) missing.push('startedAt');
  if (!instant(meta?.endedAt)) missing.push('endedAt (repetición sin terminar)');
  else if (instant(meta?.startedAt) && Date.parse(meta.endedAt) <= Date.parse(meta.startedAt)) missing.push('endedAt anterior al inicio');
  if (!/^[a-f\d]{40}$/.test(meta?.git?.sha ?? '')) missing.push('git.sha');
  if (meta?.git?.dirty !== false) missing.push('git.dirty (código con cambios sin commit)');
  if (!/^[a-f\d]{64}$/.test(meta?.dataset?.fingerprint ?? '')) missing.push('dataset.fingerprint');
  if (!instant(meta?.dataset?.verifiedAt)) missing.push('dataset.verifiedAt');
  if (!present(meta?.machine?.id)) missing.push('machine.id');
  if (!positive(meta?.machine?.cpus)) missing.push('machine.cpus');
  if (!positive(meta?.machine?.memoryBytes)) missing.push('machine.memoryBytes');
  for (const k of ['k6', 'java', 'postgres']) if (!present(meta?.versions?.[k])) missing.push(`versions.${k}`);
  if (!meta?.containers) missing.push('containers');
  if (!meta?.backend) missing.push('backend');
  if (meta?.parameters?.accounts !== 'volume') missing.push('parameters.accounts=volume');
  if (!meta?.parameters?.profile || !meta?.parameters?.analysis) missing.push('parameters.profile/analysis');
  return missing;
}

/** Problemas que impiden comparar control y mixto: lo mismo que entre repeticiones, salvo la condición. Puro. */
export function crossProblems(control, mixed) {
  const problems = [];
  for (const [label, read] of Object.entries(COMPARABLE)) {
    if (label === 'condición') continue;
    const values = new Set([...control, ...mixed].map(r => JSON.stringify(read(r.meta) ?? null)));
    if (values.size > 1) problems.push(`${label} distinto entre control y mixto`);
  }
  return problems;
}

const format = (key, v) => {
  if (v === null || v === undefined) return '—';
  if (key === 'errorRate') return `${(v * 100).toFixed(2)} %`;
  if (key === 'droppedIterations') return String(Math.round(v));
  if (key === 'throughputRps') return v.toFixed(1);
  return `${v.toFixed(0)} ms`;
};

function cell(key, runs, operation, phase) {
  const summary = summarizeRepetitions(runs.map(r => r.analysis.byPhase[operation][phase][key] ?? null));
  if (summary.status !== 'complete') return 'no verificable';
  return `${format(key, summary.median)} [${format(key, summary.min)}–${format(key, summary.max)}]`;
}

function recoveryText(result) {
  if (result.status === 'observed') return `${result.fromPeakEndSeconds} s tras el pico`;
  if (result.status === 'neverBroken') return 'no se incumplen';
  if (result.status === 'notObserved') return `no en ${result.censoredAtSeconds} s`;
  return 'no verificable';
}

/** La tabla en Markdown. `conditions` = { control: [{ meta, analysis }], mixed: [...] }. Puro. */
export function buildReport(conditions, { repetitions = 3 } = {}) {
  const lines = ['# Experimento 3 · Pico de altas', ''];
  const problems = [];
  for (const [name, runs] of Object.entries(conditions)) {
    if (runs.length < repetitions) problems.push(`${name}: ${runs.length} repeticiones de ${repetitions}`);
    for (const r of runs) {
      const missing = metaProblems(r.meta);
      if (missing.length) problems.push(`${name}, ${r.meta?.runId ?? 'sin runId'}: falta o no vale ${missing.join(', ')}`);
    }
    const reps = runs.map(r => String(r.meta?.repetition));
    if (new Set(reps).size !== reps.length) problems.push(`${name}: número de repetición repetido`);
    problems.push(...comparabilityProblems(runs).map(p => `${name}: ${p}`));
  }
  const runIds = Object.values(conditions).flat().map(r => r.meta?.runId).filter(present);
  if (new Set(runIds).size !== runIds.length) problems.push('runId repetido: la misma repetición no puede contar dos veces');
  problems.push(...crossProblems(conditions.control, conditions.mixed));
  if (problems.length) {
    lines.push('**No comparable**, no se da tabla:', '', ...problems.map(p => `- ${p}`), '');
    return { text: lines.join('\n'), problems };
  }
  const meta = conditions.control[0].meta;
  lines.push(`Código ${meta.git?.sha ?? '—'} · datos ${meta.dataset?.fingerprint ?? '—'} · kit ${meta.kitVersion ?? '—'}. ` +
    'Mediana [mínimo–máximo] entre repeticiones; cada valor se calcula con las muestras de su fase.', '');
  for (const [operation, title] of Object.entries(OPERATIONS)) {
    lines.push(`## ${title}`, '', '| Fase | Condición | ' + STATS.map(([, l]) => l).join(' | ') + ' |',
      '|---|---|' + STATS.map(() => '---').join('|') + '|');
    for (const phase of SPIKE_PHASES) {
      for (const [name, runs] of Object.entries(conditions)) {
        lines.push(`| ${phase} | ${name} | ${STATS.map(([key]) => cell(key, runs, operation, phase)).join(' | ')} |`);
      }
    }
    lines.push('');
  }
  lines.push('## Recuperación por repetición', '', '| Condición | Repetición | Vuelta a los SLO | Recuperación HTTP | Recuperación completa |',
    '|---|---|---|---|---|');
  for (const [name, runs] of Object.entries(conditions)) {
    for (const r of [...runs].sort((a, b) => Number(a.meta.repetition) - Number(b.meta.repetition))) {
      const { recovery, sloReturn } = r.analysis;
      lines.push(`| ${name} | ${r.meta.repetition} | ${recoveryText(sloReturn)} | ${recoveryText(recovery.http)} | ` +
        `${recovery.full.status === 'observed' ? recoveryText(recovery.full) : 'no verificable con k6: ver Grafana (registro de eventos)'} |`);
    }
  }
  lines.push('');
  return { text: lines.join('\n'), problems };
}

function repetitionsOf(dir, condition) {
  if (!existsSync(dir)) throw new Error(`No existe ${dir}`);
  return readdirSync(dir).map(name => join(dir, name)).filter(path => statSync(path).isDirectory()).map(path => {
    const meta = JSON.parse(readFileSync(join(path, 'meta.json'), 'utf8'));
    if (meta.condition !== condition) throw new Error(`${path} es de la condición ${meta.condition}, no de ${condition}`);
    return { path, meta };
  });
}

async function main(argv) {
  const { values, positionals } = parseArgs({ args: argv, allowPositionals: true, options: { json: { type: 'string' } } });
  if (positionals.length !== 2) throw new Error('Uso: spike-report.mjs <carpeta de control> <carpeta de mixto> [--json salida.json]');
  const conditions = {};
  for (const [condition, dir] of [['control', positionals[0]], ['mixed', positionals[1]]]) {
    conditions[condition] = [];
    for (const { path, meta } of repetitionsOf(dir, condition)) {
      const { timeline } = spikeExecution(meta.parameters.profile, condition);
      const points = await readPoints(join(path, 'spike', 'samples.json.gz'));
      conditions[condition].push({ meta, analysis: analyzeRepetition(points, timeline, meta.parameters.analysis) });
    }
  }
  const report = buildReport(conditions);
  process.stdout.write(`${report.text}\n`);
  if (values.json) writeFileSync(values.json, `${JSON.stringify(conditions, null, 2)}\n`);
  if (report.problems.length) process.exitCode = 1;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main(process.argv.slice(2)).catch(e => {
    console.error(`spike-report.mjs: ${e.message}`);
    process.exit(1);
  });
}
