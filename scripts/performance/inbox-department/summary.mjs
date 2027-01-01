#!/usr/bin/env node
// Resume la medición en resumen.md: la mediana y el rango de las repeticiones, y los planes (spec search/019).
//   node summary.mjs <carpeta> <descripción de la medición>
import { readFileSync, writeFileSync } from 'node:fs';

const [dir, description] = process.argv.slice(2);
const [header, ...lines] = readFileSync(`${dir}/ejecuciones.csv`, 'utf8').trim().split('\n');
const names = header.split(',');
const rows = lines.map((line) => Object.fromEntries(line.split(',').map((value, i) => [names[i], value])));
const numbers = (group, column) => group.map((row) => Number(row[column])).sort((a, b) => a - b);

function cell(group, column) {
  const values = numbers(group, column);
  const middle = Math.floor(values.length / 2);
  const median = values.length % 2 ? values[middle] : (values[middle - 1] + values[middle]) / 2;
  const text = values[0] === values.at(-1) ? `${median}` : `${median} (${values[0]}–${values.at(-1)})`;
  return text.replaceAll('.', ',');
}

const CASES = {
  'operator-default': 'Operador, sin estados, página de 20',
  'operator-active': 'Operador, asignadas y en curso, página de 20',
  technician: 'Técnico, sin filtros, página de 20',
  'operator-100': 'Operador, sin estados, página de 100',
};
// El SLO de lectura del DD-007, en ms. Se cumple si lo cumplen todas las repeticiones
const SLO = { p50_ms: 200, p95_ms: 500, p99_ms: 1000 };
const COLUMNS = ['p50_ms', 'p95_ms', 'p99_ms', 'peticiones', 'fallos', 'incidencias'];

const out = ['# Bandeja por departamento, antes y después', '', description,
  'Cada cifra es la mediana (mínimo–máximo) de las repeticiones. SLO de lectura: p50 200 ms, p95 500 ms y p99 1.000 ms.', ''];
for (const size of new Set(rows.map((row) => row.tamano))) {
  out.push(`## ${Number(size).toLocaleString('es-ES', { useGrouping: 'always' })} incidencias`, '',
    '| Caso | Versión | p50, ms | p95, ms | p99, ms | Peticiones | Fallos | Incidencias por página | ¿Cumple el SLO? |',
    '|---|---|---|---|---|---|---|---|---|');
  for (const [name, title] of Object.entries(CASES)) {
    for (const [version, label] of [['before', 'antes'], ['after', 'después']]) {
      const group = rows.filter((row) => row.tamano === size && row.caso === name && row.version === version);
      const meets = Object.entries(SLO).every(([column, limit]) => numbers(group, column).at(-1) <= limit);
      out.push(`| ${title} | ${label} | ${COLUMNS.map((column) => cell(group, column)).join(' | ')} | ${meets ? 'sí' : 'no'} |`);
    }
  }
  out.push('', readFileSync(`${dir}/${size}/explain.md`, 'utf8'));
}
writeFileSync(`${dir}/resumen.md`, out.join('\n'));
console.log(out.join('\n'));
