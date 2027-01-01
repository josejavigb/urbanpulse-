// Carga sobre el tiempo en cada estado (spec lifecycle/025). Lo lanza run.sh.
// MODE: same (siempre el mismo periodo), distinct (uno distinto cada vez) o warmup (calentamiento).
import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const MODE = __ENV.MODE;
if (!['same', 'distinct', 'warmup'].includes(MODE)) {
  throw new Error(`MODE no válido: ${MODE}`);
}

export const options = {
  scenarios: {
    load: { executor: 'constant-vus', vus: Number(__ENV.VUS), duration: __ENV.DURATION },
  },
  thresholds: {
    checks: ['rate==1'],
    http_req_failed: ['rate==0'],
  },
  summaryTrendStats: ['p(50)', 'p(95)', 'p(99)', 'max'],
};

// La fecha que está "days" días después (o antes) de otra, como AAAA-MM-DD
function addDays(date, days) {
  return new Date(Date.parse(date) + days * 86400000).toISOString().slice(0, 10);
}

function period(n) {
  if (MODE === 'same') {
    return ['2025-12-01', '2026-11-30'];
  }
  if (MODE === 'distinct') {
    // 3.600 periodos sin repetir
    return [addDays('2025-12-01', n % 60), addDays('2026-11-30', -(Math.floor(n / 60) % 60))];
  }
  // warmup: empieza 60 días o más después del 1 de diciembre, así que nunca coincide con uno medido
  return [addDays('2025-12-01', 60 + (n % 60)), addDays('2026-11-30', -(Math.floor(n / 60) % 60))];
}

export default function () {
  const [from, to] = period(exec.scenario.iterationInTest);
  const response = http.get(`${__ENV.BASE_URL}/api/v1/audit-stats/state-durations?from=${from}&to=${to}`, {
    headers: { Authorization: `Bearer ${__ENV.TOKEN}` },
    // Sin esto, cada periodo distinto sería una métrica aparte
    tags: { name: 'state-durations' },
  });
  check(response, { 'status 200': (r) => r.status === 200 });
}

export function handleSummary(data) {
  const duration = data.metrics.http_req_duration.values;
  const summary = {
    requests: data.metrics.http_reqs.values.count,
    // En una métrica de tipo tasa, "passes" cuenta las veces que fue cierta: aquí, las peticiones fallidas
    failures: data.metrics.http_req_failed.values.passes,
    p50: duration['p(50)'],
    p95: duration['p(95)'],
    p99: duration['p(99)'],
    max: duration.max,
  };
  return {
    '/tmp/summary.json': JSON.stringify(summary),
    stdout: `   ${summary.requests} peticiones, ${summary.failures} fallos, p95 ${summary.p95.toFixed(1)} ms\n`,
  };
}
