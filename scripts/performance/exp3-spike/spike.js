// Experimento 3: pico de altas mientras se consulta el mapa, y recuperación (#239; search/009 y DD-007, 7.2).
//
//   run.sh exp3-spike 1 --condition control   altas con pico y mapa a su tasa base
//   run.sh exp3-spike 1 --condition mixed     las mismas altas y el mapa también con pico
//
// Una sola ejecución de k6 con las dos operaciones a la vez: un calentamiento corto y después, por operación, un
// ramping-arrival-rate con cinco fases (base, subida, pico, bajada y recuperación). Las tasas y las duraciones están en
// operations.json; la fase de cada muestra se saca del calendario al analizar (block2/spike-report.mjs).
import exec from 'k6/execution';
import { accountSet } from '../kit/accounts.mjs';
import { loginAll, tokenFor } from '../kit/auth.js';
import { config } from '../kit/config.js';
import { activeCategoryIds, createIncident, incidentMap } from '../kit/operations.js';
import { paced } from '../kit/pacing.js';
import { buildOptions } from '../kit/scenarios.mjs';
import { handleSummaryTo } from '../kit/summary.js';
import { MALAGA_BOX, MAP_LIMIT, SPIKE_OPERATIONS, VOLUME_ACCOUNTS, incidentPayload, spikeExecution }
  from '../block2/spike-execution.mjs';

const manifest = JSON.parse(open(`/scripts/${config.experiment}/operations.json`));
if (__ENV.OPERATION !== 'spike') throw new Error(`OPERATION no válida: "${__ENV.OPERATION}" (este script solo mide spike)`);
// Con las cuentas del perfil dev, compartidas, la medida no vale (spec shared/002, decisión 12)
if (config.accounts !== 'volume') throw new Error('El experimento 3 se mide con ACCOUNTS=volume');

const execution = spikeExecution(manifest.parameters.profile, config.condition,
  { experiment: config.experiment, condition: config.condition, repetition: config.repetition });
const operations = Object.values(SPIKE_OPERATIONS);

export const options = buildOptions({ scenarios: execution.scenarios, operations, baseline: false });
// El pico se evalúa por fases y ventanas al analizar, no con un umbral sobre toda la ejecución (DD-007, 7.2). Estos
// umbrales no deciden nada: solo obligan a k6 a dejar en summary.json cada operación y los contadores de cada escenario.
options.thresholds = { 'http_req_failed{operation:setup}': [{ threshold: 'rate==0', abortOnFail: false }] };
for (const operation of operations) {
  options.thresholds[`http_req_duration{operation:${operation},phase:timeline}`] = ['max>=0'];
  options.thresholds[`http_req_failed{operation:${operation},phase:timeline}`] = ['rate>=0'];
  options.thresholds[`checks{operation:${operation},phase:timeline}`] = ['rate>=0'];
}
for (const scenario of Object.keys(execution.scenarios)) {
  options.thresholds[`dropped_iterations{scenario:${scenario}}`] = ['count>=0'];
  options.thresholds[`iterations{scenario:${scenario}}`] = ['count>=0'];
}

export function setup() {
  const tokens = loginAll(accountSet('volume', { citizen: VOLUME_ACCOUNTS.create, operator: VOLUME_ACCOUNTS.map }));
  return { tokens, categories: activeCategoryIds() };
}

function createOne(data) {
  // Índice único en toda la repetición: el calentamiento usa las primeras posiciones y las fases, las siguientes
  const n = execution.createOffsets[exec.scenario.name] + exec.scenario.iterationInTest;
  if (n >= execution.createUpperBound) {
    exec.test.abort(`Se han programado más altas (${n}) de las previstas (${execution.createUpperBound}): no vale como medida`);
  }
  createIncident(tokenFor(data.tokens, 'citizen'), incidentPayload(data.categories, n));
}

function readMap(data) {
  incidentMap(tokenFor(data.tokens, 'operator'), MALAGA_BOX, MAP_LIMIT);
}

export function run(data) {
  const action = exec.scenario.name.startsWith('creates') ? createOne : readMap;
  // El calentamiento es un bucle cerrado de 1 VU: una iteración por segundo, como el experimento 1
  if (exec.scenario.name.endsWith('_warmup')) paced(1, () => action(data));
  else action(data);
}

export const handleSummary = handleSummaryTo(config.resultsDir);
