---
estado: implementada    # borrador | aprobada | implementada
modulo: frontend        # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF01, RF02]        # entrar, crear cuenta y navegación según el rol
autor: Ignacio
fecha: 2026-10-30
---

# 001 · Base del cliente web

Issue: #125

## Objetivo

Hoy `frontend/src/App.tsx` es la plantilla de Vite: lo único real es el mapa de P5, con su propia entrada. Para la primera entrega cada bloque hace sus pantallas (reparto del 2026-10-30), y todas necesitan lo mismo debajo: sesión, cliente de la API, navegación según el rol y los componentes de la guía visual.

Esta spec deja esa base, con las pantallas de P1 (entrar, crear cuenta y perfil), y fija las rutas y sus dueños para que cada persona sustituya su hueco sin tocar la navegación de las demás.

## Alcance

- Incluye:
  - **Sesión:** entrar, crear cuenta, salir y caducidad del token.
  - **Cliente de la API:**
    - tipos generados desde `docs/api/openapi.json`;
    - la cabecera `Authorization`;
    - los errores ProblemDetail convertidos en un error con su `code`;
    - la descarga de ficheros con el token, para mostrar las fotos de una incidencia (`GET /attachments/{id}/content` no se puede pedir con un `<img src>`).
  - **Rutas y navegación:** con `react-router`, las rutas de toda la v1 con su dueño, una barra inferior según el rol y una pantalla "en construcción" en cada hueco.
  - **Componentes de la guía visual:**
    - botón (principal, secundario, rechazar y enviando);
    - campo de texto con contador y error;
    - aviso con `aria-live`;
    - tarjeta y cabecera;
    - insignias de estado y de prioridad;
    - las variables CSS tal cual y la fuente Inter.
  - **Utilidades comunes:** el texto de cada `code` de error, las fechas relativas ("hace 2 h") y quién hizo un cambio ("Tú", "Personal" o "Sistema").
  - **Guía visual** en `docs/frontend/guia-visual/`, con las 10 imágenes de José y unas notas sobre lo que no encaja con el backend.
  - **Tests:** `npm test` con Vitest, Testing Library y MSW, también en el CI.
  - **Desarrollo local:** el proxy de `/api` en `vite.config.ts` (ADR-0012).
- Fuera de alcance:
  - Las pantallas de los demás bloques: mis incidencias y nueva (P2), detalle (P5), acciones del personal y avisos (P3), bandeja y mapa (P4).
  - Las entradas del mapa de P5 (`urban-context.html` y `urban-context-live.html`) y su CI: no se tocan.
  - Administración (catálogos, auditoría y usuarios del personal).
  - Despliegue y configuración de producción.

## Criterios de aceptación

Cada criterio se convertirá en al menos un test (Vitest + Testing Library, con la API simulada con MSW), salvo el 13, que es manual.

### Sesión

1. Dado un usuario con credenciales correctas, cuando entra, entonces:
   - el token queda en `sessionStorage`;
   - se pide `GET /users/me`;
   - va al inicio de su rol: `CITIZEN` a `/incidents`; `OPERATOR` y `TECHNICIAN` a `/panel` (spec `frontend/021`; antes, `/inbox`); `ADMIN` a `/admin` (spec `frontend/008`); `AUDITOR` a `/audit-logs` (spec `frontend/019`).
2. Dadas unas credenciales incorrectas (401 `INVALID_CREDENTIALS`), cuando entra, entonces aparece "No hemos podido entrar. Revisa el correo y la contraseña." en una región `aria-live` y no se guarda ningún token.
3. Dado un registro correcto, cuando crea la cuenta, entonces entra con esas mismas credenciales y va a `/incidents`.
4. Dado un registro con un correo ya usado (409 `EMAIL_ALREADY_REGISTERED`) o con campos no válidos (422 `VALIDATION_ERROR` con `errors[]`), entonces cada error sale debajo de su campo.
5. Dada una sesión guardada y no caducada, cuando se recarga la página, entonces sigue dentro sin volver a entrar.
6. Dada una sesión caducada, o una petición que responde 401, entonces:
   - se borra la sesión;
   - vuelve a `/login`;
   - aparece "Tu sesión ha caducado. Vuelve a entrar."
7. Dado un usuario dentro, cuando abre el perfil, entonces ve su nombre, su correo y su rol. Al pulsar "Salir", se borra la sesión y vuelve a `/login`.

### Navegación

8. Dado un usuario sin sesión, cuando abre cualquier ruta protegida, entonces va a `/login`. Después de entrar, vuelve a la ruta que pedía si su rol puede verla.
9. Dado un usuario dentro, entonces la barra inferior muestra:
   - `CITIZEN`: Mis incidencias, Nueva, Avisos y Perfil;
   - `OPERATOR`, `TECHNICIAN` y `ADMIN`: Bandeja, Mapa, Avisos y Perfil;
   - `AUDITOR`: Auditoría, Panel, Avisos y Perfil (specs `frontend/019` y `frontend/022`).

   Una ruta que su rol no puede ver muestra el aviso "Acceso denegado" con "Ir a mi área", sin cerrar la sesión ni cambiar la URL (spec `frontend/019`; antes llevaba a su inicio).
10. Dada cualquier ruta de la tabla de "Rutas", cuando se abre directamente (enlace o recarga) o se vuelve con el botón atrás del navegador, entonces muestra su pantalla. Las que aún no existen muestran "En construcción" con el nombre de la pantalla.

### Cliente y componentes

11. **Cliente de la API.** Dada una petición con sesión, entonces lleva `Authorization: Bearer <token>`. Dada una respuesta de error:
    - un ProblemDetail se convierte en `ApiError` con `status`, `code`, `errors[]` y `requestId`;
    - una respuesta que no es ProblemDetail da el `code` `REQUEST_FAILED`;
    - un fallo de red da `NETWORK_ERROR`.

    La interfaz elige el texto por el `code`, nunca por el `message`. Un fichero (por ejemplo, una foto) se descarga con el mismo token y se puede mostrar en un `<img>`.
12. **Componentes y utilidades.**
    - Cada uno de los 8 estados y las 4 prioridades se muestra con su texto (no solo con color).
    - `actorLabel(actorId, currentUserId)` devuelve "Tú", "Personal" o, con `actorId` nulo, "Sistema" (cierre automático por plazo, spec `lifecycle/006`).
    - Las fechas relativas usan la hora de Madrid.
13. **Comprobación manual.** A 360 px de ancho y en el ordenador, las pantallas de P1 se ven como en la guía visual. Todo lo que se toca mide al menos 48 px de alto.
14. **Comandos y CI.**
    - `npm run lint`, `npm run build` y `npm test` pasan en local y en el job `frontend` del CI.
    - Los tipos de la API se generan desde `docs/api/openapi.json` en cada `dev`, `build` y `test`: si el contrato cambia y el código ya no encaja, el build falla.

## Rutas

| Ruta | Pantalla | Roles | Dueño |
|---|---|---|---|
| `/login`, `/register` | Entrar, crear cuenta | sin sesión | P1 (esta spec) |
| `/profile` | Perfil | todos | P1 (esta spec) |
| `/incidents` | Mis incidencias | `CITIZEN` | P2 |
| `/incidents/new` | Nueva incidencia | `CITIZEN` (spec `incidents/017`) | P2 |
| `/incidents/:id` | Detalle, con el panel de acciones del personal | todos menos `AUDITOR` (el ciudadano, solo las suyas) | P5, y P3 el panel |
| `/inbox` | Bandeja del personal | `OPERATOR`, `TECHNICIAN`, `ADMIN` | P4 |
| `/panel` | Panel de operación (spec `frontend/021`) | `OPERATOR`, `TECHNICIAN`, `ADMIN` | P4 |
| `/map` | Mapa de incidencias | `OPERATOR`, `TECHNICIAN`, `ADMIN` (el técnico, desde la spec `frontend/021`) | P4 |
| `/notifications` | Avisos | todos | P3 |
| `/admin`, `/admin/departments`, `/admin/categories` | Administración: catálogos (spec `frontend/008`) | `ADMIN` | P1 |
| `/audit-logs` | Auditoría (spec `frontend/008`); el área de solo lectura del auditor (spec `frontend/019`) | `AUDITOR`, `ADMIN` | P1 |
| `/audit-panel` | Panel de auditoría, con lo que ha recibido el servicio de auditoría (spec `frontend/022`) | `AUDITOR`, `ADMIN` | P3 |
| `/admin/audit-logs` | Lleva a `/audit-logs` con su consulta (spec `frontend/019`) | `ADMIN` | P1 |
| `/admin/technicians` | Técnicos y sus departamentos (spec `frontend/016`) | `ADMIN` | P1 |
| `/admin/teams` | Equipos de técnicos de cada departamento (spec `frontend/020`) | `ADMIN` | P1 |
| `/admin/priority-suggestions` | Prioridad sugerida por categoría (spec `lifecycle/012`) | `ADMIN` | P3 |
| `/admin/auto-close-deadlines` | Plazo de cierre automático por categoría (spec `lifecycle/017`) | `ADMIN` | P3 |
| `/admin/staff` | Cuentas de personal: alta y lista (spec `frontend/017`) | `ADMIN` | P1 |

Cada dueño sustituye el componente "En construcción" de su ruta por su pantalla, en `src/features/<su módulo>/`. Si necesita otra ruta, la añade a esta tabla en su spec.

## Contrato (ADR-0008)

No cambia la API. Usa:

| Método | Ruta | Uso |
|---|---|---|
| POST | `/api/v1/auth/login` | Entrar: `TokenResponse` (`accessToken`, `expiresInSeconds`) |
| POST | `/api/v1/auth/register` | Crear cuenta: `fullName`, `email`, `password` (8 caracteres como mínimo) |
| GET | `/api/v1/users/me` | El usuario de la sesión y su `role` |

## Eventos (ADR-0004)

- Publica: ninguno.
- Consume: ninguno.

## Datos (ADR-0005)

Sin cambios en el backend. En el navegador, `sessionStorage` guarda el token y su caducidad.

## Impacto en otros módulos

- **Todos los bloques:** montan sus pantallas sobre esta base, con las rutas de la tabla. Hasta que se fusione, pueden hacer sus componentes sueltos con MSW.
- **P5:** sus entradas propias y su workflow `urbancontext-ui.yml` no cambian. Su componente de contexto se usará dentro del detalle.
- **Backend:** nada. Si un PR cambia `openapi.json`, el frontend regenera los tipos solo; si el código ya no encaja, falla su build.

## Supuestos

Marca cada uno como `[INFERIDO]`, `[CONFIRMADO]` o `[PENDIENTE]`. Una spec con algún `[PENDIENTE]` no pasa a plan.

- `[CONFIRMADO]` Navegación con `react-router` (decisión de Ignacio, 2026-10-30).
- `[CONFIRMADO]` `react-router` no necesita un ADR propio: ADR-0012 deja abierta la navegación y la skill `frontend-feature` la marca como pendiente de una spec. Esta spec la resuelve y actualiza la skill (decisión de Ignacio, 2026-10-30).
- `[CONFIRMADO]` El token se guarda en `sessionStorage`: sobrevive a recargar y se borra al cerrar la pestaña (decisión de Ignacio, 2026-10-30). El riesgo de XSS se acepta en la v1.
- `[CONFIRMADO]` La fuente Inter va dentro de la app con `@fontsource/inter`, solo con los pesos 400, 500, 600 y 700 (decisión de Ignacio, 2026-10-30).
- `[CONFIRMADO]` La base fija todas las rutas de la v1 con su dueño y deja un hueco "En construcción" en cada una (decisión de Ignacio, 2026-10-30).
- `[INFERIDO]` Tipos de la API:
  - se generan con `openapi-typescript` (ADR-0012) como dependencia de desarrollo, con la versión fija;
  - van a `src/api/generated/`, que no se sube al repositorio. Así no hay conflictos cuando otro PR cambia el contrato.
  - Los tipos que P5 ya genera en su carpeta no cambian.
- `[INFERIDO]` El rol sale de `GET /users/me`, no se lee del token.
- `[INFERIDO]` `ADMIN` tiene la misma navegación que el personal: puede ver todas las incidencias (spec `incidents/008`) y en la v1 no tiene pantallas propias.
- `[CONFIRMADO]` La pestaña "Nueva" de la barra inferior lleva al alta. José quitó de la guía el botón flotante "Nueva incidencia", que hacía lo mismo (maquetas corregidas, 2026-10-30).
- `[INFERIDO]` `npm test` incluye también los tests de P5. Su script `test:urban-context` y su workflow siguen igual.

## Preguntas abiertas

- Ninguna.
