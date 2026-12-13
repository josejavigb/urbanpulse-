// Lee resultados existentes; no ejecuta la campaña ni restaura una BD.
import { readFileSync } from 'node:fs';
import { resolve, dirname } from 'node:path';
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';
import { KIT_OPERATIONS, normalizeKitWindows, normalizeKitRun, evaluateCapacityLevels } from './kit-results.mjs';

const json = path => JSON.parse(readFileSync(path, 'utf8'));
export function analyzeFiles(argv) {
  const { positionals, values } = parseArgs({ args: argv, allowPositionals: true, options: {
    input: { type: 'string' }, meta: { type: 'string' }, summary: { type: 'string' },
    operation: { type: 'string' }, scenario: { type: 'string' }, 'measure-seconds': { type: 'string' },
  } });
  if (positionals.length !== 1 || !values.operation) throw new Error('Falta modo u operation oficial');
  const operation = values.operation;
  if (!Object.values(KIT_OPERATIONS).includes(operation)) throw new Error('operation: create_incident o incident_map');
  const run = (meta, summary, duration, scenario = values.scenario ?? null) => normalizeKitRun({ meta: json(meta), summary: json(summary),
    operation, scenario, measureSeconds: duration === undefined ? null : Number(duration) });
  switch (positionals[0]) {
    case 'windows': {
      if (!values.input) throw new Error('Falta --input windows.json');
      const windows = json(values.input);
      if (!Array.isArray(windows)) throw new Error('windows.json debe ser una lista');
      return normalizeKitWindows(windows.filter(w => w.operation === operation));
    }
    case 'run':
      if (!values.meta || !values.summary) throw new Error('Faltan --meta y --summary');
      return run(values.meta, values.summary, values['measure-seconds']);
    case 'capacity': {
      if (!values.input) throw new Error('Falta --input index.json');
      const root = dirname(resolve(values.input));
      const levels = json(values.input);
      if (!Array.isArray(levels)) throw new Error('index.json debe ser una lista');
      return evaluateCapacityLevels(levels.map(level => ({ load: level.load, loadUnit: level.loadUnit,
        runs: level.runs.map(r => run(resolve(root, r.meta), resolve(root, r.summary), r.measureSeconds, r.scenario ?? null)) })));
    }
    default: throw new Error('Modo esperado: windows, run o capacity');
  }
}
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try { process.stdout.write(JSON.stringify(analyzeFiles(process.argv.slice(2)), null, 2) + '\n'); }
  catch (error) { console.error(`kit-results: ${error.message}`); process.exitCode = 2; }
}
