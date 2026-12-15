-- Usuarios generados (spec incidents/010, "Datos" y decisión 10): un ciudadano por cada 10 incidencias (como mínimo
-- 50), 10 operadores y 30 técnicos. Se añaden a los del perfil dev, que ya están en la plantilla.
-- Se crean con un valor de password_hash que no es un hash BCrypt, así que no corresponde a ninguna contraseña. Después,
-- los 50 primeros ciudadanos y todo el personal generado reciben la contraseña del perfil dev para el kit de k6 (spec
-- shared/002, decisión 12); los demás siguen sin poder iniciar sesión.

begin;

do
$$
    begin
        if not exists (select 1 from users where email = 'ciudadano@urbanpulse.dev') then
            raise exception 'Falta el ciudadano del perfil dev (ciudadano@urbanpulse.dev): la plantilla se crea con el perfil dev';
        end if;
    end
$$;

create temp table vd_user_counts as
select greatest((p.distribution #>> '{users,minCitizens}')::integer,
                p.size / (p.distribution #>> '{users,incidentsPerCitizen}')::integer) as citizens,
       (p.distribution #>> '{users,operators}')::integer                               as operators,
       (p.distribution #>> '{users,technicians}')::integer                             as technicians
from vd_params p;

insert into users (id, email, password_hash, full_name, role, created_at)
select (select max(id) from users) + row_number() over (order by kind.ord, n),
       'carga-' || lower(kind.role) || '-' || lpad(n::text, 7, '0') || '@volumen.urbanpulse.invalid',
       '!sin-inicio-de-sesion',
       kind.label || ' de carga ' || n,
       kind.role,
       p.reference_at - interval '400 days'
from vd_params p
         cross join vd_user_counts c
         cross join lateral (values (1, 'CITIZEN', 'Ciudadano', c.citizens),
                                    (2, 'OPERATOR', 'Operador', c.operators),
                                    (3, 'TECHNICIAN', 'Técnico', c.technicians)) as kind(ord, role, label, total)
         cross join lateral generate_series(1, kind.total) as n;

-- Cuentas del kit de k6 (spec shared/002, decisión 12): los 50 primeros ciudadanos generados por número (todos si hay
-- menos) y todo el personal generado entran con la contraseña del perfil dev. El hash se copia de la cuenta dev de la
-- plantilla, así que el SQL no lleva ningún hash ni ningún secreto nuevo
update users
set password_hash = (select password_hash from users where email = 'ciudadano@urbanpulse.dev')
where email like '%@volumen.urbanpulse.invalid'
  and (role in ('OPERATOR', 'TECHNICIAN')
    or (role = 'CITIZEN' and substring(email from '^carga-citizen-([0-9]{7})@')::integer <= 50));

-- Los usuarios del perfil dev se crean con la hora de la plantilla (db/seed/afterMigrate.sql), después de sus acciones
-- generadas: aquí pasan a la misma fecha que los generados, así que la tabla tampoco depende del día de la generación
update users
set created_at = (select reference_at - interval '400 days' from vd_params)
where email like '%@urbanpulse.dev';

-- Quién hace cada acción: los ciudadanos generados reportan; el personal, el del perfil dev más el generado
create temp table vd_citizens as
select row_number() over (order by id) - 1 as idx, id
from users
where role = 'CITIZEN'
  and email like '%@volumen.urbanpulse.invalid';

create temp table vd_operators as
select row_number() over (order by id) - 1 as idx, id
from users
where role = 'OPERATOR';

-- Cada técnico generado pertenece a un departamento activo, por turnos en orden de id (spec lifecycle/010, D-L21).
-- Los del perfil dev ya traen los suyos (db/seed/afterMigrate.sql)
insert into user_departments (user_id, department_id)
select t.id, d.id
from (select row_number() over (order by id) - 1 as idx, id
      from users
      where role = 'TECHNICIAN'
        and email like '%@volumen.urbanpulse.invalid') as t
         join (select row_number() over (order by id) - 1 as idx, count(*) over () as total, id
               from departments
               where active) as d on d.idx = t.idx % d.total;

-- Los técnicos de cada departamento activo, numerados dentro de él: quien empieza una incidencia es de su
-- departamento asignado, como exige :start (spec lifecycle/010)
create temp table vd_technicians as
select ud.department_id,
       row_number() over (partition by ud.department_id order by u.id) - 1 as idx,
       count(*) over (partition by ud.department_id)                       as total,
       u.id
from users u
         join user_departments ud on ud.user_id = u.id
         join departments d on d.id = ud.department_id and d.active
where u.role = 'TECHNICIAN';

do
$$
    begin
        if exists (select 1
                   from categories c
                   where not exists (select 1 from vd_technicians t where t.department_id = c.department_id)) then
            raise exception 'Hay un departamento con categorías y sin técnicos: ninguna incidencia suya podría empezarse';
        end if;
    end
$$;

create temp table vd_dev_citizen as
select id
from users
where email = 'ciudadano@urbanpulse.dev';

commit;
