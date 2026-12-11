-- Rol AUDITOR, de solo lectura de la auditoria (P1, spec identity/013, ADR-0021). La columna role ya es varchar(20):
-- solo cambia la lista de valores admitidos.

alter table users drop constraint users_role_check;

alter table users add constraint users_role_check
    check (role in ('CITIZEN', 'OPERATOR', 'TECHNICIAN', 'ADMIN', 'AUDITOR'));
