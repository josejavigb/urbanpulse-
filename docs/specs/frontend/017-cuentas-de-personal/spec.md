---
estado: implementada        # borrador | aprobada | implementada
modulo: frontend
rf: [RF01, RF02]        # pendiente de la v1 V1-10
autor: Ignacio
fecha: 2026-12-05
---

# 017 · Cuentas de personal en la aplicación

Issue: #210

## Objetivo

La spec `identity/012` deja que el `ADMIN` cree cuentas de personal y las liste desde la API. Esta spec lo lleva al cliente web: una pantalla "Cuentas de personal" en administración, con el formulario del alta y la lista del personal.

Va en la misma PR que `identity/012`. Parte del boceto del issue #210 (correo, rol y departamento), al que se añaden el nombre y la contraseña inicial, que la API necesita.

## Alcance

- Incluye, en `frontend/src/features/identity/admin/`:
  - **Cuentas de personal** (`/admin/staff`): pantalla nueva del `ADMIN` con:
    - el formulario "Nueva cuenta": nombre, correo electrónico, contraseña inicial, rol (Operador o Técnico) y, solo para técnicos, una casilla por cada departamento activo;
    - la lista del personal, con nombre, correo, rol y, en los técnicos, sus departamentos, con "Cargar más".
  - Un acceso a "Cuentas de personal" desde el inicio de administración (`/admin`, spec `frontend/008`) y la ruta nueva, solo para `ADMIN`, en `app/access.ts` y `app/routes.tsx`.
  - El texto de la acción `USER_CREATED` en la auditoría (spec `frontend/008`).
  - Los tipos generados de la API, regenerados con la instantánea nueva. La pantalla de técnicos (spec `frontend/016`) pasa al tipo nuevo sin cambiar su comportamiento.
- Fuera de alcance:
  - Editar, cambiar de rol o dar de baja una cuenta, y cambiar la contraseña (deuda D-I5 de `identity`).
  - Filtrar la lista por rol: la API lo admite, pero con el personal de la v1 no hace falta.
  - Cambiar los departamentos desde esta pantalla: se hace en Técnicos (spec `frontend/016`), donde aparece el técnico recién creado.

## Criterios de aceptación

Cada criterio se convierte en al menos un test (Vitest + Testing Library, con la API simulada con MSW), salvo el 10 y el 11, que se comprueban en la prueba manual.

### Lista

1. Dado un `ADMIN`, cuando abre `/admin`, entonces ve un acceso a "Cuentas de personal". Cuando abre `/admin/staff`, ve cada cuenta de personal con su nombre, su correo y su rol en texto, y en los técnicos sus departamentos o "Sin departamento". Si hay más páginas, aparece "Cargar más" y añade la siguiente con `pageToken`.
2. Dado que la lista o los departamentos activos no cargan (error de red o 5xx), cuando abre la pantalla, entonces ve el error con "Reintentar", como en el resto de pantallas de administración (spec `frontend/008`). Con 401 se cierra la sesión.

### Alta

3. Dado el formulario, cuando el rol elegido es Técnico, entonces se ve una casilla por cada departamento activo (`GET /api/v1/departments`), ninguna marcada. Con Operador no se ven, y lo marcado antes no se envía.
4. Dado el formulario completo, cuando el `ADMIN` pulsa "Crear cuenta", entonces se envía `POST /api/v1/users` con el nombre, el correo, la contraseña, el rol y los ids marcados. Después aparece el aviso "Cuenta de <nombre> creada.", el formulario se vacía y la lista se vuelve a cargar con la cuenta nueva la primera.
5. Dado un campo vacío o no válido (nombre, correo, contraseña de menos de 8 caracteres o rol sin elegir), cuando pulsa "Crear cuenta", entonces el error aparece junto a su campo, con `aria-describedby`, y no se llama a la API.
6. Dado un correo que ya tiene cuenta (409 `EMAIL_ALREADY_REGISTERED`), cuando llega la respuesta, entonces el error aparece junto al campo del correo y se conserva lo escrito. Con 422 `VALIDATION_ERROR`, cada error va junto a su campo según `errors[]`, sin mostrar el mensaje del servidor (ADR-0008).
7. Dado un departamento que otro `ADMIN` ha dado de baja (422 `INVALID_DEPARTMENT`), cuando llega la respuesta, entonces se muestra el error junto a las casillas, se vuelven a pedir los departamentos activos y se conserva lo demás. Al volver a enviar, ya no se envía el departamento dado de baja.
8. Dado cualquier otro error al crear (red o 5xx), cuando llega, entonces se muestra junto al formulario y se conserva lo escrito.

### Acceso

9. Dado un `CITIZEN`, `OPERATOR` o `TECHNICIAN`, cuando abre `/admin/staff`, entonces el guardia de rutas lo lleva a su inicio (spec `frontend/001`). Desde la spec `frontend/019`, en lugar de llevarlo a su inicio le muestra el aviso "Acceso denegado", con "Ir a mi área". El 403 del servidor, por petición directa, lo prueba la spec `identity/012`.

### General

10. La pantalla usa los componentes y los estilos de la base del frontend (spec `frontend/012`), en tema claro y oscuro. Solo añade estilos propios mínimos, reutilizando los de las casillas de Técnicos. El campo de la contraseña es de tipo `password` con `autocomplete="new-password"`.
11. Prueba manual con el backend real a 360 px: el `ADMIN` crea un técnico con un departamento y un operador. Cada uno entra con su contraseña inicial y ve su rol, y el técnico, su departamento, en su perfil. El técnico aparece también en Técnicos. Sin desplazamiento horizontal y con botones de al menos 48 px.

## Contrato

Usa el de la spec `identity/012` (`POST /api/v1/users`, `GET /api/v1/users` y `StaffUserResponse`) y el de departamentos que ya existe (`GET /api/v1/departments`). Los tipos salen de `docs/api/openapi.json` con el generador de siempre.

## Impacto en otros módulos

- **Base del frontend (Nacho):** una ruta nueva en `app/access.ts` y `app/routes.tsx`. No cambia la navegación ni los componentes comunes.
- **Nadie más.**

## Supuestos

- `[CONFIRMADO]` Las pantallas van en la misma PR que el backend, como en #235.
- `[CONFIRMADO]` La pantalla tiene alta y listado, y los departamentos del técnico se marcan en el mismo formulario (decisiones del 2026-12-05).
- `[INFERIDO]` El formulario y la lista van en la misma pantalla, como en Departamentos y Categorías (spec `frontend/008`): el formulario arriba y la lista debajo.
- `[INFERIDO]` La ruta es `/admin/staff` y el título, "Cuentas de personal", como en el boceto del issue #210.

## Preguntas abiertas

Ninguna.
