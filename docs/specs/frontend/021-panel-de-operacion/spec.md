---
estado: borrador
modulo: frontend
rf: [RF15, RF17]
autor: Javi
fecha: 2026-12-27
---

# 021 · Panel de operación

Issue: #245 · DD-006 (3, 7.1, 7.4 y 7.5) · Usa `GET /api/v1/search/indicators` (spec `search/012`)

## Objetivo

El personal necesita ver de un vistazo cuántas incidencias hay, en qué estado, de qué categoría, prioridad y distrito, y cuánto se tarda en resolverlas, para un periodo y unos filtros (RF15 y RF17). El endpoint ya existe (spec `search/012`); falta la pantalla.

## Alcance

- Incluye:
  - La pantalla `/panel` para `OPERATOR`, `TECHNICIAN` y `ADMIN`, con su entrada en la navegación.
  - Filtros en la URL con los mismos nombres que la API y que la bandeja y el mapa (DD-006, 7.1): `createdFrom`, `createdTo`, `statuses`, `categoryId`, `priority`, `districtId` y `departmentId`.
  - Periodos rápidos de las vistas aprobadas (#201): 1 día, 1 semana, 1 mes, 6 meses y 1 año, además de fechas a mano.
  - Tarjetas con los totales, barras por estado, prioridad, categoría y distrito, tiempo de resolución y evolución semanal, con componentes propios (DD-006, 6.3 A: sin librería de gráficas).
  - "Datos actualizados hace…" con `dataAsOf` y el botón "Actualizar" (DD-006, N3 y 7.4).
  - El mapa dentro del panel, con los mismos filtros y la lista de lo que se ve al lado (DD-006, O1 y 7.1), con el mismo componente que `/map`. En el móvil, pestañas "Indicadores" y "Mapa y lista" (RQ-06).
  - `/panel` como inicio del `OPERATOR` y del `TECHNICIAN` (DD-006, 7.1).
  - Enlaces "Ver en el mapa" (a pantalla completa) y "Ver en la bandeja" con los mismos filtros.
  - Devolver el mapa al técnico: `search` ya lo acota a lo suyo (D-S2 cerrada con `incidents/011`), así que vuelve a tener `/map` y "Mapa" en la navegación.
- Fuera de alcance:
  - La bandeja completa dentro del panel: se llega con "Ver en la bandeja" y los mismos filtros. Al lado del mapa va la lista de lo que se ve en la zona (decisión 6).
  - Los periodos de 5 años e histórico de las vistas aprobadas: el endpoint admite como mucho 366 días (spec `search/012`, criterio 8).
  - Distinguir reportes de incidencias (DD-004): hasta que `search` lo adapte, `totals.reports` vale lo mismo que `incidents` y no se muestra aparte.

## Criterios de aceptación

**Periodo y filtros**

1. Dado un `OPERATOR`, `TECHNICIAN` o `ADMIN` que abre `/panel` sin periodo en la URL, entonces ve el periodo "1 mes" (los últimos 30 días hasta hoy, en Europe/Madrid), la URL pasa a llevar `createdFrom` y `createdTo`, y se piden los indicadores de ese periodo con `series=WEEK`.
2. Dado un periodo rápido (1 día, 1 semana, 1 mes, 6 meses o 1 año), cuando lo elige, entonces `createdTo` es hoy y `createdFrom`, hoy menos 0, 6, 29, 181 o 364 días; la URL se actualiza sin añadir entradas al historial y se vuelven a pedir los indicadores.
3. Dadas fechas a mano, cuando el inicio es posterior al fin o el periodo pasa de 366 días, entonces se avisa junto a las fechas y no se pide nada; con un periodo válido se aplica como en el criterio 2.
4. Dados los filtros de estado, categoría, prioridad, distrito y departamento, cuando cambia uno, entonces se aplica a la URL y a la petición, y se puede quitar cada filtro activo sin perder los demás, como en la bandeja (spec `frontend/011`).
5. Dada una URL con filtros (al volver del detalle, al recargar o al compartirla), entonces el panel la respeta; lo que no es válido se ignora y un periodo no válido se sustituye por "1 mes".
6. Dado un técnico, entonces el filtro de departamento solo ofrece los suyos (los de su sesión), y el panel dice que solo cuentan las incidencias asignadas ahora a sus departamentos (`scope.departmentScoped`).

**Indicadores**

7. Dada la respuesta, entonces se ven las tarjetas de incidencias, abiertas, en resolución, resueltas, cerradas y rechazadas, con su número y su texto.
8. Dados los grupos, entonces se ven barras por estado, prioridad, categoría y distrito, ordenadas de más a menos, con el nombre y el número siempre en texto (nunca solo el color o el largo). Las categorías y los distritos se nombran con sus catálogos; sin categoría, "Sin categoría"; sin prioridad, "Sin prioridad"; sin distrito, "Sin distrito". Si los catálogos fallan, se muestran los identificadores y el panel sigue funcionando.
9. Dado el grupo por distrito, entonces se explica que una incidencia en el límite de dos distritos cuenta en los dos, así que la suma puede pasar del total (spec `search/012`, criterio 5).
10. Dado el tiempo de resolución, entonces se ven la mediana y el p90 en horas (o días a partir de 48 h) y cuántas incidencias lo tienen; sin ninguna resuelta en el periodo, "Ninguna incidencia del periodo se ha resuelto todavía".
11. Dada la serie semanal, entonces se ve una gráfica de barras de creadas y resueltas por semana y, para lectores de pantalla y teclado, la misma información en una tabla.
12. Dado `dataAsOf`, entonces se lee "Datos actualizados hace …"; si es nulo, "Todavía no hay datos de indicadores". "Actualizar" vuelve a pedir los indicadores sin cambiar los filtros.
13. Dado un periodo sin incidencias, entonces las tarjetas salen a cero y se dice que no hay incidencias con esos filtros, en vez de barras vacías.

**Fallos y concurrencia (DD-006, 7.4)**

14. Dado un error al pedir los indicadores, entonces se muestra según su `code` (`VALIDATION_ERROR`, `FORBIDDEN` o el genérico) en una región `aria-live`, con "Reintentar", y los filtros siguen usables.
15. Dado un cambio de filtro mientras otra petición está en curso, entonces la respuesta antigua se descarta y no pisa a la nueva.

**Navegación**

16. Dados los enlaces "Ver en el mapa" y "Ver en la bandeja", entonces llevan los mismos filtros. Sin estados marcados, el panel cuenta todos, así que el enlace los lleva todos explícitos: sin ellos, la bandeja y el mapa aplicarían los de por defecto de cada rol (DD-006, 7.1). El mapa sigue sin filtrar por distrito ni por departamento y lo avisa (D-F3).
17. Dado un `OPERATOR`, `TECHNICIAN` o `ADMIN`, entonces ve "Panel" en la navegación; un `CITIZEN` o un `AUDITOR` que abre `/panel` ve el aviso de acceso denegado.
18. Dado un `TECHNICIAN`, entonces vuelve a ver "Mapa" en la navegación y puede abrir `/map` (D-S2 cerrada), y la bandeja le muestra "Ver en el mapa".
19. Dado un `OPERATOR` o un `TECHNICIAN` que entra, abre `/`, una ruta que no existe o pulsa "Ir a mi área", entonces llega a `/panel`.

**Mapa (DD-006, O1, O5 y RQ-06)**

20. Dado el panel, entonces el mapa de la zona va en la misma pantalla y pide `GET /api/v1/search/map-incidents` con los mismos estados, categoría, prioridad y periodo que los indicadores. Con distrito o departamento, avisa de que el mapa no los aplica (D-F3); los indicadores sí.
21. Dado un fallo del mapa, entonces se avisa dentro del mapa con "Reintentar", y los indicadores siguen a la vista; y al revés. Al elegir un punto o una fila de la lista de lo que se ve, aparece su ficha con "Ver detalle".
22. Dada una pantalla de menos de 720 px, entonces "Indicadores" y "Mapa y lista" se alternan con pestañas accesibles (`tablist`, flechas izquierda y derecha); en una más ancha se ven las dos partes. El mapa que se muestra al cambiar de pestaña se recoloca y pide su zona.

## Contrato

Solo consume `GET /api/v1/search/indicators` (spec `search/012`), `GET /api/v1/search/map-incidents` (spec `search/008`), `GET /api/v1/categories`, `GET /api/v1/departments` y `GET /api/v1/search/districts`. Tipos generados de `docs/api/openapi.json`. Sin cambios de backend.

## Decisiones de diseño

1. **La URL es la única fuente de los filtros**, como en la bandeja (spec `frontend/011`, decisión 1), con los mismos nombres. Así el panel, el mapa y la bandeja comparten enlace.
2. **Periodo por días, no por meses de calendario:** 1 día, 7, 30, 182 y 365 días hasta hoy, en Europe/Madrid. Es fácil de explicar, siempre cabe en los 366 días del endpoint y no depende de cuántos días tiene el mes.
3. **Siempre `series=WEEK`:** con el máximo de un año son 53 puntos, y la gráfica es parte del panel.
4. **Gráficas propias en CSS y SVG** (DD-006, 6.3 A), con los colores de `tokens.css` y el texto siempre visible. Sin librería nueva (RC-01).
5. **Un solo mapa para `/map` y el panel:** el mapa y su lista de lo que se ve salen de `MapPage` a `MapExplorer`, que recibe los filtros. En `/map` la zona y la selección siguen en la URL (spec `frontend/018`); en el panel no, para que la URL tenga solo los filtros y no haya dos escritores. El panel abre en Málaga.
6. **La lista al lado del mapa es la de la zona**, no la bandeja completa: el DD-006 (7.1) pide "al lado, la lista de lo que hay en la zona". La bandeja sigue a un enlace, con los mismos filtros.
7. **Dos pestañas en el móvil, no tres:** la lista depende de la zona del mapa, así que va con él en "Mapa y lista". Las partes ocultas se esconden con CSS por debajo de 720 px; el mapa observa su tamaño y Leaflet recoloca la zona cuando se muestra.

## Impacto en otros módulos

- **Navegación (spec `frontend/001`, P1):** ruta `/panel` en `access.ts`, `routes.tsx` y su tabla; "Panel" en `TopNav` para el personal; `/map` vuelve a admitir `TECHNICIAN`; el inicio del `OPERATOR` y del `TECHNICIAN` pasa a `/panel` (criterio 19), con sus tests de navegación y de entrada, y el de "Ir a mi área" de `MyIncidentsPage` (P2).
- **Mapa (spec `frontend/018`):** su criterio 8 ("el técnico no ve el mapa") deja de aplicar; se anota en esa spec.

## Deuda técnica

Ninguna nueva. El mapa sigue sin filtrar por distrito ni por departamento (D-F3), y el panel lo avisa.

## Preguntas abiertas

Ninguna. Q-1 (el inicio) y D-F5 (el mapa dentro) se cerraron en la revisión de #401: `/panel` es el inicio del personal y el mapa va dentro.
