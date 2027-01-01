#!/usr/bin/env node
// EXPLAIN (ANALYZE, BUFFERS) de la consulta de antes y de las nuevas (spec search/019): mediana de tres ejecuciones, tras
// una de calentamiento. El SQL es el que genera Hibernate.
//   node explain.mjs <contenedor> <base> <id del departamento> <carpeta>
import { execFileSync } from 'node:child_process';
import { readFileSync, writeFileSync } from 'node:fs';
import { join } from 'node:path';
import { measureSql, parseRuns, summarize } from '../../volume-data/lib/explain.mjs';
import { expandInLists, SQL_FILES_DIR } from '../../volume-data/visible-among-cost.mjs';

const [container, database, departmentId, dir] = process.argv.slice(2);
const psql = (sql) => execFileSync('docker', ['exec', '-i', container, 'psql', '-X', '-q', '-At', '-v', 'ON_ERROR_STOP=1',
  '-U', 'postgres', '-d', database], { input: sql, encoding: 'utf8', maxBuffer: 1 << 28 });

const BEFORE = `select a1_0.incident_id from assignments a1_0
  where a1_0.department_id=$1 and a1_0.ended_at is null order by a1_0.incident_id`;
const AMONG = readFileSync(join(SQL_FILES_DIR, 'v1-visible-among-assignments.sql'), 'utf8').trim();
const EXISTS = `select a1_0.id from assignments a1_0
  where a1_0.department_id in ($1) and a1_0.ended_at is null fetch first $2 rows only`;

const bigint = (value) => ({ type: 'bigint', value });

// Un lote como los que lee la bandeja, en su orden y con incidencias de varios departamentos
const batch = (size) => psql(`select id from incidents where status in ('ASSIGNED', 'IN_PROGRESS')
  order by priority_rank, created_at, id limit ${size};`).split('\n').filter(Boolean);

const department = bigint(departmentId);
const among = (size) => {
  const ids = batch(size);
  return { sql: expandInLists(AMONG, [ids.length, 1]).sql, params: [...ids.map(bigint), department] };
};
const queries = {
  'Antes: todos los ids del departamento': { sql: BEFORE, params: [department] },
  'Ahora: un lote de 20': among(20),
  'Ahora: un lote de 100': among(100),
  'Ahora: ¿tiene algo? Sí': { sql: EXISTS, params: [department, bigint(1)] },
  'Ahora: ¿tiene algo? No': { sql: EXISTS, params: [bigint(-1), bigint(1)] },
};

// Los nodos de lectura del plan, con su índice: en un Bitmap Heap Scan, el índice está en su nodo hijo
const scans = (plan) => [
  ...(plan['Node Type'].endsWith('Scan') ? [plan['Node Type'] + (plan['Index Name'] ? ` (${plan['Index Name']})` : '')] : []),
  ...(plan.Plans ?? []).flatMap(scans),
];
const number = (value) => String(value).replace('.', ',');

const plans = {};
const lines = ['| Consulta | Plan | Ejecución, ms | Planificación, ms | Filas | Bloques leídos | Lectura |',
  '|---|---|---:|---:|---:|---:|---|'];
for (const [name, { sql, params }] of Object.entries(queries)) {
  for (const [mode, label] of [['custom', 'a medida'], ['generic', 'genérico']]) {
    const result = summarize(parseRuns(psql(measureSql({}, mode, sql, params))));
    plans[`${name} (${label})`] = result;
    lines.push(`| ${name} | ${label} | ${number(result.executionMs)} | ${number(result.planningMs)} | ${result.rows} | ${
      result.sharedHit + result.sharedRead} | ${scans(result.plan).join(', ')} |`);
  }
}
writeFileSync(join(dir, 'explain.json'), JSON.stringify(plans, null, 1));
writeFileSync(join(dir, 'explain.md'), `${lines.join('\n')}\n`);
console.log(lines.join('\n'));
