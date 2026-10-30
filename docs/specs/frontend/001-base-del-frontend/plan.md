# Plan · frontend/001 · Base del cliente web

Spec: [spec.md](spec.md) · Issue: #125 (`Closes #125`) · Rama: `feature/frontend-base`

## Pasos

Se hacen uno a uno y en orden. Cada paso deja el frontend pasando el lint, compilando y con los tests en verde. Todos los comandos se ejecutan desde `frontend/`.

Estructura nueva en `frontend/src/` (resuelve el `[PENDIENTE]` de la skill `frontend-feature`):

- `api/`: cliente (`client.ts`) y tipos generados (`generated/`, que no se sube al repositorio).
- `session/`: sesión y token.
- `app/`: rutas, guardas de rol y estructura de la pantalla (cabecera y barra inferior).
- `ui/`: componentes de la guía visual y `tokens.css`.
- `lib/`: utilidades (textos de error, fechas y `actorLabel`).
- `features/<módulo>/`: las pantallas de cada bloque. Esta spec crea `features/identity/`. `features/urbancontext/` ya existe y no se toca.
- `test/`: configuración común de los tests y el servidor MSW.

### 0. Línea base

- Comprobar que el frontend actual pasa lo que ejecuta el CI, y también los tests de P5.
- Verificar: `npm ci && npm run lint && npm run build && npm run test:urban-context`.
- [x] Hecho: lint y build en verde; P5, 23 tests en verde.

### 1. Herramientas: dependencias, tipos generados, Vitest, proxy y CI

- Ficheros:
  - `package.json`:
    - dependencias `react-router` y `@fontsource/inter`;
    - dependencia de desarrollo `openapi-typescript`, con la versión fija (la misma que usa P5, 7.13.0);
    - scripts nuevos:
      - `generate:api`: `../docs/api/openapi.json` → `src/api/generated/api.d.ts`;
      - `predev`, `prebuild` y `pretest`, que lo ejecutan;
      - `test`: `vitest run`.
  - `vitest.config.ts`:
    - `jsdom`;
    - incluye `src/**/*.test.{ts,tsx}`, con los tests de P5;
    - `setupFiles: src/test/setup.ts`, que solo importa `jest-dom`. MSW se arranca en cada fichero de test con `src/test/server.ts`, para no cambiar cómo prueba P5.
  - `vite.config.ts`: `server.proxy` de `/api` a `http://localhost:8080` (ADR-0012).
  - `.gitignore`: `src/api/generated/`. Lo mismo en `.oxlintrc.json`, si el lint lo revisa.
  - `.github/workflows/ci.yml`, job `frontend`: un paso `npm test` después de compilar.
- Test que lo demuestra (criterio 14):
  - `src/api/generated.test.ts`: los tipos generados existen y contienen `/api/v1/auth/login`. Así, si la generación falla, el test no compila.
  - Los tests de P5 pasan con la configuración común.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 4 ficheros y 24 tests en verde (los 23 de P5 y el nuevo). `build:urban-context` sigue compilando.

### 2. Estilos, componentes y utilidades de la guía visual

- Ficheros:
  - `src/ui/tokens.css`:
    - las variables CSS de la guía tal cual (`--up-primary`, `--up-ink`, `--up-radius`…);
    - los colores de cada estado y prioridad;
    - la fuente Inter (`@fontsource/inter`, pesos 400, 500, 600 y 700);
    - la base: mínimo de 48 px para todo lo que se toca, foco visible y fondo `--up-bg`.
  - `src/ui/`:
    - `Button`: principal, secundario, rechazar y enviando (deshabilitado, con "Enviando…").
    - `TextField`: campo o área de texto, con etiqueta, contador opcional (`31 / 2000`) y error enlazado con `aria-describedby`.
    - `Alert`: error o información, en una región `aria-live`.
    - `Card` y `AppHeader`: título, botón de volver opcional y rol a la derecha.
    - `StatusBadge` y `PriorityBadge`: siempre con texto.
    - `UnderConstruction`.
  - `src/lib/`:
    - `errors.ts`: `messageFor(code)`, con los textos de los códigos comunes y de los de esta spec. Cada bloque añade los suyos.
    - `format.ts`: `relativeTime(instant, now)` en hora de Madrid ("hace 5 min", "ayer", "hace 3 días").
    - `actor.ts`: `actorLabel(actorId, currentUserId)`.
- Test que lo demuestra (criterio 12):
  - `StatusBadge.test.tsx` y `PriorityBadge.test.tsx`: el texto de los 8 estados y las 4 prioridades.
  - `TextField.test.tsx`: el contador y el error enlazado al campo.
  - `Button.test.tsx`: "Enviando…" deshabilitado.
  - `format.test.ts`, `actor.test.ts` (nulo → "Sistema") y `errors.test.ts`.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 12 ficheros y 56 tests en verde, con los de P5.

### 3. Cliente de la API y sesión

- Ficheros:
  - `src/api/client.ts`:
    - `apiFetch`: añade `Authorization` si hay sesión y convierte los errores en `ApiError` (`status`, `code`, `errors[]`, `requestId`; `REQUEST_FAILED` si no es ProblemDetail; `NETWORK_ERROR` si falla la red);
    - `fetchBlob`: descarga un fichero con el token y devuelve un `Blob`;
    - si una respuesta es 401 con sesión, avisa a la sesión.
  - `src/session/`:
    - `storage.ts`: token y caducidad en `sessionStorage` (`expiresInSeconds`);
    - `SessionProvider` y `useSession`: `login`, `register` (crea la cuenta y entra), `logout` y el usuario de `GET /users/me`;
    - al arrancar, recupera la sesión guardada si no ha caducado;
    - si caduca o llega un 401, la borra y deja el aviso "Tu sesión ha caducado. Vuelve a entrar."
  - `src/test/server.ts`: el servidor MSW y los handlers de `auth` y `users/me`.
- Test que lo demuestra:
  - `client.test.ts` (criterio 11): la cabecera, el ProblemDetail, `REQUEST_FAILED`, `NETWORK_ERROR` y `fetchBlob`.
  - `SessionProvider.test.tsx`:
    - criterio 5: recuperar la sesión;
    - criterio 6: caducidad y 401 → sesión borrada y aviso;
    - parte de los criterios 1 y 2: el token se guarda o no.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 14 ficheros y 69 tests en verde; los de cliente y sesión, estables en 3 ejecuciones seguidas.

### 4. Rutas y navegación según el rol

- Ficheros:
  - `src/app/routes.tsx`: las rutas de la tabla de la spec con `createBrowserRouter`, cada una con sus roles y su dueño en un comentario. Las de los demás muestran `UnderConstruction`.
  - `src/app/RequireSession.tsx`:
    - sin sesión, a `/login`, recordando la ruta pedida;
    - si el rol no puede ver la ruta, a su inicio.
  - `src/app/AppShell.tsx`: `AppHeader`, el contenido y `BottomNav` según el rol.
  - `src/app/home.ts`: el inicio de cada rol (`CITIZEN` → `/incidents`, el resto → `/inbox`).
  - `src/main.tsx` y `src/App.tsx`: `SessionProvider` y `RouterProvider`. Fuera la plantilla de Vite: `App.css`, `src/assets/` (solo si nadie más lo usa) y el contenido de `index.css`, que pasa a `tokens.css`.
- Test que lo demuestra (con `createMemoryRouter`):
  - `navigation.test.tsx`:
    - criterio 8: sin sesión, a `/login`, y de vuelta a la ruta pedida;
    - criterio 9: las pestañas de cada rol y la ruta prohibida, al inicio;
    - criterio 10: cada ruta de la tabla, abierta directamente, muestra su pantalla o "En construcción", y "atrás" vuelve a la anterior.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 15 ficheros y 85 tests en verde. Las rutas, sus roles y sus dueños están en `src/app/access.ts`, y su pantalla en `src/app/routes.tsx`. También salen de la plantilla `public/icons.svg` y el favicon de Vite; `index.html` pasa a `lang="es"` con el título UrbanPulse.

### 5. Pantallas de P1: entrar, crear cuenta y perfil

- Ficheros: `src/features/identity/LoginPage.tsx`, `RegisterPage.tsx` y `ProfilePage.tsx`, como en la guía visual, con sus textos de error por `code`.
- Test que lo demuestra (MSW):
  - `LoginPage.test.tsx`:
    - criterio 1: entra y va al inicio de cada rol;
    - criterio 2: `INVALID_CREDENTIALS` → aviso en `aria-live` y sin token.
  - `RegisterPage.test.tsx`:
    - criterio 3: crea la cuenta, entra y va a `/incidents`;
    - criterio 4: `EMAIL_ALREADY_REGISTERED` bajo el correo y `errors[]` bajo cada campo.
  - `ProfilePage.test.tsx` (criterio 7): nombre, correo y rol; "Salir" borra la sesión y vuelve a `/login`.
- Verificar: `npm run lint && npm run build && npm test`.
- [x] Hecho: 18 ficheros y 99 tests en verde, estables en 3 ejecuciones seguidas; `test:urban-context` (23) y `build:urban-context` siguen pasando.

### 6. Guía visual y documentación

- Ficheros:
  - `docs/frontend/guia-visual/`:
    - las 10 imágenes, con nombres que dicen la pantalla (`01-guia-de-estilo.webp`, `02-entrar.png`…);
    - `README.md` con la regla de usar `tokens.css` y los componentes de `src/ui/`;
    - las notas de lo que no encaja con el backend:
      - la dirección;
      - los filtros de "mis incidencias";
      - reabrir con motivo;
      - quién hizo un cambio o un comentario;
      - prioridad, posición y "Urgentes" en la bandeja y el mapa;
      - el recuento de no leídos;
      - el botón "Nueva" repetido;
      - las fotos con token.
  - `frontend/README.md`: sustituye el de la plantilla. Explica:
    - cómo arrancar, con el backend y el proxy;
    - los comandos;
    - la estructura;
    - cómo sustituye cada bloque su hueco "En construcción".
  - `.agents/skills/frontend-feature/SKILL.md`:
    - resuelve los `[PENDIENTE]` de estructura, navegación, ruta de los tipos y accesibilidad (las reglas de la guía);
    - corrige que Vitest y MSW "aún no están instalados".
    - Después, `bash .agents/scripts/sync-claude.sh`.
  - `AGENTS.md`, "Comandos": `npm test` ya está configurado.
  - `CHANGELOG.md`, en `[Unreleased]` → `Added`.
  - La spec pasa a `estado: implementada`.
- Verificar: `bash .agents/scripts/sync-claude.sh && git status --porcelain .claude` (sin cambios pendientes después de añadirlos) y `npm run lint && npm run build && npm test`.
- [x] Hecho. Además, AGENTS.md añade a las dependencias permitidas P5 → P1 (`CurrentUserService`), que ya existía, y P4 → P1, que trae el PR #55 (decisión de Ignacio, al revisar ese PR).

### 7. Prueba en el navegador (criterio 13)

- Arrancar el backend con el perfil `dev` y `npm run dev`. Con Playwright, a 360 px y a 1280 px:
  - entrar con cada usuario de ejemplo y comprobar sus pestañas;
  - entrar con una contraseña mala;
  - crear una cuenta, también con un correo repetido;
  - abrir el perfil y salir;
  - recargar dentro de la sesión.
- Capturas en el scratchpad para compararlas con la guía; las mejores se adjuntan al PR. Todo lo que se toca debe medir al menos 48 px (se comprueba con `getBoundingClientRect`).
- [x] Hecho (2026-10-30, backend real con `dev` y `npm run dev`): 26 de 26 comprobaciones en verde, a 360 px y a 1280 px.
  - Contraseña mala → aviso.
  - Los 4 roles → su inicio y sus pestañas.
  - Recargar → sigue dentro.
  - Perfil y "Salir" → `/login` sin sesión.
  - Crear cuenta: con un correo repetido sale el error en el campo; con uno nuevo entra y va a `/incidents`.
  - Todo lo que se toca mide al menos 48 px, y no hay errores de JavaScript.

  Tras comparar las capturas con la guía, se corrigieron tres detalles: el margen de sobra del perfil, el doble margen de "En construcción" y "Mis incidencias", que se partía en dos líneas a 360 px.

### 8. Revisión y PR

- Lanzar el subagente `spec-verifier` con la spec y, después, `/code-review` sobre el diff respecto a `develop`.
- Preparar el texto del PR con `Closes #125` y unas notas finales breves:
  - cómo monta cada uno su pantalla en su hueco;
  - que las capturas están en la guía.

  Ignacio lo revisa y lo abre desde la web.
- [x] Hecho

## Verificación final

- [x] `npm run lint && npm run build && npm test` en verde: lint sin avisos, `✓ built` y `Tests 106 passed (106)` en 19 ficheros, en 3 ejecuciones seguidas (2026-10-30)
- [x] `./mvnw -B verify` en verde: `Tests run: 1234, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS` (el backend no cambia)
- [x] Cada criterio de aceptación tiene su test (comprobado por `spec-verifier`):
  - Criterios 1 y 2 → `LoginPage.test.tsx` y `SessionProvider.test.tsx`
  - Criterios 3 y 4 → `RegisterPage.test.tsx`
  - Criterios 5 y 6 → `SessionProvider.test.tsx` y, a nivel de pantalla, `LoginPage.test.tsx`
  - Criterio 7 → `ProfilePage.test.tsx`
  - Criterios 8, 9 y 10 → `navigation.test.tsx`
  - Criterio 11 → `client.test.ts` y `storage.test.ts`
  - Criterio 12 → tests de `src/ui/` y `src/lib/`
  - Criterio 13 → prueba en el navegador (paso 7)
  - Criterio 14 → CI y `generated.test.ts`
- [x] `docs/api/openapi.json`: no cambia.
- [x] `workspace.dsl` y ADR: no cambian (`react-router` sin ADR, decisión de la spec).

## ¿Qué haría fallar esto?

- **La configuración común de Vitest rompe los tests de P5** (otro `setup`, MSW global): el setup común solo importa `jest-dom`, igual que el de P5, y cada test arranca su MSW. Lo comprueba el paso 1.
- **El lint o el build revisan los tipos generados, o fallan si aún no existen:** `prebuild` y `pretest` los generan antes, y `src/api/generated/` se excluye del lint. Lo comprueba el CI del paso 1.
- **Los tipos generados quedan viejos en local** si alguien cambia `openapi.json` sin reiniciar `npm run dev`: se regeneran en cada `dev`, `build` y `test`. Se explica en el README.
- **`react-router` y React 19:** se usa la versión 7, compatible con React 19. Si el build falla, se para y se replantea.

## Riesgos y notas

- **Tiempo:** los demás montan encima de esta base, así que se sube en cuanto pasen los pasos 1 a 5, aunque la documentación del paso 6 llegue en un commit posterior del mismo PR.
- **Variables CSS cortadas:** en la imagen de la guía, el bloque de variables CSS está cortado después de `--up-radius-sm`. Los colores de los estados se toman de la imagen. Si José tiene el bloque completo en texto, se copia tal cual.
- **Rutas que añaden los demás:** si alguien necesita una ruta nueva, la añade a la tabla de la spec en su propia spec, y a `routes.tsx` en su PR.
- **Cambios durante el build:**
  - **`openapi-typescript` 7.13.0 pide TypeScript 5** y el proyecto usa el 6. Se resuelve con un `overrides` en `package.json`, con el que usa el TypeScript del proyecto, y genera los tipos sin errores. La alternativa (`npm exec`, como P5) necesitaría red en cada `dev`, `build` y `test`.
  - **Ficheros del paso 4 con otros nombres:** `RequireSession` está en `guards.tsx` (con `RequireRole`, `AnonymousOnly` y `GoHome`); el inicio de cada rol, en `access.ts` (`homeOf`); la cabecera, en `Page.tsx`; la barra inferior, en `BottomNav.tsx`. No hay `AppShell.tsx` ni `home.ts`: el contenedor de la pantalla es `RequireSession`.
  - **Tras `spec-verifier`:**
    - una sesión guardada que caducó con la app cerrada se borra al arrancar y deja el aviso (criterio 6);
    - dos tests nuevos en `LoginPage.test.tsx` comprueban, a nivel de pantalla, el aviso tras la caducidad y tras un 401;
    - `openapi-typescript` queda con la versión fija (`7.13.0`, sin `^`);
    - la contraseña del registro se valida también contra los 72 bytes de BCrypt, con el texto "entre 8 y 72 caracteres".
  - **Tras `/code-review`:**
    - solo cuenta como caducada una sesión guardada bien formada (un valor roto no da el aviso);
    - el aviso de la sesión caducada se calcula sin efectos en el inicializador del estado y se borra en un efecto;
    - entrar falla sin guardar nada si la respuesta no trae token o caducidad;
    - un 401 solo cierra la sesión si el token que se usó es el de la sesión actual;
    - la ruta de vuelta conserva la query y el hash;
    - el texto de la contraseña explica que las tildes y la ñ cuentan doble (el límite son 72 bytes).
  - **Se deja como está, del `/code-review`:**
    - **Si la cuenta se crea pero falla el login de después:** es un fallo de red entre dos peticiones seguidas. Al reintentar, el formulario dice que el correo ya existe, y se puede entrar desde "Entrar".
    - **`loggedOut` dura mientras no hay sesión:** solo se puede volver a una ruta protegida sin sesión recargando o abriendo un enlace, y eso crea un estado nuevo con `loggedOut` a `false`.
    - **Los tests de P5 corren dos veces en el CI** (en `npm test` y en su workflow): es lo que dice la spec, y su setup (`jest-dom`) es el mismo.
    - **Dos copias de los tipos generados** (la de P5 y la común): la de P5 es suya y la spec no la toca. Unificarlas lo puede decidir Juanjo.
  - **`react-router` 7, no la 8:** la 8 exige Node 22.22 o superior, y así no se obliga a nadie a actualizar Node.
  - **`afterEach` común en `src/test/setup.ts`:** sin los *globals* de Vitest, Testing Library no desmonta entre tests. El setup hace `cleanup()` y vacía `sessionStorage`. Los tests de P5 ya hacían su propio `cleanup` y siguen pasando.
  - **La vuelta después de entrar la hace `AnonymousOnly`**, no la pantalla de entrar: al cambiar la sesión, la ruta de entrar ya redirige, y así no compiten dos navegaciones. Después de "Salir" (`loggedOut` en la sesión) no se recuerda la ruta en la que estaba.
  - **Los errores de `errors[]` usan textos propios por campo:** del servidor solo se toma el nombre del campo, no su mensaje (ADR-0008).
  - **Script `prebuild:urban-context`:** el `build:urban-context` de P5 compila todo `src/` con `tsc -b`, así que también necesita los tipos generados. Es el único cambio en los scripts de P5, y solo añade un paso previo.
