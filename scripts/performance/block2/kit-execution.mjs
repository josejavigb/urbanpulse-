// Enlace del perfil aprobado con las etiquetas del kit. No sustituye buildOptions, auth, runner ni restauración.
import { buildScenarioPlan } from './scenarios.mjs';
const names = { create: 'create_incident', map: 'incident_map' };
// Los contadores del ejecutor de k6 traen scenario, pero no siempre sus etiquetas personalizadas.
// Solo se completan con el manifiesto declarado; nunca se infiere carga desde la latencia o la hora.
export function bindKitPoints(points, scenarios) {
  return points.map(p => {
    if (p.tags?.operation === 'setup') return p;
    const declared = scenarios[p.tags?.scenario]?.tags;
    if (!declared) throw new TypeError('Unknown scenario in raw samples');
    for (const [key, value] of Object.entries(declared)) {
      if (p.tags?.[key] !== undefined && p.tags[key] !== value) throw new TypeError('Contradictory scenario tag');
    }
    return { ...p, tags: { ...declared, ...p.tags } };
  });
}
export function capacityExecution(profile, tags = {}) {
  if (profile?.experiment !== 2) throw new TypeError('Only capacity belongs to this adapter');
  const plan = buildScenarioPlan(profile);
  const original = plan.scenarios.capacity;
  const budget = profile.model === 'ramping-vus'
    ? Math.max(profile.startVUs, ...profile.stages.map(s => s.target)) : profile.maxVUs;
  if (profile.operation === 'create' && budget > 50) throw new TypeError('Insufficient distinct volume accounts');
  const accountCount = profile.operation === 'map' ? Math.min(budget, 10) : budget;
  const warmup = profile.warmupSeconds ?? 30;
  if (!Number.isSafeInteger(warmup) || warmup < 0) throw new TypeError('Invalid warmup');
  let elapsed = warmup ? warmup + profile.gracefulStopSeconds : 0;
  let previous = profile.startVUs ?? profile.startRate ?? profile.rate;
  const scenarios = {}, levels = [];
  if (warmup) scenarios.capacity_warmup = { executor: 'constant-vus', vus: 1, duration: `${warmup}s`, startTime: '0s',
    gracefulStop: original.gracefulStop, exec: 'run', tags: { ...tags, operation: names[profile.operation],
      phase: 'warmup', stable: 'false', load: '1', load_unit: 'vus' } };
  for (const [index, w] of plan.windows.entries()) {
    const stable = profile.model === 'constant-arrival-rate' || profile.stages[index].kind === 'hold';
    const name = `capacity_${index}_${stable ? 'measure' : 'ramp'}`;
    const seconds = w.endSeconds - w.startSeconds;
    const common = { exec: 'run', startTime: `${elapsed}s`, gracefulStop: original.gracefulStop,
      tags: { ...tags, operation: names[profile.operation], phase: stable ? 'measure' : 'ramp',
        load: String(w.target), load_unit: profile.model === 'ramping-vus' ? 'vus' : 'iterations/s', stable: String(stable) } };
    let s;
    if (profile.model === 'ramping-vus') {
      s = stable ? { ...common, executor: 'constant-vus', vus: w.target, duration: `${seconds}s` }
        : { ...common, executor: 'ramping-vus', startVUs: previous,
          stages: [{ duration: `${seconds}s`, target: w.target }], gracefulRampDown: '0s' };
    } else {
      const resources = { preAllocatedVUs: profile.preAllocatedVUs, maxVUs: profile.maxVUs, timeUnit: '1s' };
      s = stable ? { ...common, ...resources, executor: 'constant-arrival-rate', rate: w.target, duration: `${seconds}s` }
        : { ...common, ...resources, executor: 'ramping-arrival-rate', startRate: previous,
          stages: [{ duration: `${seconds}s`, target: w.target }] };
    }
    scenarios[name] = s;
    if (stable) levels.push({ scenario: name, load: w.target, loadUnit: s.tags.load_unit, measureSeconds: seconds });
    elapsed += seconds + profile.gracefulStopSeconds;
    previous = w.target;
  }
  if (elapsed > 3000) throw new TypeError('Kit JWT horizon: maximum 50 minutes');
  return { scenarios, levels, budget, accountCount, accountsShared: budget > accountCount,
    pacingSeconds: profile.pacingSeconds ?? 0,
    warmupPacingSeconds: profile.pacingSeconds ?? 1 };
}
