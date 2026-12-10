-- Usuarios de ejemplo, UNO POR ROL, SOLO PARA DESARROLLO (spec identity/003, ADR-0005). Al final, el personal de la
-- demo (spec identity/010).
-- Es un callback de Flyway (afterMigrate), no una migracion con version: se ejecuta despues de cada migrate, solo
-- con el perfil dev (application-dev.yml anade db/seed a las locations), y no queda en el historial de Flyway.
-- Asi se puede arrancar con y sin dev sobre la misma base de datos. "on conflict do nothing" lo hace repetible.
-- Contrasena de todos: urbanpulse-dev (documentada en docs/deployment.md). El hash es BCrypt.
-- El ciudadano va primero: en una base de datos nueva recibe el id 1, al que se atribuyen las incidencias
-- anteriores a la migracion incidents_add_reporter_and_location (deuda D-09).

insert into users (email, password_hash, full_name, role, created_at)
values ('ciudadano@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Ciudadana de ejemplo', 'CITIZEN', now()),
       ('operador@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Operador de ejemplo', 'OPERATOR', now()),
       ('tecnico@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Tecnica de ejemplo', 'TECHNICIAN', now()),
       ('admin@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Administrador de ejemplo', 'ADMIN', now()),
       -- Solo lee la auditoria (spec identity/013)
       ('auditor@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Auditora de ejemplo', 'AUDITOR', now())
on conflict (email) do nothing;

-- Mas personal de ejemplo para los datos sinteticos de la demo (spec identity/010): 3 operadores y 8 tecnicos, con la
-- misma contrasena de desarrollo. Asi el historial y los comentarios vienen de varias personas.
insert into users (email, password_hash, full_name, role, created_at)
values ('operador2@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Lucia Moreno Ruiz', 'OPERATOR', now()),
       ('operador3@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Javier Ortega Castillo', 'OPERATOR', now()),
       ('operador4@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Carmen Delgado Vega', 'OPERATOR', now()),
       ('tecnico2@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Antonio Navarro Gil', 'TECHNICIAN', now()),
       ('tecnico3@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Elena Romero Diaz', 'TECHNICIAN', now()),
       ('tecnico4@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Francisco Torres Molina', 'TECHNICIAN', now()),
       ('tecnico5@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Isabel Jimenez Ramos', 'TECHNICIAN', now()),
       ('tecnico6@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Manuel Serrano Blanco', 'TECHNICIAN', now()),
       ('tecnico7@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Rocio Medina Suarez', 'TECHNICIAN', now()),
       ('tecnico8@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'David Castro Ortiz', 'TECHNICIAN', now()),
       ('tecnico9@urbanpulse.dev', '$2a$10$CPH9AYRhNw8hk2z/Zim.de5Epacy.u1PKIfOeGI1EZu3FFOfp1A2C',
        'Pilar Rubio Marin', 'TECHNICIAN', now())
on conflict (email) do nothing;

-- Departamentos de los tecnicos de ejemplo (spec identity/011): cada departamento tiene al menos un tecnico, y tres
-- tecnicos tienen dos. Se buscan por correo y por nombre del departamento, no por id, para que no dependa del orden de
-- las migraciones. Un departamento que alguien haya renombrado no se encuentra y simplemente no se asigna.
insert into user_departments (user_id, department_id)
select u.id, d.id
from (values ('tecnico@urbanpulse.dev', 'Vía pública'),
             ('tecnico@urbanpulse.dev', 'Alumbrado público'),
             ('tecnico2@urbanpulse.dev', 'Aguas y saneamiento'),
             ('tecnico3@urbanpulse.dev', 'Alumbrado público'),
             ('tecnico4@urbanpulse.dev', 'Limpieza y residuos'),
             ('tecnico5@urbanpulse.dev', 'Movilidad'),
             ('tecnico6@urbanpulse.dev', 'Parques y jardines'),
             ('tecnico7@urbanpulse.dev', 'Vía pública'),
             ('tecnico8@urbanpulse.dev', 'Limpieza y residuos'),
             ('tecnico8@urbanpulse.dev', 'Parques y jardines'),
             ('tecnico9@urbanpulse.dev', 'Aguas y saneamiento'),
             ('tecnico9@urbanpulse.dev', 'Movilidad')) as m (email, department)
join users u on u.email = m.email
join departments d on d.name = m.department
on conflict do nothing;

-- Equipos de ejemplo (spec identity/014). Solo en un departamento que todavia no tiene equipos, y los miembros solo en
-- los equipos que se crean en este arranque: volver a arrancar no duplica nada ni deshace lo que haya cambiado el ADMIN
-- (un equipo renombrado no vuelve con el nombre antiguo, ni un miembro quitado). Se buscan por nombre del departamento
-- y por correo, como las pertenencias, y cada miembro tiene que ser tecnico del departamento del equipo.
with seeded as (
    insert into teams (department_id, name)
    select d.id, t.name
    from (values ('Brigada de alumbrado', 'Alumbrado público'),
                 ('Brigada de vía pública', 'Vía pública')) as t (name, department)
    join departments d on d.name = t.department
    where not exists (select 1 from teams x where x.department_id = d.id)
    on conflict do nothing
    returning id, department_id, name
)
insert into team_members (team_id, user_id)
select s.id, u.id
from (values ('Brigada de alumbrado', 'Alumbrado público', 'tecnico@urbanpulse.dev'),
             ('Brigada de alumbrado', 'Alumbrado público', 'tecnico3@urbanpulse.dev'),
             ('Brigada de vía pública', 'Vía pública', 'tecnico@urbanpulse.dev'),
             ('Brigada de vía pública', 'Vía pública', 'tecnico7@urbanpulse.dev')) as m (team, department, email)
join departments d on d.name = m.department
join seeded s on s.department_id = d.id and s.name = m.team
join users u on u.email = m.email and u.role = 'TECHNICIAN'
join user_departments ud on ud.user_id = u.id and ud.department_id = d.id
on conflict do nothing;
