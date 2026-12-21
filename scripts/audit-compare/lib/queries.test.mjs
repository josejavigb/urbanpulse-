import assert from 'node:assert/strict'
import { describe, it } from 'node:test'
import { CUTOFF_SQL, MONOLITH_SQL, parseMonolith, parseRows, SERVICE_SQL } from './queries.mjs'

describe('consultas', () => {
  for (const [name, sql] of Object.entries({ CUTOFF_SQL, MONOLITH_SQL, SERVICE_SQL })) {
    it(`${name} es una sola sentencia SELECT`, () => {
      assert.match(sql, /^select /)
      assert.equal(sql.trimEnd().indexOf(';'), sql.trimEnd().length - 1)
      assert.doesNotMatch(sql, /\b(insert|update|delete|drop|alter|create|truncate|grant|copy)\b/i)
    })
  }

  it('el corte es un minuto antes de ahora', () => {
    assert.match(CUTOFF_SQL, /now\(\) - interval '1 minute'/)
  })

  it('las fechas entran entrecomilladas por psql', () => {
    for (const sql of [MONOLITH_SQL, SERVICE_SQL]) {
      assert.match(sql, /:'since'::timestamptz/)
      assert.match(sql, /:'until'::timestamptz/)
      assert.doesNotMatch(sql, /:(since|until)\b/)
    }
  })

  it('el monolito lee registro, pendientes y rechazados de una vez', () => {
    assert.match(MONOLITH_SQL, /from audit_logs[\s\S]+union all[\s\S]+from event_publication[\s\S]+union all[\s\S]+from failed_events/)
    assert.match(MONOLITH_SQL, /completion_date is null and event_type = 'com\.urbanpulse\.backend\.shared\.AuditableAction'/)
    assert.match(MONOLITH_SQL, /destination = 'audit'/)
  })

  it('no saca el texto del detalle ni nombres, solo la huella', () => {
    assert.match(MONOLITH_SQL, /'detailMd5', md5\(detail\)/)
    assert.match(SERVICE_SQL, /'detailMd5', md5\(t\.detail\)/)
    for (const sql of [MONOLITH_SQL, SERVICE_SQL]) assert.doesNotMatch(sql, /actor_name|payload|'detail',|salt/)
  })

  it('el servicio dice si el evento tenía texto', () => {
    assert.match(SERVICE_SQL, /'hasText', e\.detail_hash is not null/)
    assert.match(SERVICE_SQL, /left join audit_event_texts/)
  })
})

describe('lectura de la salida de psql', () => {
  it('una línea JSON por fila, también con finales de Windows y sin filas', () => {
    assert.deepEqual(parseRows('{"a":1}\r\n{"a":2}\n'), [{ a: 1 }, { a: 2 }])
    assert.deepEqual(parseRows('\n'), [])
  })

  it('reparte las filas del monolito por kind', () => {
    const output = '{"kind":"log","eventId":"e1"}\n{"kind":"pending","eventId":"e2","inRange":true}\n{"kind":"rejected","eventId":"e3"}\n'
    assert.deepEqual(parseMonolith(output), {
      logs: [{ eventId: 'e1' }],
      pending: [{ eventId: 'e2', inRange: true }],
      rejected: [{ eventId: 'e3' }],
    })
  })
})
