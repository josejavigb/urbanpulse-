-- Los que aportan a las consultas de auditoria (spec lifecycle/024, medicion.md): el listado por fecha, y las acciones
-- de una persona junto con su ultimo nombre
create index ix_audit_events_occurred on audit_events (occurred_at, event_id);
create index ix_audit_events_actor on audit_events (actor_id, occurred_at, event_id);
