// Comprueba que los resultados de k6 no llevan ids ni tokens (spec shared/002, criterio 3; DD-007, riesgo R-3 y 7.5).
//
//   node scripts/performance/kit/privacy.mjs <carpeta o ficheros…>
//
// Recorre los summary.json y samples.json(.gz) y falla (sale con 1) si alguna muestra lleva la etiqueta url, si name
// lleva un id (la ruta tiene que ir como plantilla, /api/v1/incidents/{id}) o si aparece algo con forma de JWT.
import { createReadStream, readdirSync, readFileSync, statSync } from 'node:fs';
import { join } from 'node:path';
import { createInterface } from 'node:readline';
import { createGunzip } from 'node:zlib';
import { fileURLToPath } from 'node:url';

const JWT = /eyJ[\w-]{5,}\.[\w-]{5,}\.[\w-]{5,}/;
const ID_IN_PATH = /\/\d+(?=[/:?]|$)/;

/** Problemas de una línea de samples.json (ya parseada). Puro. */
export function pointProblems(entry) {
  const problems = [];
  const tags = entry?.data?.tags ?? {};
  if ('url' in tags) problems.push(`la muestra de ${entry.metric} lleva la etiqueta url (${tags.url})`);
  if (tags.name && ID_IN_PATH.test(tags.name)) problems.push(`name lleva un id: ${tags.name}`);
  return problems;
}

/** Problemas de un texto cualquiera (resumen o línea): algo con forma de JWT. Puro. */
export function textProblems(text) {
  return JWT.test(text) ? ['aparece algo con forma de token (JWT)'] : [];
}

export async function checkFile(file) {
  const problems = [];
  if (/samples\.json(\.gz)?$/.test(file)) {
    const input = createReadStream(file);
    const stream = file.endsWith('.gz') ? input.pipe(createGunzip()) : input;
    for await (const line of createInterface({ input: stream, crlfDelay: Infinity })) {
      if (!line) continue;
      problems.push(...textProblems(line));
      let entry;
      try {
        entry = JSON.parse(line);
      } catch {
        problems.push('hay una línea que no es JSON');
        continue;
      }
      problems.push(...pointProblems(entry));
      if (problems.length > 20) break;
    }
  } else {
    problems.push(...textProblems(readFileSync(file, 'utf8')));
  }
  return [...new Set(problems)].map(p => `${file}: ${p}`);
}

function filesIn(path) {
  if (!statSync(path).isDirectory()) return [path];
  return readdirSync(path).flatMap(name => filesIn(join(path, name)))
    .filter(f => /(summary\.json|samples\.json(\.gz)?)$/.test(f));
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const files = process.argv.slice(2).flatMap(filesIn);
  if (files.length === 0) {
    console.error('privacy.mjs: no hay summary.json ni samples.json(.gz) que comprobar');
    process.exit(2);
  }
  const problems = (await Promise.all(files.map(checkFile))).flat();
  if (problems.length) {
    console.error(problems.join('\n'));
    process.exit(1);
  }
  console.log(`Sin url, ids ni tokens en ${files.length} ficheros`);
}
