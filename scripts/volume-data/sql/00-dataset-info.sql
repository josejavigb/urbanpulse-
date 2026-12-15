-- Tablas propias de la carga por SQL (spec incidents/010, "Datos"). Solo existen en las bases generadas, nunca en la
-- de la aplicación: no son una migración de Flyway.

-- Identifica el conjunto de datos (criterio 6, decisión 6). Una sola fila; la rellena 90-dataset-info.sql al final.
create table dataset_info (
    id              integer primary key default 1 check (id = 1),
    seed            bigint       not null,
    size            integer      not null,
    reference_date  date         not null,
    distribution    jsonb        not null,
    script_version  varchar(20)  not null,
    flyway_version  varchar(50)  not null,
    generated_at    timestamptz  not null,
    -- Se rellena solo cuando verify termina sin reglas incumplidas: restore no copia una plantilla sin verificar
    verified_at     timestamptz,
    table_counts    jsonb        not null,
    -- SHA-256 de lo que entra (semilla, tamaño, fecha, reparto y versiones): con lo mismo sale lo mismo
    fingerprint     char(64)     not null
);

-- Distrito de cada incidencia generada (decisión 5): el del contexto urbano está dentro de un JSON interno de otro
-- módulo, así que la carga lo guarda aparte
create table volume_incident_districts (
    incident_id bigint      primary key references incidents (id),
    district    varchar(60) not null
);
