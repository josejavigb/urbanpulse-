// Consultas de la comparación (spec lifecycle/022). Solo SELECT. Las fechas entran como variables de psql (:'since' y
// :'until'), que psql entrecomilla: nunca se concatenan en el SQL. Cada fila sale como una línea JSON.

const EVENT_TYPE = 'com.urbanpulse.backend.shared.AuditableAction'

/** Fecha en UTC con microsegundos, igual en las dos bases. */
function utc(column) {
  return `to_char((${column}) at time zone 'UTC', 'YYYY-MM-DD"T"HH24:MI:SS.US"Z"')`
}

function inRange(column) {
  return `${column} >= :'since'::timestamptz and ${column} <= :'until'::timestamptz`
}

/** Hasta cuándo se compara: un minuto antes de ahora, con el reloj de la base del monolito. */
export const CUTOFF_SQL = `select ${utc("now() - interval '1 minute'")};\n`

/**
 * Lo que hay en el monolito, en UNA sola sentencia para leerlo de una misma instantánea: audit_logs ('log'), las
 * publicaciones sin completar ('pending') y los rechazados por el servicio ('rejected').
 */
export const MONOLITH_SQL = `select json_build_object(
    'kind', 'log',
    'eventId', event_id,
    'type', action,
    'occurredAt', ${utc('occurred_at')},
    'actorId', actor_id::text,
    'incidentUuid', incident_uuid,
    'fromStatus', from_status,
    'toStatus', to_status,
    'relatedIncidentUuid', related_incident_uuid,
    'resourceType', resource_type,
    'resourceId', resource_id::text,
    'detailMd5', md5(detail))::text
from audit_logs
where ${inRange('occurred_at')}
union all
select json_build_object(
    'kind', 'pending',
    'eventId', serialized_event::jsonb ->> 'eventId',
    'inRange', ${inRange("(serialized_event::jsonb ->> 'occurredAt')::timestamptz")})::text
from event_publication
where completion_date is null and event_type = '${EVENT_TYPE}'
union all
select json_build_object('kind', 'rejected', 'eventId', event_id)::text
from failed_events
where destination = 'audit';
`

/** Lo que hay en el servicio. hasText distingue un texto borrado de un evento que nunca tuvo detalle. */
export const SERVICE_SQL = `select json_build_object(
    'eventId', e.event_id,
    'type', e.type,
    'occurredAt', ${utc('e.occurred_at')},
    'actorId', e.actor_id::text,
    'incidentUuid', e.incident_uuid,
    'fromStatus', e.from_status,
    'toStatus', e.to_status,
    'relatedIncidentUuid', e.related_incident_uuid,
    'resourceType', e.resource_type,
    'resourceId', e.resource_id::text,
    'detailMd5', md5(t.detail),
    'hasText', e.detail_hash is not null)::text
from audit_events e
left join audit_event_texts t on t.event_id = e.event_id
where ${inRange('e.occurred_at')};
`

/** Las filas de la salida de psql -At: una línea JSON por fila. */
export function parseRows(output) {
  return output.split('\n').map(line => line.trim()).filter(Boolean).map(line => JSON.parse(line))
}

/** Reparte las filas de MONOLITH_SQL según su campo kind. */
export function parseMonolith(output) {
  const result = { logs: [], pending: [], rejected: [] }
  const lists = { log: result.logs, pending: result.pending, rejected: result.rejected }
  for (const { kind, ...row } of parseRows(output)) lists[kind].push(row)
  return result
}
