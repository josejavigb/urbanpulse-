# Plan · identity/009 · Correo de un usuario para otros módulos

Spec: [spec.md](spec.md) · Issue: #121 (`Closes #121`) · Rama: `feature/identity-user-directory`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el proyecto compilando y con los tests en verde. En Windows, `mvnw.cmd` en lugar de `./mvnw`.

Ficheros de `identity` (P1), en `src/main/java/com/urbanpulse/backend/identity/`:

- **Nuevo, API pública:** `UserDirectory.java`.
- **Nuevo, interno:** `auth/DatabaseUserDirectory.java`, package-private, junto a `AuthService`, que ya trabaja con los usuarios.

### 0. Línea base

- Ejecutar la suite desde cero.
- Verificar: `./mvnw -B clean verify`.
- [x] Hecho

### 1. `UserDirectory` y su implementación

- Ficheros:
  - `identity/UserDirectory.java`: la interfaz del contrato de la spec, con su Javadoc.
  - `identity/auth/DatabaseUserDirectory.java`: `@Service` package-private. `emailOf` devuelve vacío con `null` y, si no, `userRepository.findById(userId).map(User::getEmail)`. No usa `CurrentUserService` ni escribe el correo en los logs.
- Test que lo demuestra: `identity/auth/DatabaseUserDirectoryIntegrationTest` (Testcontainers, `@Transactional`, con usuarios creados en el propio test con `User.register`):
  - criterio 1: con un usuario registrado como `"  Persona@Ejemplo.ES "`, `emailOf` devuelve `persona@ejemplo.es`;
  - criterio 2: con un id que no existe y con `null`, vacío;
  - criterio 3: se llama sin ninguna petición en curso (`RequestContextHolder` vacío, se comprueba en el test) y responde igual.
- Verificar: `./mvnw -Dtest=DatabaseUserDirectoryIntegrationTest test` y después `./mvnw -B verify`.
- [x] Hecho

### 2. Simularlo desde otro módulo y fronteras

- Ficheros (solo tests): `identity/UserDirectoryMockedIntegrationTest.java`, como `CatalogServiceMockedIntegrationTest`.
- Test que lo demuestra:
  - criterio 4: con `@MockitoBean UserDirectory`, la aplicación arranca y un endpoint cualquiera (`GET /api/v1/categories`) responde 200;
  - criterio 5: `ModularityTests` sigue en verde, porque `UserDirectory` está en el paquete raíz.
- Verificar: `./mvnw -Dtest='UserDirectoryMockedIntegrationTest,ModularityTests' test` y después `./mvnw -B verify`.
- [x] Hecho

### 3. Documentación

- Ficheros:
  - `AGENTS.md`, "Estado de implantación": una línea sobre `identity.UserDirectory.emailOf`, para otros módulos y simulable con `@MockitoBean`.
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`.
  - La spec pasa a `estado: implementada`.
- Verificar: `./mvnw -B verify`.
- [x] Hecho

### 4. Revisión y PR

- Lanzar el subagente `spec-verifier` con la spec y, después, `/code-review` sobre el diff respecto a `develop`.
- Preparar el texto del PR con `Closes #121` y una nota breve para José: ya puede usar `UserDirectory.emailOf` en la spec `lifecycle/005`.

  Ignacio lo revisa y lo abre desde la web.
- [x] Hecho

## Verificación final

- [x] `./mvnw -B verify` en verde: `Tests run: 1048, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (2026-10-30)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterios 1, 2 y 3 → `DatabaseUserDirectoryIntegrationTest`
  - Criterio 4 → `UserDirectoryMockedIntegrationTest`
  - Criterio 5 → `ModularityTests` y `./mvnw -B verify`
- [x] `docs/api/openapi.json`: no cambia (no hay endpoints nuevos; `OpenApiContractTest` en verde).
- [x] `workspace.dsl` y ADR: no cambian.

## ¿Qué haría fallar esto?

- **Otro módulo que use `DatabaseUserDirectory` directamente:** no puede, porque es package-private y está en un subpaquete interno. Lo vigila `ModularityTests`.
- **Que un test de otro módulo deje de arrancar** al simular `UserDirectory`: lo comprueba el paso 2.

## Riesgos y notas

- El correo no está verificado (deuda D-L13 que propone la spec `lifecycle/005`): `emailOf` devuelve el que dio el usuario al registrarse.
- Tras `/code-review`: fuera el `@Transactional` de `emailOf`, como en `DatabaseCatalogService` (`findById` ya abre su transacción de lectura), y la entrada del `CHANGELOG.md` menciona el id `null`. Se deja como está:
  - **El test del criterio 3 corre en el mismo hilo:** sin petición, `CurrentUserService` lanza 401, así que el test ya falla si `emailOf` lee el usuario actual o exige rol.
  - **Cualquier módulo puede pedir el correo:** es lo que pide la spec; quien lo use lo declara en su spec.
  - **Un contexto de Spring más en los tests:** cuesta unos segundos y cada fachada tiene su test, como `CatalogService`.
