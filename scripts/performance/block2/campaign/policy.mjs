import { createHash } from 'node:crypto';
export const POLICY = Object.freeze({ schema: 1, toolVersion: '1.0.0',
  sha: '9934ae72f2fc80cbfef73350340662218c8049c3', baseline: '0caed20e6d7322adeb5eec5608a46eb3f54c324b',
  kit: '1.1.0', dataset: '8ff0b4faa780df8c8d20f4352dfca22554bcc95ce55494033173d5ca2dee180f',
  pool: '49d8611eb6a672ab72f6c3ba1fd419c44ce5de3da0d3843cde7b81b3b490e00c',
  smallPool: '07772a87c415a28741c75a9893ec416a4f15a9ee7868186b0ad24b1725c3c2de',
  photoVolume: 'urbanpulse_exp2_v020_photos', project: 'urbanpulse-exp2-v020',
  k6Memory: 4294967296, appMemory: 2147483648, cpus: 2,
  availableMinimum: 512 * 1024 ** 2, memoryFraction: .95, sustainedMs: 60000,
  maximumGapMs: 30000, pollMs: 5000, hostPollMs: 10000,
});
export const MATRIX = Object.freeze(['create-closed', 'create-fixed', 'create-fixed-20', 'create-fixed-40',
  'create-ramping', 'map-closed', 'map-fixed-40', 'map-fixed-80', 'map-fixed-160', 'map-fixed-320', 'map-ramping'].map(name => ({
  name, operation: name.startsWith('create') ? 'create_incident' : 'incident_map',
  condition: `official-${name.startsWith('create-fixed') ? 'create-fixed' : name.startsWith('map-fixed') ? 'map-fixed' : name}-v021`,
})));
export function fail(code) { throw new Error(code); }
export function assertIdentity({ sha, kit, dirty }) {
  if (sha !== POLICY.sha || kit !== POLICY.kit || dirty !== false) fail('FROZEN_IDENTITY');
}
const canonical = v => Array.isArray(v) ? v.map(canonical) : v && typeof v === 'object'
  ? Object.fromEntries(Object.keys(v).sort().map(k => [k, canonical(v[k])])) : v;
export const fingerprint = v => createHash('sha256').update(JSON.stringify(canonical(v))).digest('hex');
export const hashBytes = v => createHash('sha256').update(v).digest('hex');
