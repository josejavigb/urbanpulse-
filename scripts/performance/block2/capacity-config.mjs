// Genera solo la configuración del experimento para el runner común. No arranca servicios ni mide.
import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { capacityExecution } from './kit-execution.mjs';
import { validateSamples } from './payloads.mjs';
export function capacityConfig(profile, samples = null) {
  const binding = capacityExecution(profile);
  if (profile.operation === 'create') {
    validateSamples(samples);
    if (!Number.isSafeInteger(profile.samplesPerScenario) || profile.samplesPerScenario < 1
      || samples.length < profile.samplesPerScenario * Object.keys(binding.scenarios).length) {
      throw new TypeError('Insufficient disjoint write sample pool');
    }
  }
  const operation = profile.operation === 'map' ? 'incident_map' : 'create_incident';
  return { script: '../block2/capacity.js', order: [operation], parameters: {
    profile, capacity: { levels: binding.levels },
    samplesFingerprint: samples ? createHash('sha256').update(JSON.stringify(samples)).digest('hex') : null,
    box: { minLatitude: 36.4713, maxLatitude: 36.9713, minLongitude: -4.6714, maxLongitude: -4.1714 },
  }, conditions: { base: { operations: [operation], springApplicationJson: '', histograms: true } } };
}
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    if (!process.argv[2]) throw new Error('Usage: capacity-config.mjs profile.json [samples.json]');
    const read = path => JSON.parse(readFileSync(path, 'utf8'));
    console.log(JSON.stringify(capacityConfig(read(process.argv[2]), process.argv[3] ? read(process.argv[3]) : null), null, 2));
  } catch (error) { console.error(error.message); process.exitCode = 2; }
}
