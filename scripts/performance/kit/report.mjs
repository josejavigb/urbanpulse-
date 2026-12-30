// Tabla de una condición a partir de sus repeticiones (spec shared/002, decisión 14; DD-007, 7.2).
//
//   node scripts/performance/kit/report.mjs <results/<experimento>/<condición>> [--repetitions 3] [--compare <otra condición>]
//
// Por operación: la mediana, el mínimo y el máximo entre repeticiones de p50, p95 y p99 de la fase de medida (sacados de
// summary.json, la fuente oficial), las peticiones por segundo, los errores HTTP, los fallos funcionales y si cada
// repetición cumple su SLO. Nunca promedia percentiles: la mediana de tres p95 no es un p95 global (DD-007). Si falta
// alguna repetición o no hay muestras, la operación sale "no verificable". Con --compare, la comprobación de RQ-06: la
// diferencia de p95 entre las dos condiciones frente al rango entre repeticiones.
import { existsSync, readdirSync, readFileSync, statSync } from 'node:fs';
import { join, basename } from 'node:path';
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';
import { OPERATIONS, sloFor, submetric, VOLUME_OPERATIONS } from './slo.mjs';
import { seconds } from './scenarios.mjs';

/** Lo que interesa de un summary.json para una operación. Puro. */
export function extract(summary, operation) {
  const metric = name => summary.metrics?.[submetric(name, operation)];
  const duration = metric('http_req_duration');
  if (!duration || !duration.values?.count) return null;
  // Sin la métrica de errores, la de checks o los umbrales de las tres, la repetición no acredita su SLO: lo que falta
  // no es cero ni cumplimiento (revisión de Juanjo en #338)
  const required = ['http_req_duration', 'http_req_failed', 'checks'];
  const missing = required.filter(name => !metric(name)?.values || Object.keys(metric(name)?.thresholds ?? {}).length === 0);
  const thresholds = required.flatMap(name => Object.values(metric(name)?.thresholds ?? {}));
  return {
    p50: duration.values.med,
    p95: duration.values['p(95)'],
    p99: duration.values['p(99)'],
    count: duration.values.count,
    errorRate: metric('http_req_failed')?.values?.rate ?? null,
    functionalFailures: metric('checks')?.values?.fails ?? null,
    missing,
    sloOk: missing.length ? null : thresholds.every(t => t.ok),
  };
}

/** Lo que tiene que coincidir entre repeticiones para poder juntarlas, sacado de meta.json. */
export const COMPARABLE = Object.freeze({
  experimento: m => m.experiment,
  condición: m => m.condition,
  código: m => m.git?.sha,
  'cambios sin subir': m => m.git?.dirty,
  datos: m => m.dataset?.fingerprint,
  'versión del kit': m => m.kitVersion,
  'versión de los SLO': m => m.sloVersion,
  cuentas: m => m.parameters?.accounts,
  parámetros: m => JSON.stringify(Object.assign({}, m.parameters, { operations: undefined })),
  'perfiles del backend': m => m.backend?.profiles,
  'configuración del backend': m => m.backend?.springApplicationJson ?? null,
  máquina: m => m.machine?.id,
});

/**
 * Problemas que impiden juntar unas repeticiones: números de repetición repetidos o que faltan, o un contexto distinto
 * (código, datos, cuentas, configuración…). Puro. Sin problemas, devuelve [].
 */
export function comparabilityProblems(reps) {
  const metas = reps.map(r => r.meta);
  if (metas.some(m => !m)) return ['hay repeticiones sin meta.json'];
  const problems = [];
  const numbers = metas.map(m => m.repetition);
  if (new Set(numbers).size !== numbers.length) problems.push(`números de repetición repetidos (${numbers.join(', ')})`);
  for (const [label, read] of Object.entries(COMPARABLE)) {
    const values = new Set(metas.map(m => JSON.stringify(read(m) ?? null)));
    if (values.size > 1) problems.push(`${label} distinto entre repeticiones`);
  }
  if (metas.some(m => m.git?.dirty)) problems.push('alguna repetición se midió con cambios sin subir');
  return problems;
}

const median = values => {
  const s = [...values].sort((a, b) => a - b);
  const m = Math.floor(s.length / 2);
  return s.length % 2 ? s[m] : (s[m - 1] + s[m]) / 2;
};

/** Resume una operación a lo largo de sus repeticiones. Puro. `runs` = [{ repetition, data|null, measureSeconds }]. */
export function summarize(operation, runs, expected, problems = []) {
  const ok = runs.filter(r => r.data);
  const stat = key => {
    const values = ok.map(r => r.data[key]);
    return values.length ? { median: median(values), min: Math.min(...values), max: Math.max(...values) } : null;
  };
  return {
    operation,
    slo: sloFor(operation).latency,
    repetitions: ok.length,
    verifiable: problems.length === 0 && ok.length >= expected && ok.every(r => r.data.count > 0 && r.data.missing.length === 0),
    p50: stat('p50'),
    p95: stat('p95'),
    p99: stat('p99'),
    // Sin la duración de la medida en meta.json no se sabe el ritmo: no se supone
    rps: ok.length && ok.every(r => r.measureSeconds) ? median(ok.map(r => r.data.count / r.measureSeconds)) : null,
    errorRate: ok.length && ok.every(r => r.data.errorRate !== null) ? Math.max(...ok.map(r => r.data.errorRate)) : null,
    functionalFailures: ok.length && ok.every(r => r.data.functionalFailures !== null)
      ? ok.reduce((s, r) => s + r.data.functionalFailures, 0) : null,
    sloByRepetition: runs.map(r => {
      if (!r.data) return 'falta';
      if (r.data.sloOk === null) return `no verificable (falta ${r.data.missing.join(', ')})`;
      return r.data.sloOk ? 'cumple' : 'no cumple';
    }),
  };
}

/** RQ-06: ¿la diferencia de p95 entre condiciones queda dentro del rango entre repeticiones? Puro. */
export function compareP95(a, b) {
  if (!a?.p95 || !b?.p95 || !a.verifiable || !b.verifiable) return { operation: a?.operation ?? b?.operation, verdict: 'no verificable' };
  const diff = b.p95.median - a.p95.median;
  const range = Math.max(a.p95.max - a.p95.min, b.p95.max - b.p95.min);
  return { operation: a.operation, diff, range, verdict: Math.abs(diff) <= range ? 'dentro del rango' : 'fuera del rango' };
}

function loadCondition(dir) {
  const reps = readdirSync(dir).filter(d => statSync(join(dir, d)).isDirectory()).sort();
  return reps.map(name => {
    const metaFile = join(dir, name, 'meta.json');
    const meta = existsSync(metaFile) ? JSON.parse(readFileSync(metaFile, 'utf8')) : null;
    const summaries = {};
    for (const op of [...Object.keys(OPERATIONS), ...Object.keys(VOLUME_OPERATIONS)]) {
      const file = join(dir, name, op, 'summary.json');
      if (existsSync(file)) summaries[op] = JSON.parse(readFileSync(file, 'utf8'));
    }
    return { name, meta, summaries };
  });
}

/** Resúmenes por operación de una condición ya cargada. Puro. */
export function summarizeCondition(reps, expected) {
  const problems = comparabilityProblems(reps);
  const operations = [...new Set(reps.flatMap(r => [...(r.meta?.parameters?.operations ?? []), ...Object.keys(r.summaries)]))];
  return operations.map(op => summarize(op, reps.map(r => ({
    repetition: r.meta?.repetition,
    data: r.summaries[op] ? extract(r.summaries[op], op) : null,
    measureSeconds: r.meta?.parameters?.measure ? seconds(r.meta.parameters.measure) : null,
  })), expected, problems));
}

const ms = x => (x === null || x === undefined ? '—' : x.toFixed(1));
const cell = s => (s ? `${ms(s.median)} [${ms(s.min)}–${ms(s.max)}]` : '—');
const pct = x => (x === null || x === undefined ? '—' : `${(x * 100).toFixed(2)} %`);

/** Separa las repeticiones terminadas (meta.json con endedAt) de las que se interrumpieron. Puro. */
export function completed(reps) {
  return { done: reps.filter(r => r.meta?.endedAt), aborted: reps.filter(r => !r.meta?.endedAt) };
}

/** La tabla en Markdown. Puro. */
export function renderMarkdown({ condition, reps, rows, comparison, aborted = [] }) {
  const metas = reps.map(r => r.meta).filter(Boolean);
  const distinct = key => [...new Set(metas.map(key))];
  const lines = [];
  lines.push(`### ${condition}`, '');
  if (metas.length) {
    const m = metas[0];
    lines.push(`- Código: ${distinct(x => x.git?.tag || x.git?.describe || x.git?.sha).join(', ')}${distinct(x => x.git?.dirty).includes(true) ? ' (con cambios sin subir)' : ''}`);
    lines.push(`- Datos: ${m.dataset?.size} incidencias, huella ${distinct(x => x.dataset?.fingerprint?.slice(0, 12)).join(', ')}`);
    lines.push(`- Kit ${distinct(x => x.kitVersion).join(', ')}, SLO del ${distinct(x => x.sloVersion).join(', ')}, ${m.versions?.k6?.split(' (')[0] ?? 'k6'}`);
    lines.push(`- Máquina ${distinct(x => x.machine?.id).join(', ')} (${m.machine?.cpus} CPU, ${Math.round((m.machine?.memoryBytes ?? 0) / 2 ** 30)} GiB), perfiles ${m.backend?.profiles}`);
    lines.push(`- Repeticiones: ${reps.map(r => r.name).join(', ')}`);
    if (aborted.length) lines.push(`- Descartadas por no terminar: ${aborted.map(r => r.name).join(', ')}`);
    const problems = comparabilityProblems(reps);
    if (problems.length) {
      lines.push(`- **Atención: estas repeticiones no se pueden juntar** (${problems.join('; ')}). Ninguna operación es verificable.`);
    }
    lines.push('');
  }
  lines.push('Mediana de las repeticiones y, entre corchetes, mínimo y máximo, en ms. Fase de medida.', '');
  lines.push('| Operación | SLO p50 / p95 / p99 | p50 | p95 | p99 | pet./s | Errores HTTP | Fallos funcionales | SLO por repetición |');
  lines.push('|---|---|---|---|---|---|---|---|---|');
  for (const r of rows) {
    const name = r.verifiable ? `\`${r.operation}\`` : `\`${r.operation}\` (no verificable)`;
    lines.push(`| ${name} | ${r.slo.p50} / ${r.slo.p95} / ${r.slo.p99} | ${cell(r.p50)} | ${cell(r.p95)} | ${cell(r.p99)} | ` +
      `${r.rps === null ? '—' : r.rps.toFixed(2)} | ${pct(r.errorRate)} | ${r.functionalFailures ?? '—'} | ${r.sloByRepetition.join(', ')} |`);
  }
  if (comparison) {
    lines.push('', `#### RQ-06: ${comparison.against} frente a ${condition}`, '');
    lines.push('| Operación | Diferencia de p95 (ms) | Rango entre repeticiones (ms) | Resultado |', '|---|---|---|---|');
    for (const c of comparison.rows) {
      lines.push(`| \`${c.operation}\` | ${c.diff === undefined ? '—' : c.diff.toFixed(1)} | ${c.range === undefined ? '—' : c.range.toFixed(1)} | ${c.verdict} |`);
    }
  }
  return `${lines.join('\n')}\n`;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const { values, positionals } = parseArgs({ allowPositionals: true, options: {
    repetitions: { type: 'string', default: '3' }, compare: { type: 'string' },
  } });
  if (positionals.length !== 1) {
    console.error('Uso: report.mjs <results/<experimento>/<condición>> [--repetitions 3] [--compare <otra condición>]');
    process.exit(2);
  }
  const expected = Number(values.repetitions);
  const { done: reps, aborted } = completed(loadCondition(positionals[0]));
  const rows = summarizeCondition(reps, expected);
  let comparison;
  if (values.compare) {
    const other = summarizeCondition(completed(loadCondition(values.compare)).done, expected);
    comparison = { against: basename(values.compare), rows: other.map(o => compareP95(rows.find(r => r.operation === o.operation), o)) };
  }
  process.stdout.write(renderMarkdown({ condition: basename(positionals[0]), reps, rows, comparison, aborted }));
}
