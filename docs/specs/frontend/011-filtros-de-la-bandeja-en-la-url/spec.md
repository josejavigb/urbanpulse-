---
estado: implementada
modulo: frontend
rf: [RF07]
autor: Javi
fecha: 2026-11-28
---

# 011 · Filtros de la bandeja en la URL

Issue: #204

## Objetivo

Hoy los filtros de la bandeja viven en el estado de la pantalla: al abrir una incidencia y volver, o al recargar, se pierden (V1-07). Además hay que pulsar "Aplicar filtros", y en el móvil el formulario ocupa toda la pantalla antes de la lista. Esta spec aplica el diseño aprobado de la bandeja (#232): los filtros van en la URL, se aplican al cambiarlos, se pueden quitar uno a uno y en el móvil empiezan plegados.

## Alcance

- Incluye, en `frontend/src/features/search/inbox/`:
  - leer y escribir los filtros en la URL de `/inbox`, con los mismos nombres que la API;
  - aplicar cada filtro al cambiarlo, sin botón de aplicar;
  - una lista de filtros activos con un botón para quitar cada uno;
  - el panel de filtros plegable, que empieza plegado en pantallas estrechas.
- Fuera de alcance:
  - La búsqueda por texto ("Referencia o título"): la API de RF07 no la tiene. Irá en otra spec con su cambio de backend.
  - La ordenación elegida por el usuario: la API ordena siempre igual (spec `search/007`).
  - El mapa y la selección compartida entre lista y mapa: esperan a la PR #181 (spec `frontend/012`).

## Criterios de aceptación

Cada criterio se convertirá en al menos un test (Vitest + Testing Library, con la API simulada con MSW).

1. Dado `/inbox?statuses=VALIDATED&categoryId=2&createdFrom=2026-03-29&createdTo=2026-03-30&priority=HIGH&districtId=district-7&departmentId=4`, cuando se carga la pantalla, entonces la consulta a la API lleva esos filtros y el formulario los muestra marcados.
2. Dado la bandeja sin filtros, cuando el usuario cambia un filtro, entonces la URL y la consulta se actualizan sin pulsar ningún botón, y se descartan los resultados anteriores.
3. Dado una URL con valores que no existen (un estado o una prioridad desconocidos, una fecha mal escrita), cuando se carga la pantalla, entonces esos valores se ignoran y la consulta sale sin ellos.
4. Dado "Creada desde" posterior a "Creada hasta", cuando el usuario cambia una de las dos, entonces no se consulta y se muestra un error junto al campo. Al corregirlo, se consulta.
5. Dado filtros activos, cuando el usuario pulsa "Quitar" en uno de ellos, entonces se quita solo ese y los demás se mantienen en la URL y en la consulta.
6. Dado filtros activos, cuando el usuario abre una incidencia y vuelve atrás, entonces la bandeja muestra y consulta los mismos filtros.
7. Dado filtros activos, cuando el usuario pulsa "Limpiar filtros", entonces la URL queda sin filtros y la consulta vuelve a la bandeja inicial del rol.
8. Dado una pantalla estrecha, cuando se carga la bandeja, entonces el panel de filtros está plegado y su resumen dice cuántos filtros hay activos ("Filtros (2)").
9. Dado la bandeja abierta con filtros, cuando la URL cambia sin salir de la pantalla (por ejemplo, al pulsar "Bandeja" en la barra inferior), entonces el formulario, los filtros activos y la consulta pasan a los de la nueva URL.

## Contrato (ADR-0008)

Sin cambios. Usa `GET /api/v1/search/incidents` (spec `search/007`). Los parámetros de la URL de la pantalla son los mismos que los de la API: `statuses` (repetible), `categoryId`, `createdFrom`, `createdTo`, `priority`, `districtId` y `departmentId`.

## Decisiones de diseño

1. **La URL es la única fuente de los filtros aplicados.** Se conservan al volver del detalle (que ya usa `navigate(-1)`), al recargar y al compartir el enlace, sin guardar nada aparte.
2. **Cada cambio reemplaza la entrada del historial** (`replace`), en vez de añadir una por filtro. Así "Volver" desde la bandeja no recorre cada filtro que se tocó.
3. **Los mismos nombres que la API** (como pide el DD-006 para los filtros compartidos con el mapa y el panel).
4. **Valores no válidos se ignoran, sin error.** Una URL vieja o mal copiada no debe dejar la bandeja rota.
5. **Plegado según el ancho, al cargar.** En pantallas de menos de 720 px empieza plegado, como en el diseño aprobado; en las anchas, abierto. Después lo decide el usuario.

## Eventos (ADR-0004)

Ninguno.

## Datos (ADR-0005)

Ninguno.

## Impacto en otros módulos

Ninguno. Solo cambia `features/search/inbox`.

## Supuestos

1. `[CONFIRMADO]` La flecha "Volver" del detalle hace `navigate(-1)` (`frontend/src/app/Page.tsx`).
2. `[CONFIRMADO]` La bandeja ya cancela la consulta anterior al cambiar los filtros (`AbortController`).

## Preguntas abiertas

Ninguna.
