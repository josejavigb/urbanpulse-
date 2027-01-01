-- La otra incidencia de una union o una separacion (spec lifecycle/030). Calculada desde payload: se rellena sin
-- modificar el registro, tambien en los eventos que llegaron con el dato antes de esta migracion
alter table audit_events
    add column related_incident_uuid uuid
        generated always as (cast(payload ->> 'relatedIncidentUuid' as uuid)) stored;

create index ix_audit_events_related_incident
    on audit_events (related_incident_uuid, occurred_at, event_id)
    where related_incident_uuid is not null;

-- El periodo que corta una union se guarda, pero no es un tiempo real de tramite
alter table incident_state_periods
    add column ended_by_merge boolean not null default false;
