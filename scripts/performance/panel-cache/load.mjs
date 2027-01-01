#!/usr/bin/env node
// Escribe el SQL que carga las incidencias, con los guiones de volume-data y su semilla (spec search/015).
//   node load.mjs <tamaño>
import { readFile } from 'node:fs/promises';
import { join } from 'node:path';
import { DEFAULTS } from '../../volume-data/lib/args.mjs';
import { loadSql, SQL_DIR } from '../../volume-data/lib/template.mjs';

const { seed, referenceDate } = DEFAULTS;
const tables = await readFile(join(SQL_DIR, '00-dataset-info.sql'), 'utf8');
process.stdout.write(`${tables}\n${await loadSql({ size: Number(process.argv[2]), seed, referenceDate })}`);
