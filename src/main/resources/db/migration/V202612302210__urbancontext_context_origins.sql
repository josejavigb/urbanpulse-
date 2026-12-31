-- Referencias internas, sin FK entre módulos. La foto/selección permanece en su origen.
create table urban_context_origins (
    incident_id bigint primary key,
    -- Si llega la unión antes del split, aún se desconoce el reporte de origen.
    origin_id bigint,
    incident_uuid uuid not null,
    active boolean not null,
    occurred_at timestamptz not null,
    districts_changed_at timestamptz
);
