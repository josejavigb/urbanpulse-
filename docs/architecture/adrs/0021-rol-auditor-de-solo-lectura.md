---
status: proposed
date: 2026-12-05
---

# Añadir el rol AUDITOR, de solo lectura de la auditoría

Derivado del [DD-003](../../design-docs/DD-003-servicio-auditoria.md) (RF02, 7.5 y sección 8) y del [DD-001](../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (7.5). El servicio que protege está en el [ADR-0020](0020-servicio-de-auditoria-con-base-de-datos-propia.md).

## Contexto

- La segunda iteración pide un panel de análisis de la auditoría para un rol nuevo, el auditor, y para los administradores (F5). El enunciado inicial ya hablaba de "analistas" (RF02).
- Hoy hay cuatro roles (ciudadano, operador, técnico y administrador) y solo el `ADMIN` consulta la auditoría (`GET /api/v1/audit-logs`, spec `identity/008`).
- Cada acción protegida exige su rol en el servicio con `requireAnyRole`, y `ADMIN` no hereda los demás roles (spec `identity/005`). Sin Spring Security (ADR-0001; ADR-0007 rechazado).
- Criterio medible (DD-003, RF02): auditor y administrador leen la auditoría (200); cualquier otro rol recibe 403 y sin token, 401. Nadie puede modificar un registro.

## Opciones consideradas

1. Un rol nuevo, `AUDITOR`, que solo lee la auditoría.
2. Seguir como hoy: solo el `ADMIN` consulta la auditoría. No cumple el requisito del rol de auditor.
3. Dar al auditor los permisos del `ADMIN`. Cumple, pero le da más permisos de los necesarios (incidencias, catálogo y cuentas).

## Decisión

Opción 1.

- `AUDITOR` entra en `identity.Role` y en el token (DD-001, 7.5).
- `AUDITOR` y `ADMIN` son los **únicos** roles que acceden al panel y a las rutas de consulta de la auditoría (`/audit/api/v1/...`). El servicio de auditoría verifica la firma del token con la clave pública ([ADR-0024](0024-firmar-los-tokens-con-rs256.md)) y responde 403 a cualquier otro rol.
- El auditor **solo lee**: no gestiona incidencias, catálogo ni cuentas, y nadie, tampoco el `ADMIN`, puede modificar ni borrar un registro.
- Sin herencia de roles (spec `identity/005`): el `ADMIN` accede a la auditoría porque la ruta lo nombra de forma explícita, y el `AUDITOR` no recibe ningún permiso de otro rol.
- Las cuentas de auditor las crea el `ADMIN`, cuando exista el alta de cuentas del personal (issue #210).

## Consecuencias

- (+) Cumple el requisito sin dar más permisos de los necesarios.
- (+) Reutiliza la comprobación de roles de hoy (`requireAnyRole`), sin dependencias nuevas.
- (−) Un rol más en `identity` y en el token, y en las pruebas de permisos de las rutas de la auditoría.
- (−) Hasta que exista el alta de cuentas del personal (issue #210), no hay forma desde la aplicación de crear un auditor.

## Verificación

Pruebas web de las rutas de consulta de la auditoría con cada rol: `AUDITOR` y `ADMIN`, 200; ciudadano, operador y técnico, 403; sin token, 401. Ninguna ruta pública de escritura en el contrato OpenAPI del servicio.
