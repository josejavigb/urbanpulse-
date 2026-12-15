// Pacing del modelo cerrado (spec shared/002, decisión 11; search/009): cada iteración dura al menos `periodSeconds`.
import { sleep } from 'k6';

export function paced(periodSeconds, fn) {
  const start = Date.now();
  fn();
  const left = periodSeconds - (Date.now() - start) / 1000;
  if (left > 0) sleep(left);
}
