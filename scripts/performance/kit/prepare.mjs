// Preparación de la base de mediciones de una repetición (experimento 4; spec incidents/014 y kit shared/002).
//
//   node scripts/performance/kit/prepare.mjs --database urbanpulse_bench [--drop-indexes] [--seed-c5] --out <prepared.json>
//   node scripts/performance/kit/prepare.mjs --k6-env <prepared.json>               → KEY=VALOR por línea, para k6
//   node scripts/performance/kit/prepare.mjs --check-dropped --database urbanpulse_bench
//
// run.sh lo llama después de restaurar la plantilla y antes de arrancar el backend, solo si la condición lo pide
// (dropQueryIndexes, seedC5). Reutiliza scripts/volume-data: los nombres de los índices salen de su migración y la
// siembra es seedSql, la misma que usa explain.mjs. Nunca toca una plantilla ni la base de desarrollo.
import { readFileSync, writeFileSync } from 'node:fs';
import { parseArgs } from 'node:util';
import { fileURLToPath } from 'node:url';
import { DEV_DATABASE, readConfig, TEMPLATE_PREFIX } from '../../volume-data/lib/args.mjs';
import { createPsql } from '../../volume-data/lib/psql.mjs';
import { assertDropped, dropQueryIndexes, queryIndexNames } from '../../volume-data/lib/query-indexes.mjs';
import { CONTEXT_SQL, parseContext, seedSql } from '../../volume-data/lib/queries.mjs';

/** Lo que siembra seedSql en la incidencia de C5: 2.000 adjuntos y 2.000 comentarios (más 20 en cada una de 5.000). */
export const SEEDED_ON_TARGET = 2000;

export const USER_EXISTS_SQL = 'select exists (select 1 from users where id = 1);\n';

/** El departamento con más asignaciones activas: el peor caso de D-L8 (filtro por departamento de la bandeja). */
export const WORST_DEPARTMENT_SQL = `select department_id || '|' || count(*) from assignments
where ended_at is null group by department_id order by count(*) desc, department_id limit 1;\n`;

export const seededCountsSql = incidentId => {
  const id = Number(incidentId);
  if (!Number.isInteger(id)) throw new Error(`Incidencia no válida: ${incidentId}`);
  return `select (select count(*) from attachments where incident_id = ${id}) || '|' ` +
    `|| (select count(*) from comments where incident_id = ${id});\n`;
};

/** Solo la base de mediciones: ni una plantilla ni la de desarrollo. */
export function assertWorkDatabase(database) {
  if (!database || database.startsWith(TEMPLATE_PREFIX) || database === DEV_DATABASE) {
    throw new Error(`prepare.mjs solo prepara la base de mediciones, no "${database}"`);
  }
}

/** "7|1234" → { id: 7, count: 1234 }. */
export function parseWorstDepartment(output) {
  const [id, count] = output.trim().split('|').map(Number);
  if (!Number.isInteger(id) || !Number.isInteger(count)) {
    throw new Error('La base no tiene asignaciones activas: no hay departamento para el peor caso de la bandeja');
  }
  return { id, count };
}

/** Prepara la base y devuelve lo que anota meta.json (changes) y lo que recibe k6 (k6Env). */
export async function prepareDatabase({ psql, database, dropIndexes = false, seedC5 = false, readText }) {
  assertWorkDatabase(database);
  const changes = { droppedIndexes: [], seededC5: null };
  if (dropIndexes) changes.droppedIndexes = await dropQueryIndexes(psql, database, readText);
  const ctx = parseContext(await psql.run(database, CONTEXT_SQL, { tuplesOnly: true }));
  if (seedC5) {
    // La siembra lleva uploader_id y author_id 1: tiene que existir. Quien mide C5 es un operador, que ve cualquier
    // incidencia (IncidentService.findForCurrentUser), así que la incidencia sembrada es visible para su cuenta
    if ((await psql.run(database, USER_EXISTS_SQL, { tuplesOnly: true })).trim() !== 't') {
      throw new Error('El usuario 1 no existe: la siembra de C5 lo usa como autor de los adjuntos y comentarios');
    }
    await psql.run(database, seedSql(ctx));
    const [attachments, comments] = (await psql.run(database, seededCountsSql(ctx.c5IncidentId), { tuplesOnly: true }))
      .trim().split('|').map(Number);
    if (!(attachments >= SEEDED_ON_TARGET && comments >= SEEDED_ON_TARGET)) {
      throw new Error(`La siembra de C5 dejó ${attachments} adjuntos y ${comments} comentarios en la incidencia ${ctx.c5IncidentId}`);
    }
    changes.seededC5 = { incidentId: ctx.c5IncidentId, attachments, comments };
  }
  const department = parseWorstDepartment(await psql.run(database, WORST_DEPARTMENT_SQL, { tuplesOnly: true }));
  return {
    changes,
    context: {
      c5IncidentId: ctx.c5IncidentId, departmentId: department.id, departmentActiveAssignments: department.count,
      categoryId: ctx.categoryId, referenceDate: ctx.referenceTs.slice(0, 10),
    },
    // Los datos tienen su propia fecha de referencia (dataset_info): "últimos 30 días" cuenta desde ella, no desde hoy
    k6Env: {
      C5_INCIDENT_ID: String(ctx.c5IncidentId), DEPARTMENT_ID: String(department.id),
      CATEGORY_ID: String(ctx.categoryId), REFERENCE_DATE: ctx.referenceTs.slice(0, 10),
    },
  };
}

/** Comprueba, con el backend ya arrancado, que los índices de la migración no están en la base. */
export async function checkDropped({ psql, database, readText }) {
  assertWorkDatabase(database);
  await assertDropped(psql, database, await queryIndexNames(readText));
}

/** Líneas KEY=VALOR del prepared.json, para pasarlas a k6 con -e. */
export function k6EnvLines(prepared) {
  return Object.entries(prepared.k6Env ?? {}).map(([key, value]) => `${key}=${value}`);
}

async function main(argv) {
  const { values } = parseArgs({ args: argv, options: {
    database: { type: 'string', default: 'urbanpulse_bench' }, out: { type: 'string' }, 'k6-env': { type: 'string' },
    'drop-indexes': { type: 'boolean' }, 'seed-c5': { type: 'boolean' }, 'check-dropped': { type: 'boolean' },
  } });
  if (values['k6-env']) {
    console.log(k6EnvLines(JSON.parse(readFileSync(values['k6-env'], 'utf8'))).join('\n'));
    return;
  }
  const psql = createPsql(readConfig(process.env));
  if (values['check-dropped']) {
    await checkDropped({ psql, database: values.database });
    console.log('Los índices de la migración no están en la base');
    return;
  }
  if (!values.out) throw new Error('Uso: prepare.mjs --database <base> [--drop-indexes] [--seed-c5] --out <prepared.json>');
  const prepared = await prepareDatabase({
    psql, database: values.database, dropIndexes: Boolean(values['drop-indexes']), seedC5: Boolean(values['seed-c5']) });
  writeFileSync(values.out, `${JSON.stringify(prepared, null, 2)}\n`);
  console.log(`Base preparada: ${prepared.changes.droppedIndexes.length} índices borrados, ` +
    `${prepared.changes.seededC5 ? 'C5 sembrada' : 'C5 sin sembrar'}, departamento ${prepared.context.departmentId}`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  main(process.argv.slice(2)).catch(e => {
    console.error(`prepare.mjs: ${e.message}`);
    process.exit(1);
  });
}
