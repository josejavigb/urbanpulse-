-- Departamentos a los que pertenece cada tecnico (P1, spec identity/011, RF11, V1-04).
-- Un tecnico puede pertenecer a varios departamentos o a ninguno. Las dos tablas son de identity, asi que
-- las claves ajenas estan permitidas (ADR-0003). Los departamentos no se borran (baja logica), asi que no hace
-- falta "on delete": la pertenencia a un departamento dado de baja se conserva, pero deja de contar.

create table user_departments (
    user_id       bigint not null,
    department_id bigint not null,
    constraint user_departments_pkey primary key (user_id, department_id),
    constraint user_departments_user_fkey foreign key (user_id) references users (id),
    constraint user_departments_department_fkey foreign key (department_id) references departments (id)
);

-- Para saber que tecnicos tiene un departamento (los avisos de lifecycle, spec identity/011)
create index user_departments_department_idx on user_departments (department_id);
