---
estado: implementada        # borrador | aprobada | implementada
modulo: frontend
rf: [RF02, RF11]        # pendiente de la v1 V1-04
autor: Ignacio
fecha: 2026-12-03
---

# 016 · Departamentos de los técnicos en la aplicación

Issue: #235

## Objetivo

La spec `identity/011` relaciona técnicos y departamentos en el backend. Esta spec lo lleva al cliente web:
- el técnico ve sus departamentos en su perfil;
- el `ADMIN` ve los técnicos y fija los departamentos de cada uno desde administración.

Va en la misma PR que `identity/011`.

## Alcance

- Incluye, en `frontend/src/features/identity/`:
  - **Perfil** (`/profile`, spec `frontend/001`): una fila "Departamentos" para el técnico.
  - **Técnicos** (`/admin/technicians`): pantalla nueva del `ADMIN`. Lista los técnicos con sus departamentos y permite cambiar los de cada uno.
  - Un acceso a "Técnicos" desde el inicio de administración (`/admin`, spec `frontend/008`) y la ruta nueva, solo para `ADMIN`, en `app/access.ts` y `app/routes.tsx`.
  - Los tipos generados de la API, regenerados con la instantánea nueva.
  - En la auditoría (spec `frontend/008`), el texto de la acción `USER_DEPARTMENTS_CHANGED` y del tipo de recurso `USER`.
- Fuera de alcance:
  - Crear cuentas de personal o cambiar roles: es la #210.
  - Usar los departamentos para filtrar la bandeja, el mapa o el detalle: lo harán las specs de #225, #192 y `search`.
  - Gestionar los departamentos desde la pantalla de cada departamento: se hace desde la del técnico.

## Criterios de aceptación

Cada criterio se convierte en al menos un test (Vitest + Testing Library, con la API simulada con MSW), salvo el 9 y el 10. Esos dos se comprueban en la prueba manual, porque los tests no ven estilos ni temas.

### Perfil

1. Dado un técnico con departamentos, cuando abre su perfil, entonces ve la fila "Departamentos" con sus nombres, en el orden en que llegan de la API. Con la lista vacía ve "Sin departamento".
2. Dado un usuario que no es técnico, cuando abre su perfil, entonces no ve la fila "Departamentos".

### Técnicos (solo `ADMIN`)

3. Dado un `ADMIN`, cuando abre `/admin`, entonces ve un acceso a "Técnicos". Cuando abre `/admin/technicians`, ve cada técnico con su nombre, su correo y sus departamentos, o "Sin departamento". Si hay más páginas, aparece "Cargar más" y añade la siguiente con `pageToken`.
4. Dado un técnico de la lista, cuando el `ADMIN` pulsa "Cambiar departamentos", entonces se piden en ese momento los departamentos **activos** (`GET /api/v1/departments`) y los del técnico (`GET /api/v1/users/{id}/departments`, criterio 17 de `identity/011`). Ve una casilla por cada departamento activo, con las del técnico marcadas según esa respuesta y no según la fila, que se actualiza con ella. Mientras cargan no se puede guardar. Así no se pierde al guardar un departamento que otro `ADMIN` haya reactivado o añadido después de cargar la lista (revisión de la PR #280).
5. Dado ese formulario, cuando el `ADMIN` cambia las casillas y guarda, entonces se envía `PUT /api/v1/users/{id}/departments` con los ids marcados, la fila del técnico muestra los departamentos que devuelve la API y aparece un aviso de que se ha guardado. Con todas las casillas desmarcadas se guarda sin departamentos.
6. Dado un error al guardar (422 `INVALID_DEPARTMENT`, por ejemplo porque otro `ADMIN` ha dado de baja un departamento), cuando llega, entonces se muestra el mensaje junto al formulario y se conserva lo marcado. Con 404 `USER_NOT_FOUND` o 422 `USER_NOT_TECHNICIAN`, al guardar o al abrir el formulario, el mensaje lo explica y la lista se vuelve a cargar.
7. Dado que la lista no carga (error de red o 5xx), cuando abre la pantalla, entonces ve el error con "Reintentar", como en el resto de pantallas de administración (spec `frontend/008`). Si lo que no carga son los departamentos al abrir el formulario, el error y "Reintentar" salen en el formulario, sin poder guardar. Con 401 se cierra la sesión.
8. Dado un `CITIZEN`, `OPERATOR` o `TECHNICIAN`, cuando abre `/admin/technicians`, entonces el guardia de rutas lo lleva a su inicio (spec `frontend/001`). Desde la spec `frontend/019`, en lugar de llevarlo a su inicio le muestra el aviso "Acceso denegado", con "Ir a mi área".

### General

9. La pantalla y el perfil usan los componentes y los estilos de la base del frontend (spec `frontend/012`), en tema claro y oscuro, sin estilos propios salvo los mínimos de la lista.
10. Prueba manual con el backend real a 360 px: el `ADMIN` cambia los departamentos de un técnico, entra como ese técnico y los ve en su perfil. Sin desplazamiento horizontal y con botones de al menos 48 px.

## Contrato

No cambia la API: usa la de la spec `identity/011` (`GET /api/v1/users?role=TECHNICIAN`, `PUT /api/v1/users/{id}/departments` y `departments` en `GET /api/v1/users/me`) y la de departamentos que ya existe (`GET /api/v1/departments`). Los tipos salen de `docs/api/openapi.json` con el generador de siempre.

## Impacto en otros módulos

- **Base del frontend (Nacho):** una ruta nueva en `app/access.ts` y `app/routes.tsx`. No cambia la navegación ni los componentes comunes.
- **Nadie más.**

## Supuestos

- `[CONFIRMADO]` Las pantallas van en la misma PR que el backend (decisión del 2026-12-03, Q-2 de `identity/011`).
- `[INFERIDO]` Las casillas solo ofrecen departamentos activos, porque el backend rechaza los inactivos. Un técnico que pertenecía a un departamento que se ha dado de baja no lo ve marcado, porque ya no cuenta (Q-3 de `identity/011`).
- `[INFERIDO]` El formulario reutiliza el estilo de los formularios de categorías y departamentos (`CatalogForm`, spec `frontend/008`), aunque con casillas en lugar de un campo de texto.

## Preguntas abiertas

Ninguna.
