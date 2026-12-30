// Experimento 2: solo ejecución; auth/HTTP/checks/SLO/resumen proceden del kit de Nacho (#338).
import exec from 'k6/execution';
import { sha256 } from 'k6/crypto';
import { config } from '../kit/config.js';
import { accountSet } from '../kit/accounts.mjs';
import { loginAll, tokenFor } from '../kit/auth.js';
import { incidentMap, createIncident } from '../kit/operations.js';
import { paced } from '../kit/pacing.js';
import { buildOptions } from '../kit/scenarios.mjs';
import { handleSummaryTo } from '../kit/summary.js';
import { capacityExecution } from './kit-execution.mjs';
import { createPayload, validateSamples } from './payloads.mjs';

const manifest = JSON.parse(open(`/scripts/${config.experiment}/operations.json`));
const profile = manifest.parameters.profile;
const operation = profile.operation === 'map' ? 'incident_map' : 'create_incident';
if (__ENV.OPERATION !== operation || config.accounts !== 'volume') throw new Error('Use declared operation and volume accounts');
const binding = capacityExecution(profile, { experiment: config.experiment, condition: config.condition, repetition: config.repetition });
export const options = buildOptions({ scenarios: binding.scenarios, operations: [operation], baseline: false });
// Los umbrales de cada meseta son los mismos del kit; se añade solo la identidad del escenario.
for (const level of binding.levels) {
  for (const [key, value] of Object.entries(options.thresholds)) {
    if (key.includes('phase:measure}') && !key.includes('scenario:')) {
      options.thresholds[key.slice(0, -1) + `,scenario:${level.scenario}}`] = value;
    }
  }
  // Fuerza las submétricas oficiales de contadores, sin convertir ningún descarte en SLO inventado.
  options.thresholds[`dropped_iterations{scenario:${level.scenario}}`] = ['count>=0'];
  options.thresholds[`iterations{scenario:${level.scenario}}`] = ['count>=0'];
}
options.thresholds['http_req_failed{operation:setup}'] = [{ threshold: 'rate==0', abortOnFail: false }];
const samples = profile.operation === 'create' ? JSON.parse(open(`/scripts/${config.experiment}/samples.json`)) : null;
const scenarioNames = Object.keys(binding.scenarios);
if (samples) {
  validateSamples(samples);
  if (sha256(JSON.stringify(samples), 'hex') !== manifest.parameters.samplesFingerprint) throw new Error('Write samples differ from recorded fingerprint');
  if (!Number.isSafeInteger(profile.samplesPerScenario) || profile.samplesPerScenario < 1
    || samples.length < profile.samplesPerScenario * scenarioNames.length) throw new Error('Insufficient disjoint write sample pool');
}
export function setup() {
  const role = profile.operation === 'map' ? 'operator' : 'citizen';
  return { tokens: loginAll(accountSet('volume', { [role]: binding.accountCount })) };
}
export function run(data) {
  const action = () => {
    if (profile.operation === 'map') return incidentMap(tokenFor(data.tokens, 'operator'), manifest.parameters.box, 500);
    const iteration = exec.scenario.iterationInTest;
    if (iteration >= profile.samplesPerScenario) exec.test.abort('Write sample partition exhausted: invalidate repetition');
    const index = scenarioNames.indexOf(exec.scenario.name) * profile.samplesPerScenario + iteration;
    return createIncident(tokenFor(data.tokens, 'citizen'), createPayload(samples, {
      runId: `r${config.repetition}`, scenarioId: exec.scenario.name, iteration: index }));
  };
  if (exec.scenario.name === 'capacity_warmup') paced(binding.warmupPacingSeconds, action);
  else if (profile.model === 'ramping-vus') paced(binding.pacingSeconds, action);
  else action();
}
export const handleSummary = handleSummaryTo(config.resultsDir);
