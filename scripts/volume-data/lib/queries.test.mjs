import assert from 'node:assert/strict'
import { readdir } from 'node:fs/promises'
import { describe, it } from 'node:test'
import {
  buildExecute, countParameters, loadQuerySql, parseContext, QUERIES, QUERIES_DIR, QueryError, seedSql, selectQueries,
  sqlLiteral,
} from './queries.mjs'

const CONTEXT = {
  referenceTs: '2026-11-01T00:00:00.000Z',
  categoryId: 3,
  reporter: { id: 9, count: 50, status: 'CLOSED', categoryId: 3, cursor: { createdAt: '2026-06-01T10:00:00.000000Z', id: 77 } },
  openIncident: { id: 5, latitude: 36.72, longitude: -4.42 },
  c5IncidentId: 1,
}

describe('catálogo de consultas (criterio 1)', () => {
  it('cada consulta tiene su fichero capturado y tantos parámetros como $n', async () => {
    for (const query of QUERIES) {
      const sql = await loadQuerySql(query.file)
      assert.equal(query.params(CONTEXT).length, countParameters(sql), query.id)
    }
  })

  it('todos los ficheros capturados están en el catálogo', async () => {
    const files = (await readdir(QUERIES_DIR)).filter(file => file.endsWith('.sql'))
    const used = new Set(QUERIES.map(query => query.file))
    assert.deepEqual(files.filter(file => !used.has(file)), [])
  })

  it('por defecto mide C1 a C5 sin todas las formas de C4, y --all las añade', () => {
    const groups = new Set(selectQueries().map(query => query.group))
    assert.deepEqual([...groups].sort(), ['C1', 'C2', 'C3', 'C4', 'C5'])
    assert.ok(selectQueries({ all: true }).length > selectQueries().length)
  })

  it('C1 y C2 se miden también con el plan genérico', () => {
    for (const query of QUERIES.filter(q => q.group === 'C1' || q.group === 'C2')) {
      assert.deepEqual(query.modes, ['custom', 'generic'], query.id)
    }
  })
})

describe('SQL de los parámetros', () => {
  it('escapa las comillas de las cadenas y no admite números infinitos', () => {
    assert.equal(sqlLiteral("O'Brien"), "'O''Brien'")
    assert.equal(sqlLiteral(false), 'false')
    assert.throws(() => sqlLiteral(Infinity), QueryError)
  })

  it('EXECUTE lleva los valores en orden', () => {
    assert.equal(buildExecute('q', [{ type: 'bigint', value: 1 }, { type: 'varchar', value: 'OPEN' }]), "execute q(1, 'OPEN')")
  })

  it('detecta un $n que falta', () => {
    assert.throws(() => countParameters('select $1, $3'), QueryError)
  })

  it('regresión: la siembra de C5 no repite claves de adjunto aunque la incidencia de C5 esté entre las primeras', () => {
    const prefixes = [...seedSql({ c5IncidentId: 1 }).matchAll(/'([a-z]+-)' \|\| /g)].map(match => match[1])
    assert.equal(prefixes.length, 2)
    assert.notEqual(prefixes[0], prefixes[1])
  })

  it('rechaza un contexto sin incidencias', () => {
    assert.throws(() => parseContext('{"referenceTs": null}'), QueryError)
  })
})
