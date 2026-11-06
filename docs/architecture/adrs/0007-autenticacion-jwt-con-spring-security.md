---
status: rejected
date: 2026-10-03
---

# Autenticar con JWT sin estado usando Spring Security

## Contexto

- RF01/RF02: hay cuatro roles con permisos distintos (ciudadano, operador, técnico y administrador). El analista llegará más adelante.
- Los apuntes recomiendan una API sin estado con `Authorization: Bearer <token>`.
- **ADR-0001 (aceptado) decidió seguridad mínima:** `spring-security-crypto` y JWT manual con JJWT, sin el framework completo. Además, anticipó que migrar a Spring Security requeriría su propio ADR: es este.
- La propuesta v12 asigna a P1 la "infra de errores y seguridad (JWT)", y cada bloque aplica sus permisos.
- Escribir nuestro propio filtro de autenticación y autorización es una fuente conocida de vulnerabilidades: rutas sin proteger, validación incompleta del token, 401/403 mal devueltos.

## Opciones consideradas

1. JWT a mano: filtro propio + JJWT + comprobación de roles en cada controlador.
2. Spring Security + `spring-boot-starter-oauth2-resource-server`, validando JWT firmados con HS256 por la propia API (`NimbusJwtEncoder`/`NimbusJwtDecoder`).
3. Proveedor de identidad externo (Keycloak, o Amazon Cognito en AWS).

## Decisión

Opción 2.

- `POST /api/v1/auth/login` devuelve un access token de vida corta (1 h) con los claims `sub` (id de usuario) y `roles`. Los refresh tokens quedan fuera de la v1.
- Cada endpoint declara su autorización con `@PreAuthorize("hasRole('OPERATOR')")`. Cada módulo declara las suyas.
- Contraseñas con BCrypt (`PasswordEncoder` de Spring Security).
- El secreto de firma se lee de la variable de entorno `JWT_SECRET`. **Nunca va en el repositorio**; en local se usa `.env`, que está en `.gitignore`.
- 401 (sin token o token inválido) y 403 (sin permiso) se devuelven como ProblemDetail (ADR-0008).
- Se eliminan las dependencias JJWT, que pasan a ser redundantes.

## Consecuencias

- (+) No escribimos criptografía ni filtros, así que hay menos superficie de error.
- (+) Los permisos se prueban con MockMvc (`jwt()` / `@WithMockUser`).
- (+) Para migrar a Cognito en AWS solo cambia el emisor (`issuer-uri`), porque el resource server ya está preparado.
- (−) Spring Security tiene curva de aprendizaje.
- (−) Si se acepta, sustituye la parte de seguridad de ADR-0001 (`status: accepted (seguridad sustituida por 0007)`) y hay que actualizar el README.
- Por qué ahora: ADR-0001 acepta que la solución manual "no escala si la gestión de permisos se complica", y con 4 roles distintos y permisos por endpoint en los 5 bloques ya se complica desde la v1.

## Verificación

Por cada endpoint protegido, hay un test web sin token (401), con un rol incorrecto (403) y con el rol correcto (2xx).

## Rechazo

Rechazado para la v1 el 2026-10-30 (issue #12). Manda el JWT manual de ADR-0001, que ya está implantado y cubre lo que se esperaba de este ADR:

- Login con un JWT de 1 h, con `sub` y `roles` (spec `identity/003`), y contraseñas con BCrypt de `spring-security-crypto`.
- Un rol por acción con `CurrentUserService.requireAnyRole(...)` en el servicio, con el 401 y el 403 `FORBIDDEN` comunes en ProblemDetail (spec `identity/005`). Los permisos sobre recursos concretos (por ejemplo, "solo su dueño") se comprueban después del rol, en el mismo servicio.
- Cada acción protegida tiene sus tests de 401, 403 y éxito.

Cambiar ahora a Spring Security obligaría a rehacer la autenticación y los tests de todos los módulos justo antes de la entrega, sin un problema medido que lo justifique.

Se puede retomar con un ADR nuevo al desplegar en AWS (por ejemplo, para usar Cognito como emisor del token) o si los permisos dejan de caber en un rol por acción.
