// Carga sobre la bandeja por departamento (spec search/019). Lo lanza run.sh.
// Como en el experimento 4: 10 usuarios y una petición por segundo cada uno. QUERY son los filtros del caso.
// PACING=0 quita la espera: así el calentamiento hace muchas más peticiones.
import http from 'k6/http';
import { check, sleep } from 'k6';
import { Trend } from 'k6/metrics';

const items = new Trend('items');

export const options = {
  scenarios: {
    load: { executor: 'constant-vus', vus: 10, duration: __ENV.DURATION },
  },
  summaryTrendStats: ['avg', 'p(50)', 'p(95)', 'p(99)', 'max'],
};

export default function () {
  const response = http.get(`${__ENV.BASE_URL}/api/v1/search/incidents?${__ENV.QUERY}`, {
    headers: { Authorization: `Bearer ${__ENV.TOKEN}` },
    tags: { name: 'inbox' },
  });
  const page = response.status === 200 ? response.json('items') : null;
  if (check(page, { 'status 200 con una página': Array.isArray })) {
    items.add(page.length);
  }
  sleep(Math.max(0, Number(__ENV.PACING) - response.timings.duration / 1000));
}

export function handleSummary({ metrics }) {
  const duration = metrics.http_req_duration.values;
  const summary = {
    requests: metrics.http_reqs.values.count,
    failures: metrics.checks.values.fails,
    items: metrics.items ? metrics.items.values.avg : 0,
    p50: duration['p(50)'],
    p95: duration['p(95)'],
    p99: duration['p(99)'],
  };
  return {
    '/tmp/summary.json': JSON.stringify(summary),
    stdout: `   ${summary.requests} peticiones, ${summary.failures} fallos, p50 ${summary.p50.toFixed(1)} ms, p95 ${summary.p95.toFixed(1)} ms\n`,
  };
}
