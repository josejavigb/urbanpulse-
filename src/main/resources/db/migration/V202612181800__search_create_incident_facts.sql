-- Tabla de resumen del panel de operación (spec search/012, DD-006 7.3). Solo la escribe search, con eventos y el relleno.
-- Cada dato lleva su instante para aplicar solo lo más nuevo (decisión 3). Una fila puede nacer parcial si un evento llega
-- antes que IncidentCreated, por eso casi todo admite nulos.
create table incident_facts (
    incident_id       bigint       not null primary key,
    category_id       bigint,
    status            varchar(20),
    priority          varchar(20),
    department_id     bigint,
    report_count      integer      not null default 1,
    created_at        timestamptz,
    first_resolved_at timestamptz,
    closed_at         timestamptz,
    status_at         timestamptz,
    priority_at       timestamptz,
    department_at     timestamptz,
    district_at       timestamptz,
    last_event_at     timestamptz
);

create index idx_incident_facts_created_at on incident_facts (created_at);

-- Distritos de cada incidencia: 0, 1 o varios, sin elegir uno (spec search/012, decisión 5)
create table incident_fact_districts (
    incident_id bigint      not null references incident_facts (incident_id) on delete cascade,
    district_id varchar(200) not null,
    primary key (incident_id, district_id)
);

create index idx_incident_fact_districts_district on incident_fact_districts (district_id, incident_id);
