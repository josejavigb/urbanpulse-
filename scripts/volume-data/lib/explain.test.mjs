import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { main, measure, MIGRATED_SQL, readExplainArgs } from '../explain.mjs'
import { ArgsError, readConfig } from './args.mjs'
import {
  describePlan, markdown, measureSql, median, parseIndexSizes, parseRuns, percentile, RUNS, summarize, WARMUP_RUNS,
  writesSql,
} from './explain.mjs'
import { RestoreError } from './restore.mjs'

// Plan de ejemplo: Limit sobre Sort sobre Seq Scan, como C1 sin índice
function plan(executionMs, { scan = { 'Node Type': 'Seq Scan' }, sort = true } = {}) {
  const leaf = { ...scan, 'Actual Rows': 5000 }
  const child = sort ? { 'Node Type': 'Sort', Plans: [leaf] } : leaf
  return {
    Plan: { 'Node Type': 'Limit', 'Actual Rows': 21, 'Shared Hit Blocks': 10, 'Shared Read Blocks': 2, Plans: [child] },
    'Planning Time': 0.5,
    'Execution Time': executionMs,
  }
}

function psqlOutput(...runs) {
  return runs.map(run => `--explain-run--\n${JSON.stringify([run], null, 2)}\n`).join('')
}

describe('parámetros de explain.mjs', () => {
  it('lee el tamaño, la fase y las opciones', () => {
    assert.deepEqual(readExplainArgs(['--size', '10000', '--phase', 'antes', '--writes']),
      { size: 10000, phase: 'antes', writes: true, all: false })
  })

  it('rechaza una fase desconocida, un tamaño fuera de rango o sin --size', () => {
    assert.throws(() => readExplainArgs(['--size', '10000', '--phase', 'durante']), ArgsError)
    assert.throws(() => readExplainArgs(['--size', '10', '--phase', 'antes']), ArgsError)
    assert.throws(() => readExplainArgs(['--phase', 'antes']), ArgsError)
  })

  it('termina con 2 si los parámetros no son válidos, sin medir', async () => {
    let measured = false
    const code = await main(['--size', 'mil', '--phase', 'antes'], {
      error: () => {}, measureImpl: async () => { measured = true },
    })
    assert.equal(code, 2)
    assert.equal(measured, false)
  })
})

describe('base sin verificar (criterio 1)', () => {
  it('termina con 1 si restore se niega, sin escribir resultados', async () => {
    const errors = []
    const code = await main(['--size', '10000', '--phase', 'antes'], {
      error: message => errors.push(message),
      measureImpl: async () => { throw new RestoreError('urbanpulse_ref_10000 no ha pasado verify') },
      resultsDir: '/ruta/que/no/debe/crearse',
    })
    assert.equal(code, 1)
    assert.match(errors[0], /no ha pasado verify/)
  })
})

describe('plantilla que ya tiene la migración', () => {
  const config = readConfig({})
  const psql = migrated => ({
    calls: [],
    async run(database, sql) {
      this.calls.push(sql)
      if (sql === MIGRATED_SQL) return migrated ? 't\n' : 'f\n'
      throw new Error('stop')
    },
  })
  const restored = { restoreImpl: async () => 0 }

  it('en el antes termina con un error claro en vez de medir con los índices', async () => {
    await assert.rejects(measure({ size: 10000, phase: 'antes' }, { config, psql: psql(true), log: () => {}, ...restored }),
      /ya tiene la migración/)
  })

  it('en el después no vuelve a aplicarla', async () => {
    const fake = psql(true)
    const logs = []
    await assert.rejects(measure({ size: 10000, phase: 'despues' }, { config, psql: fake, log: m => logs.push(m), ...restored }), /stop/)
    assert.match(logs.join('\n'), /no se vuelve a aplicar/)
    assert.equal(fake.calls.filter(sql => sql.includes('priority_rank smallint')).length, 0)
  })

  it('sin-indices borra los índices de la migración, comprueba que no están y sigue con las consultas', async () => {
    const calls = []
    const fake = {
      async run(database, sql) {
        calls.push(sql)
        if (sql === MIGRATED_SQL) return 't\n'
        if (sql.startsWith('drop index if exists')) return ''
        if (sql.startsWith('select count(*) from pg_indexes')) return '0\n'
        throw new Error('stop')
      },
    }
    const logs = []
    await assert.rejects(measure({ size: 10000, phase: 'sin-indices' }, { config, psql: fake, log: m => logs.push(m), ...restored }), /stop/)
    const drops = calls.filter(sql => sql.startsWith('drop index if exists'))
    assert.equal(drops.length, 1)
    for (const name of ['incidents_priority_rank_created_idx', 'incidents_open_priority_rank_created_idx', 'incidents_open_location_idx']) {
      assert.match(drops[0], new RegExp(`drop index if exists ${name};`))
    }
    assert.ok(!drops[0].includes('reporter'))
    assert.match(logs.join('\n'), /Índices borrados/)
  })

  it('sin-indices con una plantilla sin la migración termina con un error claro', async () => {
    await assert.rejects(measure({ size: 10000, phase: 'sin-indices' }, { config, psql: psql(false), log: () => {}, ...restored }),
      /sin-indices necesita una plantilla migrada/)
  })

  it('--phase acepta sin-indices y las otras dos fases siguen igual', () => {
    assert.equal(readExplainArgs(['--size', '1000', '--phase', 'sin-indices']).phase, 'sin-indices')
    assert.equal(readExplainArgs(['--size', '1000', '--phase', 'antes']).phase, 'antes')
    assert.equal(readExplainArgs(['--size', '1000', '--phase', 'despues']).phase, 'despues')
    assert.throws(() => readExplainArgs(['--size', '1000', '--phase', 'otra']), ArgsError)
  })
})

describe('ejecuciones y resumen', () => {
  it('el script calienta una vez y mide tres, todo dentro de una transacción deshecha', () => {
    const query = { seed: false }
    const sql = measureSql(query, 'generic', 'select $1', [{ type: 'bigint', value: 7 }], {})
    assert.equal(sql.match(/explain \(analyze, buffers, format json\) execute q\(7\)/g).length, WARMUP_RUNS + RUNS)
    assert.match(sql, /^begin;/)
    assert.match(sql, /set local plan_cache_mode = force_generic_plan;/)
    assert.match(sql, /prepare q \(bigint\) as\nselect \$1;/)
    assert.match(sql, /rollback;\n$/)
  })

  it('lee una ejecución por marca y descarta el calentamiento', () => {
    const runs = parseRuns(psqlOutput(plan(900), plan(10), plan(30), plan(20)))
    assert.equal(runs.length, 4)
    const summary = summarize(runs)
    assert.equal(summary.executionMs, 20)
    assert.deepEqual(summary.executionsMs, [10, 30, 20])
  })

  it('saca del plan los nodos de lectura con su índice, el Sort aparte y las filas', () => {
    assert.deepEqual(describePlan(plan(1)), { scans: ['Seq Scan'], sort: true, rows: 21, sharedHit: 10, sharedRead: 2 })
    const indexed = describePlan(plan(1, { scan: { 'Node Type': 'Index Scan', 'Index Name': 'incidents_x_idx' }, sort: false }))
    assert.deepEqual(indexed.scans, ['Index Scan (incidents_x_idx)'])
    assert.equal(indexed.sort, false)
  })

  it('con las mismas respuestas da el mismo resumen (reproducible)', () => {
    const output = psqlOutput(plan(5), plan(1), plan(3), plan(2))
    assert.deepEqual(summarize(parseRuns(output)), summarize(parseRuns(output)))
  })

  it('la mediana de un número par es la media de las dos centrales', () => {
    assert.equal(median([4, 1, 3, 2]), 2.5)
  })

  it('el coste de escribir inserta copias de incidencias y lo deshace', () => {
    const sql = writesSql()
    assert.match(sql, /explain \(analyze, buffers, format json\) insert into incidents/)
    assert.match(sql, /limit 10000;/)
    assert.match(sql, /rollback;\n$/)
  })

  it('lee el tamaño de cada índice', () => {
    assert.deepEqual(parseIndexSizes('incidents_pkey|229376\nincidents_reporter_created_idx|344064\n'),
      { incidents_pkey: 229376, incidents_reporter_created_idx: 344064 })
  })

  it('la tabla Markdown lleva una fila por consulta y modo', () => {
    const text = markdown({
      size: 10000, phase: 'antes', script: 'explain-1', measuredAt: '2026-12-05T00:00:00.000Z', machine: 'equipo',
      environment: { seed: 42, referenceDate: '2026-11-01', fingerprint: 'abc', postgres: '16.4', shared_buffers: '128MB', work_mem: '4MB', random_page_cost: '4' },
      results: [{ id: 'c1-staff-first', mode: 'custom', executionMs: 12.5, planningMs: 0.4, scans: ['Seq Scan'], sort: true, rows: 21 }],
    })
    assert.match(text, /\| c1-staff-first \| custom \| 12\.5 \| 0\.4 \| Seq Scan \| sí \| 21 \|/)
  })
})

describe('percentil por rango más cercano (spec incidents/011, D-32)', () => {
  it('con 30 valores, el p95 es el 29.º de los ordenados y la mediana, la media del 15.º y el 16.º', () => {
    const values = Array.from({ length: 30 }, (_, index) => index + 1).reverse()
    assert.equal(percentile(values, 95), 29)
    assert.equal(percentile(values, 100), 30)
    assert.equal(median(values), 15.5)
  })

  it('redondea el rango hacia arriba: con 10 valores, el p95 es el 10.º', () => {
    assert.equal(percentile([5, 1, 9, 3, 7, 2, 8, 4, 6, 10], 95), 10)
    assert.equal(percentile([5, 1, 9, 3, 7, 2, 8, 4, 6, 10], 50), 5)
  })

  it('devuelve siempre una de las medidas, no una interpolación', () => {
    assert.equal(percentile([1, 100], 95), 100)
    assert.equal(percentile([7], 1), 7)
  })

  it('no ordena la lista que recibe', () => {
    const values = [3, 1, 2]
    percentile(values, 50)
    assert.deepEqual(values, [3, 1, 2])
  })

  it('rechaza una lista vacía o un percentil fuera de (0, 100]', () => {
    assert.throws(() => percentile([], 95))
    assert.throws(() => percentile([1], 0))
    assert.throws(() => percentile([1], 101))
  })
})
