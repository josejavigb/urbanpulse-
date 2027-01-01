// Cuenta offline TODAS las fases del original gzip. No restaura ni modifica resultados.
import { createReadStream } from 'node:fs';
import { createGunzip } from 'node:zlib';
import { createInterface } from 'node:readline';
import { fileURLToPath } from 'node:url';

export async function countCreated(path) {
  const source = createReadStream(path), input = createGunzip();
  source.on('error', error => input.destroy(error));
  source.pipe(input);
  const lines = createInterface({ input, crlfDelay: Infinity });
  let requests = 0, created = 0;
  try {
    for await (const line of lines) {
      if (!line.trim()) continue;
      const point = JSON.parse(line);
      if (point.type !== 'Point' || point.metric !== 'http_reqs' || point.data?.tags?.operation !== 'create_incident') continue;
      if (point.data.value !== 1 || point.data.tags.status === undefined) throw new Error('Unverifiable create request point');
      requests++;
      if (String(point.data.tags.status) === '201') created++;
    }
  } finally { lines.close(); source.destroy(); input.destroy(); }
  if (!requests) throw new Error('No create_incident request evidence');
  return created;
}
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  try {
    if (process.argv.length !== 3) throw new Error('Usage: count-created.mjs samples.json.gz');
    console.log(await countCreated(process.argv[2]));
  } catch { console.error('Unable to verify original create request samples'); process.exitCode = 2; }
}
