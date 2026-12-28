# UrbanPulse · cliente web

Aplicación web React + TypeScript + Vite, mobile-first, con mapas Leaflet (ADR-0012). La base (spec `docs/specs/frontend/001-base-del-frontend`) trae la sesión, el cliente de la API, la navegación según el rol y los componentes de la guía visual (`docs/frontend/guia-visual/`).

## Arrancar en local

1. Arranca el backend con el perfil `dev` (`docs/development.md`). Los usuarios de ejemplo son `ciudadano@urbanpulse.dev`, `operador@urbanpulse.dev`, `tecnico@urbanpulse.dev` y `admin@urbanpulse.dev`, todos con la contraseña `urbanpulse-dev`.
2. En `frontend/`:

   ```bash
   npm ci
   npm run dev
   ```

3. Abre la URL que muestra Vite. El servidor de desarrollo reenvía `/api` a `http://localhost:8080`, sin CORS.

## Comandos

| Comando | Qué hace |
|---|---|
| `npm run dev` | Servidor de desarrollo |
| `npm run lint` | Lint con oxlint |
| `npm run build` | Comprueba los tipos y compila |
| `npm test` | Tests con Vitest, Testing Library y MSW, también los de P5 |
| `npm run generate:api` | Genera los tipos de la API desde `docs/api/openapi.json` y `services/audit/docs/openapi.json` |

El CI ejecuta `npm ci`, `npm run lint`, `npm run build` y `npm test`.

## Navegación y distribución

La estructura común ([spec frontend/012](../docs/specs/frontend/012-navegacion-superior-y-temas/spec.md)) conserva una sola instancia de cada pantalla. La cabecera coloca la marca a la izquierda y Avisos, el selector de tema y Perfil a la derecha. Los destinos se despliegan desde el menú de la cabecera cuando el ancho es inferior a 768 px. `Escape` cierra el menú y devuelve el foco a su botón. El primer enlace de teclado permite saltar al contenido. Redimensionar conserva los datos del formulario abierto.

Mientras no haya una elección explícita, la aplicación usa el tema del sistema y sigue sus cambios con la página abierta. El botón «Modo oscuro» guarda la elección para las siguientes visitas y está disponible también en el acceso y el registro. El color de interfaz del navegador (`theme-color`) acompaña al tema efectivo.

- Ciudadano: Mis incidencias, Nueva, Avisos y Perfil.
- Operador: Bandeja, Mapa, Avisos y Perfil. Técnico: Bandeja, Avisos y Perfil. El formulario de alta es de uso ciudadano.
- Administrador: Administración, Bandeja, Mapa, Avisos y Perfil, y empieza en `/admin` (spec `frontend/008`): departamentos, categorías, cuentas de personal (spec `frontend/017`), técnicos (spec `frontend/016`), equipos de técnicos (`/admin/teams`, spec `frontend/020`) y auditoría, con su panel.
- Auditor: Auditoría (`/audit-logs`, spec `frontend/019`), Panel (`/audit-panel`, spec `frontend/022`), Avisos y Perfil. Empieza en Auditoría y solo lee.
- Mapa (`/map`, spec `frontend/018`) es para `OPERATOR` y `ADMIN`. El técnico no lo tiene hasta que `search` lo limite a sus departamentos (deuda D-S2).

La disponibilidad de un enlace es presentación; no sustituye las guardas de sesión y rol ni los permisos del backend. Las pantallas de negocio, la sesión y los contratos de API conservan sus responsables originales.

**Tipos de la API:** se generan en `src/api/generated/` antes de cada `dev`, `build` y `test`, y no se suben al repositorio. Si alguien cambia `docs/api/openapi.json` o `services/audit/docs/openapi.json`, vuelve a lanzar `npm run dev` (o `npm run generate:api`). Si tu código ya no encaja con el contrato, `npm run build` falla.

## Estructura de `src/`

| Carpeta | Qué hay |
|---|---|
| `api/` | `client.ts`: `apiFetch` (JSON con el token), `fetchBlob` (ficheros con el token) y `ApiError` con el `code` del ProblemDetail |
| `session/` | Sesión: `useSession()` da `user`, `login`, `register` y `logout`. El token va en `sessionStorage` |
| `app/` | Rutas (`access.ts` y `routes.tsx`), guardas de rol, el contenido común `Page` y la navegación superior `TopNav` |
| `ui/` | Componentes y `tokens.css` de la guía visual: `Button`, `TextField`, `SelectField`, `Alert`, `Card`, `AppHeader`, `StatusBadge` y `PriorityBadge` |
| `lib/` | `messageFor(code)` y `messageForError(error)` (el texto de cualquier error de la API, sin repetir la comprobación de `ApiError`), `relativeTime`, `actorLabel` y los textos de estados, prioridades y roles |
| `features/<módulo>/` | Las pantallas de cada bloque. `features/lifecycle/`: el panel de acciones del personal y el botón de reabrir del detalle (spec `frontend/002`), y en `notifications/` la pantalla de avisos de `/notifications` (spec `frontend/003`) |
| `test/` | Setup de los tests, servidor MSW (`server.ts`), `renderApp` y `renderWithSession` |

## Cómo montar tu pantalla

1. Crea tu pantalla en `src/features/<tu módulo>/`, dentro de `<Page title="…">`. Usa los componentes de `src/ui/` y las variables de `tokens.css`.
2. En `src/app/routes.tsx`, sustituye el `placeholder(...)` de tu ruta por tu pantalla. Las rutas, sus roles y sus dueños están en `src/app/access.ts`. Si necesitas una ruta nueva, añádela allí y en la tabla "Rutas" de la spec `frontend/001`, desde tu propia spec.
3. Para llamar a la API, usa `apiFetch<T>(ruta, { method, body })`, con `T` tomado de `components['schemas']` de `src/api/generated/api`. Muestra los errores con `messageFor(error.code, tusTextos)`, nunca con el `message`.
4. En los tests, `startApiServer()` arranca MSW con login y `users/me`. `renderApp(ruta, rol)` monta la aplicación con la sesión de un rol; `renderWithSession(componente, rol)`, un componente suelto con esa sesión. `server.use(...)` añade tus endpoints.
5. Antes de abrir el PR, revisa la fila de tu pantalla en "Lo que no encaja con el backend" (`docs/frontend/guia-visual/README.md`).

El mapa de contexto de P5 sigue teniendo sus entradas propias (`urban-context.html` y `urban-context-live.html`), con sus scripts `*:urban-context` y su workflow.
