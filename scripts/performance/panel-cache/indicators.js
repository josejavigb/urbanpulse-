// Carga sobre los indicadores del panel (spec search/015). Lo lanza run.sh.
// MODE: month o year (siempre los mismos filtros), distinct (unos distintos cada vez) o warmup (calentamiento).
import http from 'k6/http';
import { check } from 'k6';
import exec from 'k6/execution';

const MODE = __ENV.MODE;
if (!['month', 'year', 'distinct', 'warmup'].includes(MODE)) {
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

// Los datos van del 2 de noviembre de 2025 al 1 de noviembre de 2026
const FIRST = '2025-11-02';
const LAST = '2026-11-01';

// La fecha que está "days" días después (o antes) de otra, como AAAA-MM-DD
function addDays(date, days) {
  return new Date(Date.parse(date) + days * 86400000).toISOString().slice(0, 10);
}

function period(n) {
  if (MODE === 'month') {
    return [addDays(LAST, -29), LAST];
  }
  if (MODE === 'year') {
    return [FIRST, LAST];
  }
  // 3.600 periodos sin repetir. Los del calentamiento empiezan después, así que nunca coinciden con uno medido
  const start = MODE === 'warmup' ? 61 : 1;
  return [addDays(FIRST, start + (n % 60)), addDays(LAST, -(Math.floor(n / 60) % 60))];
}

export default function () {
  const [from, to] = period(exec.scenario.iterationInTest);
  const url = `${__ENV.BASE_URL}/api/v1/search/indicators?createdFrom=${from}&createdTo=${to}&series=WEEK`;
  const response = http.get(url, {
    headers: { Authorization: `Bearer ${__ENV.TOKEN}` },
    // Sin esto, cada periodo distinto sería una métrica aparte
    tags: { name: 'indicators' },
  });
  check(response, { 'status 200 y con datos': (r) => r.status === 200 && r.json('totals.incidents') > 0 });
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
