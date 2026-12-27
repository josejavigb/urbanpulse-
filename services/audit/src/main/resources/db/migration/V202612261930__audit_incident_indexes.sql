-- Cada cambio de estado lee los eventos de su incidencia y borra sus periodos (spec lifecycle/024, medicion.md)
create index ix_audit_events_incident on audit_events (incident_uuid, occurred_at, event_id);
create index ix_incident_state_periods_incident on incident_state_periods (incident_uuid);
