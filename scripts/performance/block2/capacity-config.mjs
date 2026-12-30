// Genera solo la configuración del experimento para el runner común. No arranca servicios ni mide.
import { readFileSync } from 'node:fs';
import { createHash } from 'node:crypto';
import { fileURLToPath } from 'node:url';
import { capacityExecution } from './kit-execution.mjs';
import { validateSamples } from './payloads.mjs';
export function capacityConfig(profile, samples = null, condition = 'base') {
  if (typeof condition !== 'string' || !/^[a-zA-Z0-9][a-zA-Z0-9_-]*$/.test(condition)) {
    throw new TypeError('Invalid condition: use letters, numbers, hyphens or underscores, starting with a letter or number');
  }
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
    profile, capacity: { levels: binding.levels, vuBudget: binding.budget,
      accounts: { role: profile.operation === 'map' ? 'operator' : 'citizen',
        count: binding.accountCount, shared: binding.accountsShared } },
    samplesFingerprint: samples ? createHash('sha256').update(JSON.stringify(samples)).digest('hex') : null,
    box: { minLatitude: 36.4713, maxLatitude: 36.9713, minLongitude: -4.6714, maxLongitude: -4.1714 },
  }, conditions: { [condition]: { operations: [operation], springApplicationJson: '', histograms: true } } };
}
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    const args = process.argv.slice(2);
    let condition = 'base';
    const index = args.indexOf('--condition');
    if (index !== -1) {
      if (!args[index + 1]) throw new Error('Missing condition name');
      condition = args[index + 1];
      args.splice(index, 2);
    }
    if (args.length < 1 || args.length > 2 || args.some(arg => arg.startsWith('--'))) {
      throw new Error('Usage: capacity-config.mjs profile.json [samples.json] [--condition name]');
    }
    const read = path => JSON.parse(readFileSync(path, 'utf8'));
    console.log(JSON.stringify(capacityConfig(read(args[0]), args[1] ? read(args[1]) : null, condition), null, 2));
  } catch (error) { console.error(error.message); process.exitCode = 2; }
}
