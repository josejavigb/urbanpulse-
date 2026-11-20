# Frontend de UrbanPulse · Segunda iteración

Propuesta para revisar en [#201](https://github.com/josejavigb/urbanpulse-/issues/201). Fernando construye la experiencia visual común. Cada responsable conecta su bloque cuando el contrato está disponible. Esta guía parte del router y del OpenAPI de `develop` en `50b3950`, de la [guía visual existente](../guia-visual/README.md) y del [reparto de la PR #187](https://github.com/josejavigb/urbanpulse-/pull/187). La PR de reparto propone siete DD y su validación con el profesor. Las opciones de esta página están abiertas a revisión.

[Abrir las diez pantallas editables en Figma](https://www.figma.com/design/LOH1csso5JmxePJwuOC2ao).

## Ronda actual · Acceso con Málaga en volumen

La primera ronda con ilustración queda archivada. La decisión abierta en #201 compara dos composiciones con geometría propia. Descargar [el prototipo HTML](./acceso-3d/urbanpulse-malaga-3d.html), abrirlo en un navegador y arrastrar sobre la ciudad. Las flechas permiten girar e inclinar. Los botones + y − ajustan el zoom. «Explorar la demo» permite comparar las dos vistas de cada perfil con datos ficticios.

| Acceso | Material y composición |
| --- | --- |
| [A · Mediodía](./acceso-3d/acceso-mediodia.svg) | Piedra arena, cubierta de terracota, mar azul verdoso y vegetación oliva. Formulario a la derecha. |
| [B · Hora dorada](./acceso-3d/acceso-hora-dorada.svg) | Cámara desde el muelle, tonos de atardecer y formulario oscuro a la izquierda. |

[Comparativa de las diez vistas por perfil, para importar en Figma](./acceso-3d/vistas-por-perfil.svg). Las dos vistas de acceso también son SVG editables. La escena está construida con polígonos en tres dimensiones y proyección Canvas. Las dimensiones y la trama urbana son interpretativas. La demo funciona sin credenciales, servicios ni descargas externas. El acceso real seguirá el contrato de identidad.

## Detalle de incidencia · Dos opciones para revisar

Descargar [el prototipo autónomo](./detalle/urbanpulse-detalle.html) y abrirlo en el navegador. El ejemplo UP-1042 usa los mismos cuatro eventos y dos fotos en ambos diseños. «A · Historial» prioriza el cambio de estado más reciente. «B · Evidencias» amplía el espacio de las fotografías. En móvil la sección principal aparece primero. Al alternar se conserva la foto seleccionada y los eventos desplegados. Los controles de la galería permiten ampliar la foto, recorrerla con las flechas del teclado y volver al punto de partida con Escape.

- [Diseño A para Figma](./detalle/detalle-historial.svg) · [Diseño B para Figma](./detalle/detalle-evidencias.svg).
- Juanjo es el responsable del detalle en #205. José aporta los datos del ciclo de vida. La [spec del detalle](../../specs/frontend/004-detalle-de-incidencia/spec.md) define paginación, acceso y adjuntos autenticados. Los datos de esta revisión son ficticios.
- Fotografías ilustrativas de Daniel Capilla en Wikimedia Commons, [El Sonajero 02](https://commons.wikimedia.org/wiki/File:El_Sonajero_02.jpg) y [El Sonajero 03](https://commons.wikimedia.org/wiki/File:El_Sonajero_03.jpg), bajo [CC BY-SA 4.0](https://creativecommons.org/licenses/by-sa/4.0/). Se han reducido y el HTML incorpora las copias WebP para funcionar sin conexión.

El equipo elegirá la composición antes de integrar el timeline y el carrusel de Aceternity en React. La siguiente vista prevista es el alta con adjuntos. La rama de implementación evaluará Tailwind v4, el registro shadcn y los bloques Pro autorizados.

## Primera ronda archivada · Portadas ilustradas

| Opción | Composición | Qué revisar |
| --- | --- | --- |
| [A · Centro y puerto](./portada-a.png) | Ilustración a sangre y titular sobre un degradado. | Se reconocen la ciudad y el muelle al entrar. Verificar contraste al recortar el fondo. |
| [B · Portal ciudadano](./portada-b.png) | El texto y la acción principal quedan a la izquierda. La ciudad ocupa el panel derecho. | Se lee con facilidad y la composición admite texto más largo. |
| [Móvil · 360 px](./portada-movil.png) | Titular y acción primero, con el paisaje debajo. | Comprobar lectura, foco y entrada a cuenta sin esperar a que cargue el paisaje. |

La propuesta inicial colocaba A en escritorio y una columna en móvil. En la raíz anónima, «Comunicar incidencia» inicia el flujo y recupera el destino tras el acceso. «Mis reportes» abre el listado personal con sesión. Para quien ya inició sesión se conserva el destino de su rol.

Las dos portadas de la primera ronda usaban una ilustración. Si se elige un diorama navegable, necesitamos la geometría, materiales y procedencia de los activos. Antes de producirlos, revisar el modelo de la compañera si el equipo puede compartir el original, validarlo contra el frente marítimo y comprobar sus condiciones de reutilización. Ofrecer la imagen estática desde el primer render.

## Pantallas y contratos

Las rutas de referencia están en [routes.tsx](../../../frontend/src/app/routes.tsx). Los paths de la tabla son relativos a `/api/v1`. Consultar [OpenAPI](../../api/openapi.json) para métodos, parámetros y esquemas. El registro de auditoría administrativo y la bandeja ya existen.

| Pantalla | Integración actual | Maqueta o cambio pendiente | Responsable de integrar |
| --- | --- | --- | --- |
| Portada, entrada y perfil | Sesión y destino por rol, `/login`, `/register`, `/profile` | Entrada pública con retorno tras autenticación. Revisar teclado y foco. | Fernando en portada, Nacho en identidad |
| [Mis reportes](./mis-reportes.png) · `/incidents` | Listado paginado de reportes propios en `/incidents` | V1-08 orden y filtros globales. Volver a primera página al cambiar criterios. Probar dos propietarios. | Fernando · [#193](https://github.com/josejavigb/urbanpulse-/issues/193) |
| [Nuevo reporte](./nueva.png) · `/incidents/new` | Alta en `/incidents` y archivos en `/incidents/{id}/attachments` | DD-005. Conservar el ID tras el alta. Ante un archivo fallido reintentar solo ese archivo, con indicación individual. | Fernando · [#191](https://github.com/josejavigb/urbanpulse-/issues/191) y [#198](https://github.com/josejavigb/urbanpulse-/issues/198)–[#200](https://github.com/josejavigb/urbanpulse-/issues/200) |
| [Detalle](./detalle.png) · `/incidents/:id` | Incidencia, `assignments`, `priority-changes`, `status-changes`, comentarios y `urban-context` | V1-06 departamento e historial de prioridad con motivo. DD-004 enlace reporte/incidencia según permisos. DD-002 procedencia, fecha de observación y contexto degradado. | Juanjo en presentación, José en datos del ciclo, Fernando en enlaces y permisos |
| [Panel y bandeja](./panel.png) · `/inbox` y `/map` | Búsqueda, distritos y candidatos en `/search`. La pantalla del mapa está en construcción. | V1-01/02/03/07. Filtros de distrito y periodo conservados al volver, estadísticas con denominador explícito y selección compartida. El croquis y las cifras de la maqueta son ficticios. | Javi en el panel, Juanjo en el endpoint [#180](https://github.com/josejavigb/urbanpulse-/issues/180) · PR [#181](https://github.com/josejavigb/urbanpulse-/issues/181) |
| [Avisos](./avisos.png) · `/notifications` | Listado, `/notifications/{id}:read` y preferencias | V1-09 contador de pendientes coherente con la lectura en servidor. V1-04 avisos y cola por departamento según asignación. | José, coordinado con Nacho para departamentos |
| [Administración](./personal.png) · `/admin` | Catálogos de departamentos y categorías, perfil en `/users/me` | V1-10 alta de personal por administrador. Correo, rol y departamento son una hipótesis de formulario para validar en la spec. | Nacho |
| [Auditoría](./auditoria.png) | `/admin/audit-logs` consulta el registro actual en `/audit-logs` | F5 y DD-003. Nuevo permiso AUDITOR y acceso ADMIN. Acordar filtros, paginación, actor y datos visibles con P1. | José en eventos y consulta, Nacho en autenticación y guardas |

## Sustituir los datos de ejemplo

1. Partir de la pantalla existente y anotar en su spec el escenario y los datos mínimos que necesita. Para el panel distinguir reportes ciudadanos de incidencias normalizadas. Para datos externos distinguir la fecha de observación de la fecha de consulta.
2. Mantener el cliente y los tipos de `frontend/src/api/`. Si el contrato ya está en OpenAPI, generar tipos con `npm run generate:api` desde `frontend/` y probar también con el servicio real. Aislar las respuestas futuras en escenarios de desarrollo o pruebas con MSW. La compilación de producción debe seguir usando el cliente normal.
3. Preparar fixtures sintéticos de carga, vacío, éxito y error. Incluir reintento parcial de adjuntos, contexto externo caído y acceso por URL con rol incorrecto. El contador debe reflejar el total filtrado que devuelve el servicio. Una página cargada no permite calcular el total global.
4. Cuando el contrato se apruebe, el dueño del bloque enlaza la spec y el DD, regenera tipos, conecta la respuesta y mantiene las fixtures como pruebas. Verificar en la red del navegador la petición real, sesión, paginación y estados 401/403/404 según el contrato. Adjuntar evidencia a la PR.
5. Fernando revisa a 360 px, con teclado, foco visible, áreas táctiles de 48 px y movimiento reducido. Conservar Inter, tokens `--up-*` y la terminología del dominio. Revisar con dos perfiles antes de cerrar permisos o datos por propietario.

## Málaga en 3D

La portada comunica el lugar. El mapa operativo debe ayudar a localizar una incidencia. La prueba propone abrir en el Centro, permitir desplazarse hasta Muelle Uno y mantener Leaflet 2D y la lista accesibles. Cargar el motor 3D al solicitarlo. Conservar filtros, selección y posición al cambiar de vista.

El [ejemplo de MapLibre](https://maplibre.org/maplibre-gl-js/docs/examples/display-buildings-in-3d/) eleva huellas con los atributos disponibles. Comprobar geometría, altura, alineación y atribución de las teselas en Málaga. Para una Catedral, Alcazaba o Farola reconocibles de cerca, evaluar modelos específicos con licencia compatible y georreferenciación. Registrar coste de descarga y tiempo de interacción en un móvil representativo. Si se decide cambiar el motor o incorporar otro proveedor, documentar la decisión después de la prueba. [OpenFreeMap](https://openfreemap.org/quick_start/).

## Referencias de diseño

Seleccionamos las composiciones «Hero with background image» y «Hero with content on left» de [Mantine](https://ui.mantine.dev/category/hero/) para las portadas. El bloque [dashboard-01 de shadcn/ui](https://ui.shadcn.com/blocks) orienta la navegación y los indicadores del panel. La plantilla [Dashboard de MUI](https://mui.com/material-ui/getting-started/templates/dashboard/) sirve para estudiar densidad de lectura en auditoría. Son referencias de composición. La decisión sobre dependencias corresponde a la spec de implementación.

## Tareas de implementación y reparto

| Entrega | Responsable | Seguimiento |
| --- | --- | --- |
| Elección de portada, portada pública, estudio 3D y prototipo ciudadano | Fernando | [#201](https://github.com/josejavigb/urbanpulse-/issues/201), [#202](https://github.com/josejavigb/urbanpulse-/issues/202), [#203](https://github.com/josejavigb/urbanpulse-/issues/203) y [#208](https://github.com/josejavigb/urbanpulse-/issues/208) |
| Panel, filtros e indicadores | Javi | [#204](https://github.com/josejavigb/urbanpulse-/issues/204) y DD-006 |
| Detalle y contexto territorial | Juanjo | [#205](https://github.com/josejavigb/urbanpulse-/issues/205), [#180](https://github.com/josejavigb/urbanpulse-/issues/180) y DD-002 |
| Auditoría y contador de avisos | José | [#206](https://github.com/josejavigb/urbanpulse-/issues/206), [#209](https://github.com/josejavigb/urbanpulse-/issues/209) y DD-003 |
| Acceso del auditor y alta de personal | Nacho | [#207](https://github.com/josejavigb/urbanpulse-/issues/207) y [#210](https://github.com/josejavigb/urbanpulse-/issues/210) |

Los DD-004 y DD-005 de Fernando se siguen en [#190](https://github.com/josejavigb/urbanpulse-/issues/190) y [#191](https://github.com/josejavigb/urbanpulse-/issues/191). Al revisar sus secciones de interfaz, enlazar los issues de esta tabla que consumen cada contrato. Los cambios de ciclo de vida V1-11/V1-12 necesitan validación con José. La deuda de pruebas de carga inicial del frontend continúa en [#157](https://github.com/josejavigb/urbanpulse-/issues/157).

## Orden de entrega

Elegir portada en [#201](https://github.com/josejavigb/urbanpulse-/issues/201). Acordar el flujo ciudadano y las pantallas operativas con sus propietarios. Abrir una rama corta por issue desde `develop`, con spec y plan según la convención del repo. Compartir cada cambio mediante PR. Actualizar guía, contratos y DD en la misma entrega que afecte a su contenido. La aceptación de DD-001 precede a fijar contratos entre servicios. Registrar un ADR cuando se tome una decisión arquitectónica.