// Fases, opciones y resumen del kit (spec shared/002, decisiones 2, 5 y 6). Módulo puro: lo importan k6 y Node.
import { thresholdsFor } from './slo.mjs';

/** Etiquetas de sistema de k6 que se conservan: todas las útiles menos url (lleva ids; riesgo R-3) y vu/iter. */
export const SYSTEM_TAGS = Object.freeze(['status', 'method', 'name', 'group', 'check', 'error', 'error_code',
  'scenario', 'expected_response', 'proto', 'tls_version']);

/** Estadísticas del resumen: med es el p50 (DD-007, "Contrato del kit"). */
export const SUMMARY_TREND_STATS = Object.freeze(['med', 'p(95)', 'p(99)', 'avg', 'min', 'max', 'count']);

/** Tiempo que se deja a las iteraciones en curso al acabar una fase antes de empezar la siguiente. */
export const PHASE_GAP_SECONDS = 2;

/** '30s', '2m', '1m30s' o un número de segundos → segundos. */
export function seconds(duration) {
  if (typeof duration === 'number') return duration;
  const match = /^(?:(\d+)h)?(?:(\d+)m)?(?:(\d+)s)?$/.exec(duration ?? '');
  if (!match || match.slice(1).every(x => x === undefined)) throw new Error(`Duración no válida: ${duration}`);
  return Number(match[1] ?? 0) * 3600 + Number(match[2] ?? 0) * 60 + Number(match[3] ?? 0);
}

/**
 * Dos escenarios constant-vus para una operación: calentamiento (phase=warmup) y medida (phase=measure), que empieza
 * cuando acaba el primero. Sin calentamiento (warmup = 0), solo la medida. `tags` lleva experiment, condition y
 * repetition; operation la pone cada petición.
 */
export function phased(operation, { vus, warmup = '30s', measure = '2m', exec, tags = {}, startAt = 0 }) {
  if (!exec) throw new Error(`Falta exec para ${operation}`);
  const warmupSeconds = seconds(warmup);
  const scenario = (phase, start, duration) => ({
    executor: 'constant-vus', vus, duration: `${duration}s`, startTime: `${start}s`, gracefulStop: `${PHASE_GAP_SECONDS}s`,
    exec, tags: Object.assign({}, tags, { phase }),
  });
  const scenarios = {};
  let start = startAt;
  if (warmupSeconds > 0) {
    scenarios[`${operation}_warmup`] = scenario('warmup', start, warmupSeconds);
    start += warmupSeconds + PHASE_GAP_SECONDS;
  }
  scenarios[`${operation}_measure`] = scenario('measure', start, seconds(measure));
  return scenarios;
}

/**
 * Duración máxima de una ejecución de k6: los tokens de setup() duran 1 h (JwtTokenService) y el kit no los renueva.
 * Un experimento que necesite más, la añade al kit (renovación con operation=setup, fuera de la medida; decisión 4).
 */
export const MAX_TEST_SECONDS = 50 * 60;

/**
 * Lo que dura un escenario: su duración o, en los ejecutores con etapas (ramping-vus, ramping-arrival-rate), la suma de
 * sus stages; más el margen de parada (y el de bajada de ramping-vus). Puro.
 */
export function scenarioSeconds(s) {
  const body = Array.isArray(s.stages) ? s.stages.reduce((sum, stage) => sum + seconds(stage.duration), 0) : seconds(s.duration ?? 0);
  return body + seconds(s.gracefulStop ?? '30s') + (s.executor === 'ramping-vus' ? seconds(s.gracefulRampDown ?? '30s') : 0);
}

/** Lo que dura una ejecución con estos escenarios: el final más tardío (inicio + duración del escenario). Puro. */
export function testSeconds(scenarios) {
  return Math.max(0, ...Object.values(scenarios).map(s => seconds(s.startTime ?? 0) + scenarioSeconds(s)));
}

/** Opciones de k6 de un experimento: escenarios, umbrales de los SLO, estadísticas del resumen y etiquetas de sistema. */
export function buildOptions({ scenarios, operations, baseline = true }) {
  if (testSeconds(scenarios) > MAX_TEST_SECONDS) {
    throw new Error(`La prueba dura ${testSeconds(scenarios)} s y los tokens caducan a la hora: el kit admite hasta ` +
      `${MAX_TEST_SECONDS} s. Divide la ejecución o añade la renovación de tokens al kit (spec shared/002, decisión 4)`);
  }
  return {
    scenarios,
    thresholds: thresholdsFor(operations, { baseline }),
    summaryTrendStats: [...SUMMARY_TREND_STATS],
    systemTags: [...SYSTEM_TAGS],
    setupTimeout: '5m',
  };
}

const JWT = /eyJ[\w-]{5,}\.[\w-]{5,}\.[\w-]{5,}/;

/** Lo que se escribe en summary.json: el resumen de k6 sin setup_data, que lleva los tokens. Falla si queda alguno. */
export function publicSummary(data) {
  const copy = Object.assign({}, data);
  delete copy.setup_data;
  const text = JSON.stringify(copy, null, 2);
  if (JWT.test(text)) throw new Error('El resumen contiene algo con forma de token: no se escribe');
  return text;
}

/** Una línea por operación medida, para la consola: p50, p95, p99, peticiones y checks de la fase de medida. */
export function consoleSummary(data) {
  const lines = [];
  for (const [key, metric] of Object.entries(data.metrics ?? {})) {
    const match = /^http_req_duration\{operation:([a-z_]+),phase:measure\}$/.exec(key);
    if (!match) continue;
    const v = metric.values ?? {};
    const checks = data.metrics[`checks{operation:${match[1]},phase:measure}`]?.values?.rate;
    const failed = data.metrics[`http_req_failed{operation:${match[1]},phase:measure}`]?.values?.rate;
    const ms = x => (x === undefined ? '—' : `${x.toFixed(1)} ms`);
    lines.push(`${match[1]}: p50 ${ms(v.med)} · p95 ${ms(v['p(95)'])} · p99 ${ms(v['p(99)'])} · ${v.count ?? 0} peticiones` +
      ` · errores ${failed === undefined ? '—' : `${(failed * 100).toFixed(2)} %`}` +
      ` · checks ${checks === undefined ? '—' : `${(checks * 100).toFixed(2)} %`}`);
  }
  return `${lines.join('\n')}\n`;
}
