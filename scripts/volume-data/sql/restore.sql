-- Restaurar la base de trabajo desde una plantilla (spec incidents/010, criterio 5 y decisión 2). Se ejecuta en la base
-- postgres con las variables de psql work_db (la base de trabajo configurada) y template_db (urbanpulse_ref_<N>).
-- Solo reemplaza work_db: nunca una plantilla ni una base del sistema. La base de la restauración anterior se borra
-- aquí, al empezar la nueva, así que se puede inspeccionar hasta entonces.

select :'work_db' = :'template_db'
           or :'work_db' like 'urbanpulse\_ref\_%'
           or :'work_db' in ('postgres', 'template0', 'template1')
           or :'template_db' not like 'urbanpulse\_ref\_%' as refused,
       exists (select 1 from pg_database where datname = :'template_db') as template_exists,
       exists (select 1 from pg_stat_activity where datname = :'template_db') as template_busy \gset

\if :refused
\warn 'Base de trabajo:' :work_db ' · plantilla:' :template_db
do
$$
    begin
        raise exception 'restore solo reemplaza la base de trabajo configurada, y solo desde una plantilla urbanpulse_ref_<N>';
    end
$$;
\endif

\if :template_exists
\else
\warn 'Plantilla:' :template_db
do
$$
    begin
        raise exception 'No existe la plantilla: créala con generate --size <N>';
    end
$$;
\endif

-- Antes de borrar nada: con sesiones en la plantilla, la copia fallaría y la base de trabajo ya no existiría
\if :template_busy
\warn 'Plantilla:' :template_db
do
$$
    begin
        raise exception 'La plantilla tiene sesiones abiertas: ciérralas y repite. No se ha borrado nada';
    end
$$;
\endif

-- WITH (FORCE) cierra las sesiones que sigan abiertas en la base de trabajo, también las del backend
drop database if exists :"work_db" with (force);
-- FILE_COPY copia los ficheros de la plantilla: segundos incluso con un millón de incidencias
create database :"work_db" template :"template_db" strategy file_copy;
