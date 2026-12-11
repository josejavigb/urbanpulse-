// handleSummary del kit (spec shared/002, decisión 7). Solo para k6. summary.json es la fuente de los percentiles que se
// informan; no lleva setup_data (tokens).
import { consoleSummary, publicSummary } from './scenarios.mjs';

export function handleSummaryTo(dir) {
  return function handleSummary(data) {
    const out = { stdout: consoleSummary(data) };
    if (dir) out[`${dir}/summary.json`] = publicSummary(data);
    return out;
  };
}
