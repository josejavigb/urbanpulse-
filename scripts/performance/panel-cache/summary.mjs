#!/usr/bin/env node
// Resume ejecuciones.csv en resumen.md: la mediana y el rango de las repeticiones de cada caso (spec search/015).
//   node summary.mjs <carpeta> <descripción de la medición>
import { readFileSync, writeFileSync } from 'node:fs';

const [dir, description] = process.argv.slice(2);
const [header, ...lines] = readFileSync(`${dir}/ejecuciones.csv`, 'utf8').trim().split('\n');
const names = header.split(',');
const rows = lines.map((line) => Object.fromEntries(line.split(',').map((value, i) => [names[i], value])));

function median(sorted) {
  const middle = Math.floor(sorted.length / 2);
  return sorted.length % 2 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
}

function cell(group, column) {
  const values = group.filter((row) => row[column] !== '').map((row) => Number(row[column])).sort((a, b) => a - b);
  if (values.length === 0) return '';
  const value = Math.round(median(values) * 10) / 10;
  return values[0] === values.at(-1) ? `${value}` : `${value} (${values[0]}–${values.at(-1)})`;
}

const TITLES = {
  'operator-month': 'Operador, los mismos filtros, un mes',
  'operator-year': 'Operador, los mismos filtros, un año',
  'operator-distinct': 'Operador, filtros distintos',
  'technician-month': 'Técnico, un mes',
  'technician-year': 'Técnico, un año',
};
const COLUMNS = ['peticiones', 'fallos', 'p95_ms', 'p99_ms', 'calculos', 'consultas', 'ms_base', 'aciertos_pct', 'expulsiones'];

const out = ['# Indicadores del panel, sin caché y con ella', '', description,
  'Cada cifra es la mediana (mínimo–máximo) de las repeticiones.', ''];
for (const [name, title] of Object.entries(TITLES)) {
  const ofCase = rows.filter((row) => row.caso === name);
  if (ofCase.length === 0) continue;
  out.push(`## ${title}`, '',
    '| A la vez | Caché | Peticiones | Fallos | p95 ms | p99 ms | Cálculos | Consultas | ms de base | Aciertos % | Expulsiones |',
    '|---|---|---|---|---|---|---|---|---|---|---|');
  for (const vus of new Set(ofCase.map((row) => row.a_la_vez))) {
    for (const cache of ['off', 'on']) {
      const group = ofCase.filter((row) => row.a_la_vez === vus && row.cache === cache);
      out.push(`| ${vus} | ${cache === 'on' ? 'sí' : 'no'} | ${COLUMNS.map((column) => cell(group, column)).join(' | ')} |`);
    }
  }
  out.push('');
}
writeFileSync(`${dir}/resumen.md`, out.join('\n'));
console.log(out.join('\n'));
