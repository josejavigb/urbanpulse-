# Plan · 007 · Estructura visual y navegación unificadas

Spec: [spec.md](spec.md). Issue: [#158](https://github.com/josejavigb/urbanpulse-/issues/158).

Estado: aprobado por el usuario el 2026-11-05 e implementado, con autorización para aplicar mejoras visuales basadas en la aplicación y la guía existentes, sin inventar funcionalidades. Preparado para revisión del equipo; sin merges.

## Pasos

### 1. Navegación por rol y disponibilidad explícita

- Ficheros: `frontend/src/app/access.ts`, `BottomNav.tsx` y `navigation.test.tsx`; tests de `access` si se separa la configuración de disponibilidad.
- Mantener rutas, guardas y permisos. Añadir Nueva a la navegación del personal. Centralizar que Mapa todavía no está disponible para su enlace de navegación, sin bloquear el acceso directo existente ni inventar una API de RF08.
- Presentar Mapa como elemento pendiente con texto En preparación y estado accesible deshabilitado, sin enlace accionable. Una sola configuración de disponibilidad permitirá activarlo cuando P4 entregue la pantalla.
- Conservar las cuatro entradas del ciudadano. El personal tendrá Bandeja, Nueva, Mapa pendiente, Avisos y Perfil; CSS ajustará la cuadrícula al número de elementos.
- Test que lo demuestra: navegación de los cuatro roles; Nueva abre el formulario autorizado; Mapa pendiente no ofrece enlace ni navega al activarse; su URL directa conserva permisos/placeholder; `aria-current` único en rutas principales y ausente en detalle; sesión y redirecciones existentes conservadas. Actualizar la expectativa antigua que consideraba Mapa un enlace, sustituyéndola por estas comprobaciones, sin retirar pruebas de permisos.
- Verificar desde `frontend/`: `npx vitest run src/app/navigation.test.tsx` y los tests de acceso correspondientes; `npm run build`.
- [x] Hecho: 21 tests de navegación y build correctos. Las pruebas nuevas fallaban antes de implementar.

### 2. Cabecera común, marca y acceso al contenido

- Ficheros: `frontend/src/app/Page.tsx`, `frontend/src/ui/AppHeader.tsx`, `frontend/src/ui/ui.css`, `frontend/src/app/app.css`; nuevos tests `frontend/src/app/Page.test.tsx` y `frontend/src/ui/AppHeader.test.tsx`.
- Incorporar una marca UrbanPulse discreta separada del título de pantalla y conservar el rol del personal y el control Volver. Reutilizar iconos, tipografía, colores y radios actuales.
- Añadir enlace Saltar al contenido en Page con destino único al `main`, enfocable al usar el enlace. Conservar los encabezados de las pantallas y el API de props existente para los consumidores de P2–P5.
- No alterar `RequireSession`, el almacenamiento del token, la navegación hacia atrás o el montaje del contenido al actualizar una incidencia. Si se descubre que esto exige cambiar guardas, revisar el plan antes.
- Test que lo demuestra: marca/título/rol, nombre del botón Volver y llamada a su manejador; `main` único, enlace y destino asociados; renderizado del contenido sin duplicados; ausencia de rol para ciudadano. La prueba de teclado con navegador verificará el foco real.
- Verificar desde `frontend/`: `npx vitest run src/app/Page.test.tsx src/ui/AppHeader.test.tsx src/app/navigation.test.tsx` y `npm run build`.
- [x] Hecho: 24 tests de cabecera, Page y navegación, y build correctos. Salto al main comprobado además en Chromium.

### 3. Distribución móvil y escritorio sin duplicar pantallas

- Ficheros: `frontend/src/app/app.css` y ajustes estrictamente necesarios de `frontend/src/ui/ui.css`. Los tokens existentes se reutilizan; no se cambia la paleta ni se añaden librerías. Los componentes de negocio no se modifican.
- Móvil: barra inferior, zona segura y espacio suficiente bajo el contenido; cinco elementos del personal legibles a 360px. Destino activo con forma/peso además de color; foco visible. Controles de la estructura de al menos 48px.
- Desde 1024px: convertir el mismo nodo de navegación en columna lateral; ajustar la zona principal hasta 1120px y conservar un ancho de lectura/formulario controlado. Mantener separación clara de navegación, cabecera y contenido.
- El cambio de distribución se hace con CSS; no hay dos Outlets ni dos formularios ni ramas por `window.innerWidth`, evitando pérdida de estado al redimensionar.
- Test que lo demuestra: navegador a 360, 390, 1024 y 1440px, con capturas y medidas de desbordamiento/solapamiento/controles. Escribir en Nueva, redimensionar y comprobar que los datos y el mismo formulario siguen presentes. Tabular hasta Saltar al contenido y comprobar foco en `main`; recorrer navegación disponible y control Volver. Vitest seguirá verificando un único contenido y navegación.
- Verificar desde `frontend/`: `npm run lint && npm run build && npm test`; aceptación de navegador con API real y bases desechables, sin depender de teselas externas.
- [x] Hecho: lint, build y 382 tests frontend correctos. Chromium verifica 16 combinaciones de rol/tamaño, foco, controles de al menos 48px, ausencia de solapamiento/desbordamiento y conservación de datos al redimensionar.

### 4. Integración de consumidores, evidencia y preparación de PR

- Ficheros: `CHANGELOG.md` bajo Unreleased, este plan y estado de la spec al completar; `frontend/README.md` y `docs/frontend/guia-visual/README.md` solo para explicar la distribución y navegación realmente implementadas.
- Tests existentes consumidores: `IncidentDetailPage.test.tsx`, `IncidentActions.test.tsx`, tests de alta/lista de P2, notificaciones de P3 y bandeja de P4. No cambiar sus aserciones de negocio para acomodar un fallo de la estructura.
- Aceptación real: ciudadano → Nueva con foto → Mis incidencias → detalle → comentar/adjuntar; personal → Bandeja → filtro distrito con página vacía/continuación → detalle → acción de P3; Avisos, Perfil, Salir; expiración de sesión mediante MSW en los tests. Contexto solo para operador y ADMIN dueño conserva sus contribuciones. Verificar redimensionado y teclado además del recorrido funcional.
- Test que lo demuestra: suite completa frontend, contrato y arquitectura backend y scripts de aceptación con capturas antes/después en artefactos fuera del repositorio. Cada resultado se vinculará al commit probado; ninguna comprobación municipal o de teselas abortadas se presentará como validación externa.
- Verificar: `cd frontend && npm run lint && npm run build && npm test`; `./mvnw -B verify`. En este entorno se permite repetir el comando backend con `-Dspring.test.context.cache.maxSize=8` para limitar el disco temporal de Testcontainers, documentándolo; no es un cambio del repositorio ni una exclusión de tests.
- Revisar diff y preparar PR pequeña contra develop con plantilla del repositorio, `Closes #158` si completa el issue y revisión de P1 para estructura compartida. P2/P3/P4/P5 revisan sus recorridos como consumidores. No hacer merge automáticamente. Publicar commit/PR solo cuando exista autorización de publicación; la aprobación del plan autoriza implementar y verificar, no un merge.
- [x] Hecho: documentación y changelog actualizados; aceptación real de detalle, acciones, bandeja/distrito, cuatro roles y teclado correcta. Entrega preparada para revisión, sin merge automático.

## Verificación final

- [x] `npm run lint`, `npm run build` y `npm test` correctos: 41 ficheros, 382 tests pasados. Árbol de trabajo de esta rama sobre base a1b3f0b, todavía sin commit de implementación.
- [x] `./mvnw -B -Dspring.test.context.cache.maxSize=8 verify`: 1409 tests, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS. Se limita la caché temporal de contextos por el disco del entorno, sin cambios de configuración ni exclusiones de tests en el repositorio.
- [x] Cada criterio de aceptación tiene su prueba:
  - Criterios 1–3 → tests de navegación/acceso; recorridos reales por rol.
  - Criterio 4 → mediciones y capturas móviles con último control accesible.
  - Criterio 5 → mediciones/capturas escritorio y redimensionado de un formulario con datos.
  - Criterio 6 → Page/AppHeader, `aria-current`, estado pendiente y foco real de teclado.
  - Criterio 7 → suites consumidoras, pruebas de sesión existentes y recorridos reales completos.
- [x] Contrato OpenAPI sin cambios; no requiere regenerar ni subir una nueva instantánea. Los tipos locales se generan mediante los scripts existentes.
- [x] Arquitectura y tecnologías sin cambios; ADR-0012 vigente. La distribución se documenta en la guía; no requiere un ADR nuevo.
- [x] Spec marcada implementada al comprobar los criterios. Capturas, mediciones y resultados de esta ejecución en `/workspace/artifacts/frontend158/`; scripts de aceptación fuera del repositorio `frontend158-browser.py`, `frontend158-shell-browser.py` y `frontend158-inbox-browser.py`. No certifican datos municipales ni teselas externas.

## ¿Qué haría fallar esto?

- Riesgo 1: el quinto elemento del personal no cabe o tapa contenido en móvil → medidas a 360/390px, foco y prueba del último control con barra y área segura.
- Riesgo 2: una entrada pendiente se activa o altera permisos → tests de disponibilidad y navegación directa, sin cambios de guardas.
- Riesgo 3: el cambio de tamaño remonta el formulario o las acciones → navegador con formulario relleno y regresión de conservación de confirmación de P3 en el detalle.
- Riesgo 4: la marca duplica jerarquías o dificulta el uso con teclado → tests de encabezados, un único main y comprobación de salto/foco real.
- Riesgo 5: un ajuste común altera una pantalla de otro bloque → suite frontend completa y recorridos ciudadanos/personal sobre API real antes de pedir revisión.

## Riesgos y notas

- Propiedad: los pasos 1–3 afectan al frontend compartido de P1 y requieren su revisión de PR. La autorización del usuario para tocar ese código está confirmada; las fachadas y componentes de negocio de P2–P5 quedan como consumidores.
- Una incidencia funcional ajena detectada durante la aceptación se documentará y se consultará antes de ampliar el cambio. No se modifican ni debilitan tests existentes para hacer pasar el nuevo aspecto.
- RF08 y validaciones externas siguen separados. La interfaz mostrará el estado pendiente con honestidad.
- La spec existente fija el alcance y el criterio mobile-first; esta entrega no es una reescritura del producto ni del diseño de cada pantalla.
