import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { ExplainError } from './lib/explain.mjs'
import { countParameters, loadQuerySql } from './lib/queries.mjs'
import {
  addSeries, assignedIdsSql, BATCH, combine, departmentsScript, expandInLists, main, MEASURED, SQL_FILES_DIR,
  markdown, summarizeRuns, visibleAmongScript, VisibleAmongError, WARMUP,
} from './visible-among-cost.mjs'

const range = (count, start = 1) => Array.from({ length: count }, (_, index) => start + index)

// Ejecuciones de ejemplo: WARMUP lentas (descartadas) y MEASURED de 1 a MEASURED ms de ejecución, y 0,5 ms de planificación
function runs({ plan = { 'Node Type': 'Index Scan', 'Index Name': 'assignments_incident_active_idx', 'Actual Rows': 7 } } = {}) {
  const warm = range(WARMUP).map(() => ({ Plan: plan, 'Planning Time': 9, 'Execution Time': 99 }))
  const measured = range(MEASURED).map(ms => ({ Plan: plan, 'Planning Time': 0.5, 'Execution Time': ms }))
  return [...warm, ...measured]
}

describe('SQL que genera Hibernate para visibleAmong (spec incidents/011)', () => {
  it('el fichero capturado tiene las dos listas in ($n) que expande el script', async () => {
    const sql = await loadQuerySql('v1-visible-among-assignments.sql', SQL_FILES_DIR)
    assert.match(sql, /incident_id in \(\$1\)/)
    assert.match(sql, /department_id in \(\$2\)/)
    assert.equal(countParameters(sql), 2)
  })

  it('el de departmentIdsOf lleva el técnico y el rol', async () => {
    assert.equal(countParameters(await loadQuerySql('v2-department-ids-of.sql', SQL_FILES_DIR)), 2)
  })
})

describe('listas in ($n) expandidas como lo hace Hibernate', () => {
  const sql = 'select a.incident_id from assignments a where a.incident_id in ($1) and a.department_id in ($2) and a.ended_at is null'

  it('una lista de N parámetros por colección, numerados seguidos y sin relleno', () => {
    const expanded = expandInLists(sql, [3, 2])
    assert.equal(expanded.sql, 'select a.incident_id from assignments a where a.incident_id in ($1,$2,$3) and a.department_id in ($4,$5) and a.ended_at is null')
    assert.equal(expanded.parameters, 5)
  })

  it('con un lote entero tiene BATCH + departamentos parámetros', () => {
    assert.equal(countParameters(expandInLists(sql, [BATCH, 3]).sql), BATCH + 3)
  })

  it('falla si el SQL no tiene tantas listas como tamaños, o si un tamaño no vale', () => {
    assert.throws(() => expandInLists(sql, [3]), VisibleAmongError)
    assert.throws(() => expandInLists(sql, [3, 2, 1]), VisibleAmongError)
    assert.throws(() => expandInLists(sql, [0, 2]), VisibleAmongError)
  })
})

describe('guiones de PostgreSQL', () => {
  const sql = 'select a.incident_id from assignments a where a.incident_id in ($1) and a.department_id in ($2)'

  it('prepara el SQL con un bigint por parámetro y lo ejecuta WARMUP + MEASURED veces en una transacción que se deshace', () => {
    const script = visibleAmongScript(sql, range(BATCH), [7, 8], 'custom')
    assert.match(script, /^begin;\nset local plan_cache_mode = force_custom_plan;\nprepare q \(bigint(, bigint){1002}\) as\n/)
    assert.equal(script.match(/explain \(analyze, buffers, format json\) execute q\(/g).length, WARMUP + MEASURED)
    assert.ok(script.endsWith('rollback;\n'))
    assert.match(script, /execute q\(1, 2, 3/)
    assert.match(script, /, 1001, 7, 8\);/)
  })

  it('con el plan genérico cambia solo el modo', () => {
    assert.match(visibleAmongScript(sql, [1], [2], 'generic'), /plan_cache_mode = force_generic_plan/)
  })

  it('departmentIdsOf lleva el técnico y el rol como cadena', () => {
    const script = departmentsScript('select d from t where u=$1 and r=$2', 42, 'generic')
    assert.match(script, /prepare q \(bigint, varchar\) as/)
    assert.match(script, /execute q\(42, 'TECHNICIAN'\)/)
  })

  it('los ids del lote salen repartidos y dentro o fuera de los departamentos', () => {
    assert.match(assignedIdsSql([3, 4], { inside: true, limit: 5 }), /department_id in \(3,4\)[\s\S]*order by md5\(a\.incident_id::text\) limit 5;/)
    assert.match(assignedIdsSql([3, 4], { inside: false, limit: 996 }), /department_id not in \(3,4\)/)
  })
})

describe('resumen de las ejecuciones', () => {
  it('descarta el calentamiento y calcula la mediana y el p95 de las medidas', () => {
    const summary = summarizeRuns(runs())
    assert.equal(summary.executionMs.length, MEASURED)
    assert.equal(summary.executionMedian, 15.5)
    assert.equal(summary.executionP95, 29)
    assert.equal(summary.planningMedian, 0.5)
    assert.equal(summary.totalMedian, 16)
    assert.equal(summary.totalP95, 29.5)
    assert.equal(summary.rows, 7)
  })

  it('cuenta las lecturas, también los índices de un Bitmap Heap Scan', () => {
    const plan = {
      'Node Type': 'Bitmap Heap Scan', 'Actual Rows': 3,
      Plans: [{ 'Node Type': 'Bitmap Index Scan', 'Index Name': 'assignments_incident_active_idx' }],
    }
    assert.deepEqual(summarizeRuns(runs({ plan })).scans, ['Bitmap Heap Scan', 'Bitmap Index Scan (assignments_incident_active_idx)'])
    assert.deepEqual(summarizeRuns(runs({ plan: { 'Node Type': 'Seq Scan', 'Actual Rows': 1 } })).scans, ['Seq Scan'])
  })

  it('falla si no hay las ejecuciones esperadas', () => {
    assert.throws(() => summarizeRuns(runs().slice(1)), ExplainError)
  })

  it('visibleAmong entero es la suma, ejecución a ejecución, de sus dos lecturas', () => {
    assert.deepEqual(addSeries([1, 2, 3], [0.5, 0.5, 10]), [1.5, 2.5, 13])
    assert.throws(() => addSeries([1], [1, 2]), VisibleAmongError)
    const whole = combine({ totalMs: range(MEASURED) }, { totalMs: range(MEASURED).map(() => 1) })
    assert.equal(whole.totalMedian, 16.5)
    assert.equal(whole.totalP95, 30)
  })
})

describe('parámetros', () => {
  it('termina con 2 si falta el tamaño, si es demasiado pequeño o si hay un parámetro desconocido', async () => {
    const quiet = { log: () => {}, out: () => {} }
    assert.equal(await main([], quiet), 2)
    assert.equal(await main(['--size', '5'], quiet), 2)
    assert.equal(await main(['--size', '2000', '--nope'], quiet), 2)
  })

  it('el lote tiene que ir de FEW_VISIBLE + 1 a BATCH ids', async () => {
    const quiet = { log: () => {}, out: () => {} }
    assert.equal(await main(['--size', '2000', '--batch', '5'], quiet), 2)
    assert.equal(await main(['--size', '2000', '--batch', '1002'], quiet), 2)
    assert.equal(await main(['--size', '2000', '--batch', 'muchos'], quiet), 2)
  })
})

describe('informe', () => {
  const visible = summarizeRuns(runs())
  const departments = summarizeRuns(runs({ plan: { 'Node Type': 'Seq Scan', 'Actual Rows': 2 } }))
  const report = {
    size: 100000, batch: BATCH, measuredAt: '2026-12-15T10:00:00.000Z', technicianId: 15, departments: [3, 5], machine: 'CPU de prueba',
    environment: { seed: 42, referenceDate: '2026-11-01', fingerprint: 'abc', postgres: '16', shared_buffers: '128MB', work_mem: '4MB', random_page_cost: '4' },
    results: [{ case: 'todos-visibles', title: '1001 ids, todos del técnico', mode: 'custom', visible, departments, whole: combine(visible, departments) }],
  }

  it('lleva la fecha, el comando, las tres tablas y, con raw, las medidas ordenadas', () => {
    const text = markdown(report, { raw: true })
    assert.match(text, /Medido el 2026-12-15T10:00:00.000Z con `node scripts\/volume-data\/visible-among-cost.mjs --size 100000 --raw`/)
    assert.match(text, /## findActiveIncidentIdsIn/)
    assert.match(text, /## departmentIdsOf/)
    assert.match(text, /## visibleAmong entero/)
    assert.match(text, /\| 1001 ids, todos del técnico \| custom \| Index Scan \(assignments_incident_active_idx\) \| 7 \| 15\.500 \| 29\.000 \|/)
    assert.match(text, /## Medidas ordenadas/)
    assert.doesNotMatch(markdown(report), /## Medidas ordenadas/)
  })

  it('con otro tamaño de lote lo dice en el título y en el comando', () => {
    const text = markdown({ ...report, batch: 501 })
    assert.match(text, /# Coste de visibleAmong con 501 ids/)
    assert.match(text, /--size 100000 --batch 501 --raw/)
    assert.match(markdown({ ...report, batch: BATCH }), /--size 100000 --raw/)
  })
})
