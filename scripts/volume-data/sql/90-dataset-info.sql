-- Cierre de la carga (spec incidents/010, criterios 6 y 7): las secuencias siguen a los ids generados, event_publication
-- queda vacía para que la aplicación no reenvíe nada al arrancar, y dataset_info identifica los datos.

begin;

-- La carga pone los ids a mano: la aplicación sigue numerando después de ellos
do
$$
    declare
        table_name text;
    begin
        foreach table_name in array array ['users', 'incidents', 'status_changes', 'assignments', 'priority_changes',
            'notifications', 'audit_logs']
            loop
                execute format('select setval(pg_get_serial_sequence(%L, ''id''), coalesce(max(id), 1), max(id) is not null) from %I',
                               table_name, table_name);
            end loop;
    end
$$;

delete from event_publication;

insert into dataset_info (seed, size, reference_date, distribution, script_version, flyway_version, generated_at,
                          table_counts, fingerprint)
select i.seed,
       i.size,
       i.reference_date,
       i.distribution,
       i.distribution ->> 'scriptVersion',
       i.flyway_version,
       now(),
       jsonb_build_object(
               'users', (select count(*) from users),
               'incidents', (select count(*) from incidents),
               'reports', (select count(*) from reports),
               'status_changes', (select count(*) from status_changes),
               'assignments', (select count(*) from assignments),
               'priority_changes', (select count(*) from priority_changes),
               'notifications', (select count(*) from notifications),
               'duplicate_candidates', (select count(*) from duplicate_candidates),
               'audit_logs', (select count(*) from audit_logs),
               'volume_incident_districts', (select count(*) from volume_incident_districts)),
       -- Huella de lo que entra, sin la fecha de generación ni los recuentos (decisión 6). jsonb ordena las claves, así
       -- que el texto es siempre el mismo
       encode(sha256(convert_to(jsonb_build_object(
                                        'seed', i.seed,
                                        'size', i.size,
                                        'referenceDate', i.reference_date,
                                        'distribution', i.distribution,
                                        'scriptVersion', i.distribution ->> 'scriptVersion',
                                        'flywayVersion', i.flyway_version)::text, 'UTF8')), 'hex')
from (select p.*,
             (select version
              from flyway_schema_history
              where success
                and version is not null
              order by installed_rank desc
              limit 1) as flyway_version
      from vd_params p) as i;

commit;

-- Estadísticas al día para el planificador: la plantilla las conserva en cada copia
analyze;
