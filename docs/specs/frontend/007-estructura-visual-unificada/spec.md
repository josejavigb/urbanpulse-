---
estado: implementada
modulo: frontend
rf: [RF01, RF03, RF06, RF07, RF13, RF14, RF24]
autor: juanjosolerg
fecha: 2026-11-05
---

# 007 · Estructura visual y navegación unificadas

Issue: [#158](https://github.com/josejavigb/urbanpulse-/issues/158).

La [spec frontend/012](../012-navegacion-superior-y-temas/spec.md) actualiza la posición de la navegación, la cabecera y los temas. Aquí se conserva el alcance de la primera unificación.

Aprobación de la spec y del plan: confirmada por el usuario en esta conversación el 2026-11-05. Implementación verificada en `feature/frontend-unified-shell`, pendiente de revisión del equipo e integración en develop.

## Objetivo

Presentar las pantallas v1 integradas como una aplicación coherente, fácil de recorrer y adaptada a móvil y escritorio. Esta primera entrega mejora la estructura compartida; los ajustes internos posteriores se separarán por bloque para que cada responsable los revise.

## Estado observado

Auditoría sobre `develop` a1b3f0b:

- Ya existen login, registro, perfil, alta, mis incidencias, bandeja, detalle y notificaciones, conectados con la API real y la sesión común.
- `access.ts` permite `/incidents/new` a todos los roles, pero `BottomNav.tsx` solo ofrece Nueva al ciudadano. El personal necesita conocer la URL para acceder desde la interfaz actual.
- `app.css` limita el contenido a 720px y conserva una barra inferior de cuatro columnas a cualquier anchura. En escritorio falta una distribución propia que organice navegación y contenido.
- `AppHeader` muestra el título y el rol. La identidad UrbanPulse queda principalmente en la entrada; falta continuidad de marca en la estructura con sesión.
- `/map` sigue en construcción, pero se ofrece como destino normal al personal. No debe confundirse ese hueco con una funcionalidad entregada.
- Los componentes compartidos, Inter y los tokens `--up-*` ya permiten unificar sin introducir una biblioteca ni cambiar la paleta acordada.

## Alcance

Incluye:

- Estructura con sesión (`Page`, navegación, cabecera y estilos compartidos) que conserva las pantallas existentes.
- Identidad UrbanPulse discreta y constante, título de pantalla claro y rol del personal visible.
- Barra inferior en móvil y navegación lateral en escritorio desde 1024px. Contenido de lectura/formulario con ancho controlado; zona principal de escritorio de hasta 1120px, sin estirar los campos de formulario a todo el ancho disponible.
- Acceso Nueva para todos los roles ya autorizados, sin cambiar permisos. Ciudadano: Mis incidencias, Nueva, Avisos y Perfil. Personal: Bandeja, Nueva, Mapa, Avisos y Perfil.
  > **Nota (2026-12-12):** la spec [`incidents/017`](../../incidents/017-alta-auditada-y-medida/spec.md) deja el alta de incidencias solo al ciudadano: el personal ya no ve «Nueva» en la navegación, y `/incidents/new` es solo de `CITIZEN`. Lo de aquí es la decisión original.
- Mapa se identifica como «En preparación» y no se ofrece como enlace activo mientras su ruta continúe siendo un placeholder. Se conserva la ruta y la propiedad P4; no se construye RF08 bajo este issue.
- Enlace para saltar al contenido y foco de teclado visible. Estado de sección activa claro; Nueva no activa simultáneamente Mis incidencias. Dentro de un detalle no se inventa una procedencia: el botón Volver mantiene el comportamiento existente.
- Jerarquía y espaciados comunes con los tokens de la guía, manteniendo mensajes por code y regiones de aviso de los componentes existentes.

Fuera de alcance:

- Nuevos endpoints, contratos, permisos, autenticación, entidades o migraciones.
- Implementar mapa general RF08, estadísticas, administración u otras pantallas no entregadas por sus responsables.
- Reescribir formularios, paginadores, panel de acciones, notificaciones o lógica del contexto. Los cambios internos que revele la aceptación se documentarán antes en la spec del bloque afectado.
- Cambiar la paleta de la guía, instalar bibliotecas o introducir un estado global nuevo.
- Declarar validadas las fuentes municipales o las teselas reales. Su comprobación externa sigue pendiente.

## Criterios de aceptación

1. Dada una sesión de cualquiera de los cuatro roles, cuando abre una pantalla integrada, entonces dispone de una navegación común y puede llegar a Nueva, Avisos y Perfil con los permisos actuales; el ciudadano también a Mis incidencias y el personal a Bandeja. No aparecen destinos activos sin pantalla funcional.
2. Dada la ruta Nueva o una ruta principal, cuando se muestra la navegación, entonces hay una única sección activa identificada visualmente y con `aria-current`; Mis incidencias no se marca al crear. En una ruta de detalle ninguna sección se atribuye sin una correspondencia definida.
3. Dada la pantalla Mapa aún pendiente, cuando el personal consulta la navegación, entonces el destino se identifica como En preparación y no dispara una navegación desde un control deshabilitado. El acceso directo conserva el placeholder actual y sus permisos. Al entregar P4 RF08, una configuración única de disponibilidad permitirá activarlo con pruebas.
4. Dada una pantalla integrada a 360px o 390px, cuando se recorre su contenido y navegación, entonces no hay desbordamiento horizontal, el último control queda accesible por encima de la barra y el área segura del dispositivo se respeta. Los controles de la estructura conservan al menos 48px de tamaño táctil.
5. Dada una pantalla a 1024px o 1440px, cuando se muestra la aplicación, entonces la navegación lateral y el contenido no se solapan, la lectura tiene un ancho controlado y la cabecera mantiene marca, título y rol sin duplicar una segunda jerarquía principal. Al redimensionar se conserva la sesión y el estado de los formularios porque no se montan dos copias de las pantallas.
6. Dado un usuario de teclado, cuando empieza a tabular, entonces puede saltar al contenido principal y acceder a los destinos disponibles con foco visible; el destino activo y el estado pendiente tienen un nombre accesible y no dependen solo del color. La estructura compartida contiene un único `main`.
7. Dados los recorridos reales ciudadano → alta → lista → detalle, y personal → bandeja → detalle → acción → avisos/perfil, cuando se ejecutan tras el cambio, entonces se conservan permisos, formularios, adjuntos autenticados, comentarios, contexto protegido y confirmaciones de P3. Salir o recibir 401 conserva el comportamiento de la sesión común.

## Contrato (ADR-0008)

Se consumen las mismas rutas REST y tipos generados de las specs frontend/001–006 y search/007. Esta entrega no añade llamadas a la API ni modifica solicitudes, respuestas o errores. Continúan `apiFetch`, `fetchBlob`, `ApiError` y los mensajes elegidos por `code`.

## Eventos (ADR-0004)

Sin cambios en eventos publicados o consumidos. El contexto sigue siendo eventual; las pantallas actuales conservan el estado Calculando y sus reintentos.

## Datos (ADR-0005)

Sin cambios en tablas, columnas, almacenamiento de sesión o adjuntos. No hay migraciones.

## Impacto en otros módulos

| Responsable | Impacto declarado y revisión |
|---|---|
| P1 | `frontend/src/app/{Page,BottomNav,access}.tsx/ts`, `app.css`, `frontend/src/ui/AppHeader.tsx` y estilos comunes; revisar estructura, navegación, accesibilidad y conservación de sesión/guardas. No se cambian los servicios de identidad. |
| P2 | Alta y Mis incidencias son consumidores de Page y de la navegación; verificar que el personal puede llegar al alta y que el recorrido ciudadano no cambia. No se modifican sus componentes de negocio en esta entrega. |
| P3 | Acciones y avisos son consumidores; comprobar confirmaciones, foco y errores. No se modifica el panel de acciones ni el envío de notificaciones. |
| P4 | Bandeja consume la estructura; revisar la presentación explícita de Mapa pendiente y su activación futura. No se modifica su búsqueda ni se implementa RF08. |
| P5 | Detalle y contexto consumen la estructura; verificar identidad de la incidencia, rol, adjuntos, comentarios, mapa y selección sin remonte de acciones. |

Las rutas exactas y tests de cada paso se fijarán en el plan tras aprobar esta spec. Las PR se mantendrán pequeñas y pedirán revisión al propietario de los archivos compartidos. Autorización del usuario para ampliar el trabajo al frontend común: confirmada en esta conversación; no sustituye la revisión del equipo.

## Supuestos

- [CONFIRMADO] La unificación conserva React/TypeScript/Vite, Leaflet y la guía actual (ADR-0012).
- [CONFIRMADO] El usuario autoriza trabajar en el frontend compartido y coordinar cambios que afecten a otros bloques.
- [CONFIRMADO] La revisión funcional anterior de a1b3f0b tiene 374 tests de frontend y 1409 de backend correctos; la ejecución backend necesitó limitar la caché de contextos del entorno tras agotar disco temporal. Esa evidencia no verifica todavía esta propuesta.
- [CONFIRMADO] El mapa general no está entregado en este develop; Nueva sí existe para todos los roles.
- [INFERIDO] La mejor primera entrega es mejorar la estructura común y conservar las pantallas, antes de proponer cambios internos por bloque.

## Preguntas abiertas

Ninguna decisión técnica bloqueante. Los cambios compartidos requieren revisión de P1 antes de integrar la PR.
