-- Reporte del ciudadano separado de la incidencia operativa (P2, spec incidents/018, ADR-0029).
-- Cada reporte guarda lo que aportó el ciudadano al darlo de alta. Su id es el de la incidencia con la que nació
-- y no cambia nunca: así /incidents/{id} sigue siendo su URL. incident_id es la incidencia operativa vigente.

create table reports (
    id                 bigint                      not null,
    incident_id        bigint                      not null,
    reporter_id        bigint                      not null,
    title              varchar(200)                not null,
    description        varchar(5000),
    category_id        bigint,
    latitude           double precision            not null,
    longitude          double precision            not null,
    location_source    varchar(255)                not null,
    accuracy_meters    double precision,
    normalized_address varchar(255),
    created_at         timestamp(6) with time zone not null,
    constraint reports_pkey primary key (id),
    constraint reports_incident_id_fkey foreign key (incident_id) references incidents (id),
    constraint reports_location_source_check check (location_source in ('GPS', 'MAP', 'MANUAL')),
    constraint reports_accuracy_meters_check check (accuracy_meters >= 0)
);

-- «Mis incidencias» leerá de aquí (PR 2), con el mismo orden que incidents_reporter_created_idx
create index reports_reporter_created_idx on reports (reporter_id, created_at desc, id desc);
create index reports_incident_id_idx on reports (incident_id);

-- Un reporte por incidencia existente, copia exacta de lo que era del ciudadano
insert into reports (id, incident_id, reporter_id, title, description, category_id, latitude, longitude,
                     location_source, accuracy_meters, normalized_address, created_at)
select id, id, reporter_id, title, description, category_id, latitude, longitude,
       location_source, accuracy_meters, normalized_address, created_at
from incidents;

-- Lo aportado por un ciudadano desde su reporte lleva report_id; lo del personal, nulo
alter table attachments
    add column report_id bigint,
    add constraint attachments_report_id_fkey foreign key (report_id) references reports (id);
alter table comments
    add column report_id bigint,
    add constraint comments_report_id_fkey foreign key (report_id) references reports (id);

update attachments a set report_id = a.incident_id
from incidents i
where i.id = a.incident_id and a.uploader_id = i.reporter_id;

update comments c set report_id = c.incident_id
from incidents i
where i.id = c.incident_id and c.author_id = i.reporter_id;
