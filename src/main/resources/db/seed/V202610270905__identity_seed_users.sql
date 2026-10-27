-- Usuarios de ejemplo, UNO POR ROL, SOLO PARA DESARROLLO (spec identity/003, ADR-0005).
-- Solo se cargan con el perfil dev (application-dev.yml). Nunca en un entorno real.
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
        'Administrador de ejemplo', 'ADMIN', now())
on conflict (email) do nothing;
