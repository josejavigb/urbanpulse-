# Plan · 012 · Navegación superior y temas

**Aprobado por Fernando · 28 de noviembre de 2026**

[Spec aprobada](spec.md) · [Issue #254](https://github.com/josejavigb/urbanpulse-/issues/254) · [Referencia de marca y temas](https://github.com/josejavigb/urbanpulse-/pull/232)

Rama `feature/approved-frontend`, en `.scratch/frontend-plan/`. Base inicial `6c6c9ca`, actualizada con `origin/develop` `b1ace0c` durante la revisión. Ejecutar los comandos de frontend desde `frontend/` del *worktree*. Empezar con `npm ci` para instalar desde el lockfile. Los pasos 1–5 se verifican por separado antes de pasar al siguiente.

## Pasos

### 1. Aplicar la preferencia visual y los tokens · 45–60 min

- [x] Implementar la preferencia del sistema y la persistencia de la elección `light`/`dark` bajo `urbanpulse.appearance`. Leer la elección válida antes de pintar y reflejarla en el atributo de tema y `color-scheme`. Si el almacenamiento falta o arroja un error, mantener el cambio durante la sesión de la app. Reunir estado y acciones en una única fuente de React compartida por las rutas con y sin sesión.
- Ficheros previstos en `frontend/index.html`, `src/App.tsx`, `src/ui/` y `src/test/renderApp.tsx`. En `tokens.css`, incorporar dos paletas semánticas basadas en #232 y comprobar estados, prioridades, error, texto de acciones, foco y colores sobre botones primarios. Mantener los contrastes de los consumidores y sustituir colores fijos de contraste solo donde sea necesario. Las transiciones se limitan a los controles compartidos, con movimiento reducido.
- Evidencia de criterio 4 en pruebas de preferencia clara/oscura del sistema, elección guardada, valores inválidos, fallo de almacenamiento y conmutación. Comprobar al recargar que se respeta la elección desde el primer render visible.
- Verificar con `npm test -- src/ui src/app` y `npm run build`.

### 2. Integrar marca y control de tema en el acceso · 30–45 min

- [x] Extraer el SVG aprobado de #232 como recurso local reutilizable, con texto de marca legible. Incorporar el botón de tema con iconos propios de sol y luna, nombre y estado accesibles. Reusar el control y la marca en `AuthLayout` manteniendo los formularios y las entradas de acceso y registro.
- Ficheros previstos en `src/ui/`, `src/features/identity/AuthLayout.tsx` e `identity.css`.
- Evidencia de criterios 3 y 4 en `LoginPage.test.tsx` y los tests del control de tema. Desde login, alternar con tecla Espacio, navegar a registro, verificar que se mantiene el tema y que `submit` y errores del formulario conservan su comportamiento.
- Verificar con `npm test -- src/ui src/features/identity/LoginPage.test.tsx src/features/identity/RegisterPage.test.tsx`.

### 3. Mover navegación, cuenta y avisos a la cabecera · 45–60 min

- [x] Reusar la lista de destinos de `BottomNav` como navegación de cabecera y sustituir la posición inferior/lateral en la estructura de `RequireSession`. Colocar marca a la izquierda, navegación horizontal y controles de tema y cuenta a la derecha. El enlace a Perfil se ofrece desde la cuenta una sola vez. Mantener el título y la acción «Volver» a nivel de pantalla. El salto al contenido precede a la navegación y lleva al único `main`. Alinear estados activo y pendiente con `NavLink` y `access.ts`.
- Ficheros previstos en `src/app/{BottomNav,Page,guards}.tsx`, `src/app/app.css`, `src/ui/{AppHeader,ui.css}` y sus pruebas. Conservar un único `UnreadCountProvider` y reutilizar su consumidor en el enlace de Avisos. Contador visible junto a su campana en escritorio y accesible desde la cabecera en móvil. Mantener destinos, disponibilidad del mapa, inicio por rol y guardas vigentes.
- Evidencia de criterios 1 y 5 en `navigation.test.tsx`, `Page.test.tsx`, `AppHeader.test.tsx` y tests actuales de avisos. Cubrir cuatro roles, acceso directo, ruta activa, mapa pendiente, salto, cuenta, total exacto, `99+`, lectura y cambio de cuenta. Actualizar las expectativas sobre la ubicación del contador sin suprimir las comprobaciones de comportamiento.
- Verificar con `npm test -- src/app src/ui/AppHeader.test.tsx src/features/lifecycle/notifications`.

### 4. Ajustar la cabecera a móvil y validar accesibilidad · 45–60 min

- [x] Añadir un botón de apertura con `aria-expanded` y `aria-controls` para mostrar los destinos en anchos estrechos. Mantener el orden de tabulación, cerrar al navegar y devolver el foco al botón si se cierra con `Escape`. La adaptación se hace con CSS sobre una sola instancia de la pantalla y los enlaces. Retirar los márgenes reservados a la antigua barra inferior/lateral. Asegurar botones de 48 px, foco visible, enlaces activos y textos largos a 320 px, incluida una cuenta con nombre largo.
- Ficheros previstos en el componente de navegación de `src/app/`, `app.css`, `src/ui/` y `navigation.test.tsx`.
- Evidencia de criterios 2 y 3 con pruebas de teclado y de la apertura/cierre, más navegador a 320, 360, 390, 768 y 1366 px en ambos temas. Comprobar zoom al 200 %, ausencia de desbordamiento, etiquetas accesibles, orden de foco, contraste 4,5:1 para texto normal y 3:1 para los límites o indicadores que identifican controles. Redimensionar con un formulario rellenado y comprobar que se conserva su estado.
- Verificar con `npm test -- src/app src/ui` y `npm run dev` con backend de desarrollo. Capturar como mínimo acceso y una pantalla con sesión en móvil y escritorio, mostrando ambos temas.

### 5. Verificar el corte y preparar la PR · 30–60 min más la ejecución de suites

- [x] Actualizar `frontend/README.md`, las referencias vigentes a navegación en `frontend/007` y `frontend/010`, y `[Unreleased]` en `CHANGELOG.md`. Registrar esta spec como implementada tras verificar los criterios. Mantener #232 como referencia para el resto de vistas. El cambio no requiere un contrato OpenAPI ni un ADR nuevos.
- [x] Ejecutar `npm ci`, `npm run lint`, `npm run build`, `npm test` y `mvnw.cmd -B verify --no-transfer-progress` desde la raíz del *worktree* para backend. Repetir la suite del frontend con dos workers y registrar ambas salidas en los resultados de abajo.
- [x] Comprobar en el navegador los cuatro perfiles y el acceso real en el entorno local, con cambio de tema, movilidad, vuelta desde detalle, mapa pendiente, lectura de avisos y persistencia al recargar. Guardar capturas junto a la spec.
- [x] Ejecutar `git diff --check`, revisar el alcance y actualizar los pasos completados.

Publicar `feat(frontend): implement approved navigation and theme controls` contra `develop`, con `Closes #254`, `Refs #201`, plantilla, hito `v0.2.0`, etiquetas y revisión de Nacho y José. La actualización del tablero depende del acceso de escritura a GitHub Projects.

## Evidencia para el cierre

| Criterio | Evidencia |
|---|---|
| 1 · Cuatro perfiles | Tests de navegación y guardas, con los destinos actuales y un único enlace de cuenta |
| 2 · Adaptación | Capturas y recorrido de navegador en los cinco anchos, zoom y formulario al redimensionar |
| 3 · Accesibilidad | Tests de foco, teclado y desplegable, más revisión de contraste y blancos táctiles |
| 4 · Tema | Tests de selección, almacenamiento, cambio del esquema del sistema, `theme-color` y retirada del listener. En navegador, recarga, movimiento reducido y primer render |
| 5 · Avisos | Tests del proveedor, navegación, lectura, cambio de cuenta y nombre accesible del total |

## Resultados locales

- `npm ci`, lint y build completados. La suite se verificó con Node 22.23.5. Lint conservó los dos avisos de efectos en Administración y Vite el aviso previo de tamaño del bundle.
- `npm test` con paralelismo predeterminado en Windows registró `452 passed, 5 failed`. Cuatro fallos por tiempo de espera coinciden con #157. El quinto fue una prueba de cancelación en Adjuntos. `npm test -- --maxWorkers=2` terminó con `48 test files passed` y `457 tests passed`.
- `mvnw.cmd -B verify --no-transfer-progress`, con Java 22 y Testcontainers, terminó con `Tests run: 1448, Failures: 0, Errors: 0, Skipped: 0` y `BUILD SUCCESS`. Los scripts de demo y del bloque 2 pasaron 67 pruebas.
- Chrome con backend `dev` y PostgreSQL aislado confirmó los cuatro perfiles en 320, 360, 390, 768 y 1366 px, con ambos temas. Se comprobaron teclado, controles táctiles de 48 px, contraste de los tokens, tema inicial antes de React, usuario con nombre de 100 caracteres, retorno desde el detalle y conservación de formulario al redimensionar. La campana subió de 0 a 1 después de validar una incidencia y volvió a 0 al abrir su aviso.

### Revisión del 29/11/2026

- `npm run lint` y `npm run build` completados con Node 22. `npm test -- --maxWorkers=2` pasó 467 pruebas en 48 ficheros, incluidos el cambio de tema del sistema, la prioridad de la elección explícita y la retirada del listener.
- En Chrome, el tema y `theme-color` coincidieron antes de cargar React, con tema claro, oscuro y preferencia guardada. Con la página abierta, cambiaron al variar el esquema del sistema y se mantuvieron al elegir un modo explícito y recargar.
- El recorrido con el backend `dev` volvió a pasar para los cuatro perfiles en los cinco anchos. Se verificaron el foco del menú con teclado, el formulario al redimensionar y el contador real de avisos de 0 a 1 y de nuevo a 0.
