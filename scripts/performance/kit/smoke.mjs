// Comprobación del humo del kit en el CI (spec shared/002, decisión 15 y criterio 13).
//
//   node scripts/performance/kit/smoke.mjs <carpeta con una subcarpeta por operación>
//
// En el humo los umbrales de latencia son informativos (el runner del CI no es la máquina de medición): falla solo si
// alguna operación tiene errores HTTP (5xx o de red) o fallos funcionales, si falta su resumen o si la preparación tuvo
// algún error. El 404 a propósito de la preparación no cuenta (criterio 2).
import { existsSync, readFileSync } from 'node:fs';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';
import { submetric } from './slo.mjs';

/** Problemas del resumen de una operación del humo. Puro. */
export function smokeProblems(summary, operation) {
  if (!summary) return [`${operation}: no hay summary.json`];
  const problems = [];
  const values = name => summary.metrics?.[name]?.values;
  const duration = values(submetric('http_req_duration', operation));
  if (!duration?.count) problems.push(`${operation}: ninguna petición medida`);
  const failed = values(submetric('http_req_failed', operation));
  if (!failed || failed.rate > 0) problems.push(`${operation}: errores HTTP (${failed ? `${(failed.rate * 100).toFixed(1)} %` : 'sin datos'})`);
  const checks = values(submetric('checks', operation));
  if (!checks || checks.rate < 1) problems.push(`${operation}: fallos funcionales (${checks ? checks.fails : 'sin datos'})`);
  const setup = values('http_req_failed{operation:setup}');
  if (setup && setup.rate > 0) problems.push(`${operation}: errores HTTP en la preparación`);
  return problems;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const [dir, ...operations] = process.argv.slice(2);
  const ops = operations.length ? operations
    : JSON.parse(readFileSync(new URL('../exp1-baseline/operations.json', import.meta.url), 'utf8')).order;
  const problems = ops.flatMap(op => {
    const file = join(dir, op, 'summary.json');
    return smokeProblems(existsSync(file) ? JSON.parse(readFileSync(file, 'utf8')) : null, op);
  });
  if (problems.length) {
    console.error(problems.join('\n'));
    process.exit(1);
  }
  console.log(`Humo del kit en verde: ${ops.length} operaciones sin errores ni fallos funcionales`);
}
