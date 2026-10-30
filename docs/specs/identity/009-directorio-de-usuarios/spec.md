---
estado: implementada    # borrador | aprobada | implementada
modulo: identity        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF14]              # da el correo del destinatario para el segundo canal de notificaciones (ADR-0013)
autor: Ignacio
fecha: 2026-10-30
---

# 009 · Correo de un usuario para otros módulos

Issue: #121

## Objetivo

Con ADR-0013 aceptado, `lifecycle` envía por correo las notificaciones de los usuarios que lo piden (spec `lifecycle/005`). Para eso necesita la dirección de correo del destinatario, y hoy ninguna fachada pública de `identity` la da: solo la tiene `identity.domain.User`, que es interna (ADR-0003).

Esta spec añade a la API pública de `identity` una fachada nueva, `UserDirectory`, con un único método: `emailOf(userId)`.

## Alcance

- Incluye:
  - `identity.UserDirectory`, una interfaz en el paquete raíz con `Optional<String> emailOf(Long userId)`.
  - Su implementación con la base de datos, interna de `identity`.
- Fuera de alcance:
  - Endpoints: no cambia la API REST ni `docs/api/openapi.json`.
  - Verificar el correo al registrarse: `identity` guarda el que da el usuario, normalizado (spec `identity/003`). Es la deuda D-L13 que propone la spec `lifecycle/005`.
  - Otros datos del usuario (nombre, rol…): se añadirán a `UserDirectory` cuando alguna spec los necesite.
  - Las preferencias de correo y el envío: son de `lifecycle` (spec `lifecycle/005`).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test.

1. Dado un usuario registrado, cuando otro módulo llama a `emailOf(id)`, entonces devuelve su correo, tal como está guardado: sin espacios alrededor y en minúsculas (spec `identity/003`).
2. Dado un id que no existe, o `null`, cuando se llama a `emailOf`, entonces devuelve vacío y no lanza nada.
3. Dado que se llama fuera de una petición HTTP (por ejemplo, desde un listener asíncrono), cuando se llama a `emailOf`, entonces funciona igual: no lee el usuario actual ni exige ningún rol.
4. Dado un test de otro módulo que simula `UserDirectory` con `@MockitoBean`, cuando la aplicación arranca, entonces arranca sin problema, igual que con `CatalogService`.
5. Después del cambio, `ModularityTests` pasa y `./mvnw -B verify` pasa entero.

## Contrato (ADR-0008)

No hay endpoints nuevos. Cambia la API pública de `identity`:

```java
// identity/UserDirectory.java (API pública)
/**
 * Datos de los usuarios para otros módulos (spec identity/009). No lee el usuario actual ni exige ningún rol:
 * se puede llamar desde un listener.
 */
public interface UserDirectory {

    /** El correo del usuario, normalizado. Vacío si no existe o el id es null. */
    Optional<String> emailOf(Long userId);
}
```

Uso desde `lifecycle` (spec `lifecycle/005`):

```java
userDirectory.emailOf(notification.getRecipientId())
        .ifPresentOrElse(email -> send(email, notification), () -> markFailed(notification));
```

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Sin cambios de esquema: usa la tabla `users` que ya existe.

## Impacto en otros módulos

- **lifecycle (P3):** la spec `lifecycle/005` ya puede pasar a plan con `UserDirectory.emailOf`. En sus tests, simula `UserDirectory` con `@MockitoBean`.
- **Resto:** nada.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` El método es `UserDirectory.emailOf(Long userId)` y devuelve `Optional<String>` (respuesta de Ignacio a la pregunta b de la spec `lifecycle/005`, PR #108).
- `[CONFIRMADO]` Va en una fachada nueva, no en `CatalogService` ni en `CurrentUserService`: la primera es del catálogo y la segunda, del usuario de la petición (issue #121).
- `[INFERIDO]` No se audita ni se registra en el log cada consulta del correo: es una lectura interna entre módulos, sin una acción del usuario detrás. Los logs no llevan el correo (dato personal, `AGENTS.md`).
- `[INFERIDO]` La implementación es package-private, como `DatabaseCatalogService`, para que nadie fuera de `identity` dependa de ella.

## Preguntas abiertas

- Ninguna.
