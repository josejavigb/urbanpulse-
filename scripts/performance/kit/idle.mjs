// Espera al reposo antes de medir (spec shared/002, decisión 9; DD-007, "Contrato del kit"): el backend está arriba, no
// queda trabajo pendiente en el registro de eventos y no hay peticiones en curso, según Prometheus.
//
//   node scripts/performance/kit/idle.mjs [--prometheus http://127.0.0.1:9090] [--since <epoch s>] [--timeout 300]
//
// Prometheus lee cada 15 s y OutboxMetrics refresca sus gauges cada 15 s. Para no dar por bueno un dato viejo, solo
// cuentan las lecturas de Prometheus tomadas al menos `--refresh` segundos después de --since, y hacen falta dos
// lecturas seguidas (de dos scrapes distintos) en reposo. Sin reposo en --timeout segundos, sale con 1 y dice por qué.
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';

export const QUERIES = Object.freeze({
  up: 'up{job="backend"}',
  upTimestamp: 'timestamp(up{job="backend"})',
  pending: 'sum(sli_outbox_pending{job="backend"})',
  pendingByListener: 'sli_outbox_pending{job="backend"} > 0',
  active: 'sum(http_server_requests_active_seconds_gcount{job="backend"})',
});

/**
 * Decide si una lectura de Prometheus está en reposo. Puro. `pending` y `active` son null cuando no hay serie: el gauge
 * del registro de eventos solo existe cuando algún listener ha tenido publicaciones pendientes desde el arranque, y el
 * de peticiones en curso, cuando ha llegado alguna; con una lectura reciente del backend, no haber serie es cero.
 */
export function assessIdle({ up, upTimestamp, pending, active, pendingListeners = [] }, { since, refreshSeconds = 15 }) {
  if (up === null || up === undefined) return { idle: false, reason: 'Prometheus no tiene el backend (¿perfil observability levantado?)' };
  if (up !== 1) return { idle: false, reason: 'el backend no responde a Prometheus' };
  if (upTimestamp < since + refreshSeconds) return { idle: false, reason: 'esperando una lectura reciente de Prometheus' };
  if ((pending ?? 0) > 0) {
    const who = pendingListeners.length ? ` (${pendingListeners.join(', ')})` : '';
    return { idle: false, reason: `quedan ${pending} publicaciones pendientes en el registro de eventos${who}` };
  }
  if ((active ?? 0) > 0) return { idle: false, reason: `hay ${active} peticiones en curso` };
  return { idle: true, reason: 'en reposo' };
}

/** Lleva la cuenta de lecturas en reposo seguidas de scrapes distintos. Puro. */
export function nextStreak(streak, assessment, upTimestamp) {
  if (!assessment.idle) return { count: 0, lastTimestamp: null };
  if (streak.lastTimestamp === upTimestamp) return streak;
  return { count: streak.count + 1, lastTimestamp: upTimestamp };
}

async function scalar(prometheus, query) {
  const url = `${prometheus}/api/v1/query?query=${encodeURIComponent(query)}`;
  const response = await fetch(url);
  if (!response.ok) throw new Error(`Prometheus respondió ${response.status} a ${query}`);
  const body = await response.json();
  const result = body.data?.result ?? [];
  return result.length === 0 ? null : Number(result[0].value[1]);
}

async function listeners(prometheus) {
  const url = `${prometheus}/api/v1/query?query=${encodeURIComponent(QUERIES.pendingByListener)}`;
  const body = await (await fetch(url)).json();
  return (body.data?.result ?? []).map(r => `${r.metric.listener}=${r.value[1]}`);
}

async function main() {
  const { values } = parseArgs({ options: {
    prometheus: { type: 'string', default: process.env.PROMETHEUS_URL || 'http://127.0.0.1:9090' },
    since: { type: 'string', default: String(Math.floor(Date.now() / 1000)) },
    timeout: { type: 'string', default: '300' },
    refresh: { type: 'string', default: '15' },
  } });
  const since = Number(values.since);
  const deadline = Date.now() + Number(values.timeout) * 1000;
  let streak = { count: 0, lastTimestamp: null };
  let last = 'sin lecturas';
  while (Date.now() < deadline) {
    let reading;
    try {
      reading = {
        up: await scalar(values.prometheus, QUERIES.up),
        upTimestamp: await scalar(values.prometheus, QUERIES.upTimestamp),
        pending: await scalar(values.prometheus, QUERIES.pending),
        active: await scalar(values.prometheus, QUERIES.active),
      };
      if ((reading.pending ?? 0) > 0) reading.pendingListeners = await listeners(values.prometheus);
    } catch (e) {
      last = `no se pudo preguntar a Prometheus en ${values.prometheus}: ${e.message}`;
      await new Promise(r => setTimeout(r, 3000));
      continue;
    }
    const assessment = assessIdle(reading, { since, refreshSeconds: Number(values.refresh) });
    streak = nextStreak(streak, assessment, reading.upTimestamp);
    last = assessment.reason;
    if (streak.count >= 2) {
      console.log('Reposo: backend arriba, sin publicaciones pendientes ni peticiones en curso');
      return 0;
    }
    await new Promise(r => setTimeout(r, 3000));
  }
  console.error(`Sin reposo en ${values.timeout} s: ${last}`);
  return 1;
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  process.exit(await main());
}
