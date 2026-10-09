---
status: proposed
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
