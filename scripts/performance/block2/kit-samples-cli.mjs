// Usa el lector y estimador oficiales del kit sobre muestras reales, enlazadas al manifiesto de escenarios.
import { readFileSync } from 'node:fs';
import { parseArgs } from 'node:util';
import { capacityExecution, bindKitPoints } from './kit-execution.mjs';
import { normalizeKitWindows } from './kit-results.mjs';
try {
  const { values } = parseArgs({ options: { samples: { type: 'string' }, config: { type: 'string' } } });
  if (!values.samples || !values.config) throw new Error('Required: --samples samples.json.gz --config operations.json');
  const manifest = JSON.parse(readFileSync(values.config, 'utf8'));
  const { readPoints, computeWindows } = await import('../kit/windows.mjs');
  const { scenarios } = capacityExecution(manifest.parameters.profile);
  const points = bindKitPoints(await readPoints(values.samples), scenarios);
  console.log(JSON.stringify(normalizeKitWindows(computeWindows(points)), null, 2));
} catch (error) { console.error(`kit-samples: ${error.message}`); process.exitCode = 2; }
