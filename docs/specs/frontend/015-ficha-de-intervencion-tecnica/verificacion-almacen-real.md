# Integración real del almacén y actualización de BD · 2026-12-06

Refs #231 y [PR #309](https://github.com/josejavigb/urbanpulse-/pull/309). Código probado: `561d777`; base anterior `ba86fae` (#291) y aplicación actual con #292 integrada. Solo datos sintéticos, PostgreSQL 16 nuevo y un directorio temporal de adjuntos. Perfil `dev`, JWT y API reales, frontend de producción servido por el preview de Vite. No se interceptó ninguna petición `/api`.

## Rectificación del diagnóstico anterior

La prueba temporal que reprodujo un error por el orden `…1810` → `…1800` usaba Flyway directamente sin cargar la configuración de Spring. Omitía `spring.flyway.out-of-order: true`, presente en UrbanPulse desde `d145d49`. No demostraba un bloqueo de actualización de la aplicación. Esa conclusión se retiró de #309/#231 y del plan.

Esta comprobación arranca primero la aplicación de `ba86fae`, crea datos por API y después arranca la aplicación actual **sobre la misma BD y los mismos archivos**, sin sobrescribir la configuración de Flyway ni modificar migraciones. El backend actual arranca, Hibernate valida el esquema y la incidencia anterior recibe su UUID.

Historial observado tras actualizar:

| Versión | Orden de instalación |
|---|---:|
| `202612051810` · ubicación del adjunto | 27 |
| `202612051800` · UUID | 28 |

La incidencia mantiene su ID numérico y su estado `IN_PROGRESS`. El archivo anterior se descarga autenticado y coincide byte a byte; los comentarios anteriores siguen presentes. El UUID asignado permanece estable después del resto de operaciones.

## Fallo y recuperación desde la interfaz

Se utiliza el adaptador `LOCAL` real. Después de arrancar, se sustituye temporalmente su directorio aislado por un fichero, provocando un error de escritura real; luego se restituye el directorio original. No se usa un proveedor externo ni un adaptador simulado.

| Caso | Resultado |
|---|---|
| Guardar comentario y PNG con almacén no disponible | Comentario 201; subida 503 con `ATTACHMENT_STORAGE_UNAVAILABLE` |
| Mensaje y borrador | Error específico, comentario confirmado y archivo seleccionado conservados; no aparece el aviso de respuesta sin confirmar |
| Ausencia de reintento automático | Un POST de comentario y un POST de archivo antes de la intervención manual |
| Estado tras el fallo | Continúa en curso; no se llama a `:resolve`; no aparece un adjunto nuevo |
| Recuperar directorio y pulsar «Reintentar evidencia» | Archivo 201; no se repite el comentario |
| Persistencia final | Dos archivos: el anterior y exactamente uno nuevo. Dos comentarios: el anterior y exactamente uno nuevo |
| Descarga autenticada | Ambos archivos coinciden byte a byte con el PNG de prueba |
| Sesión y trazabilidad | Sesión real después del login; mismo ID, UUID y estado en curso al finalizar |

La incidencia sintética está en Málaga (`36.7213, -4.4214`). El PNG se genera localmente para la prueba; no contiene fotos ni datos personales reales.

## Comprobación visual

Cuatro combinaciones: **360/1366 px × claro/oscuro**, sin desbordamientos horizontales ni errores JavaScript. Capturas durante el fallo, antes del reintento:

- [Móvil, 360 px, claro](screenshots/storage-unavailable-mobile-light.png).
- [Escritorio, 1366 px, oscuro](screenshots/storage-unavailable-desktop-dark.png).

Resultados sanitizados y contadores: [verificacion-almacen-resultados.json](verificacion-almacen-resultados.json).

## Repetición

1. Preparar PostgreSQL 16 vacío y almacenamiento temporal según [development.md](../../../development.md), con puertos propios y un secreto JWT temporal fuera del repositorio.
2. Ejecutar `ba86fae` con `dev`. Crear por API un departamento/categoría sintéticos, una incidencia, asignarla y empezarla. Guardar un comentario y un PNG previos.
3. Detener solo ese backend y arrancar la versión actual con la misma BD, directorio y secreto. Usar la configuración Flyway existente. Comprobar el UUID y la descarga anterior.
4. Entrar como el técnico por la UI, escribir otra visita y seleccionar un PNG. Hacer no escribible la raíz temporal de la forma indicada, guardar y comprobar el 503 y los contadores.
5. Revisar tamaños/temas. Restaurar el directorio, reintentar manualmente y comprobar cantidades, descarga, UUID y estado final.
6. Retirar únicamente los procesos, contenedor, volumen y copia de trabajo creados para la prueba. En esta ejecución quedaron retirados; no se usó la restauración ni el dataset del equipo.

## Compatibilidad con el mapa de personal · 2026-12-06

Se combinó en una copia de trabajo aislada nuestra revisión `deb1b51` (#309) con `ba1cd49` de #304, actualizada por Javier/Copilot. No se modificó ni publicó la rama de Javier y no se hizo merge en `develop`.

- Único conflicto: dos entradas añadidas en el mismo punto de `CHANGELOG.md`. Se conservaron ambas en la copia temporal. Ningún conflicto de código, API o migraciones; D-F3 (mapa) y D-F4 (adjuntos) quedan diferenciadas.
- `npm run lint` y `npm run build`: código 0. Permanecen los avisos existentes de identity y tamaño del bundle, sin corregir código ajeno.
- `npm test`: **58 archivos, 617 tests aprobados**, duración 87,74 s. Incluye los tests de mapa, navegación y detalle, y las cinco regresiones del almacén de #309. No se añadieron dependencias ni se alteraron tests/configuración para ejecutar esta combinación.
- Revisado el consumo de RF08: cuatro límites, filtros admitidos y `limit=500`; omite distrito/departamento con aviso, usa `items/truncated`, no recorre cursores ni encadena peticiones. El mapa parte de Málaga y consulta al terminar el movimiento; descarta respuestas canceladas. Los tests cubren navegación mapa → detalle → atrás conservando filtros, zona y selección.
- Backend y OpenAPI no cambian en esta combinación; conserva la verificación de 1689 tests backend de #309. No se presenta como una nueva ejecución backend ni como prueba real de las teselas.

Esta evidencia acredita compatibilidad del código combinado y de sus pruebas automatizadas. No cierra el recorrido desde «Mis trabajos», la autorización definitiva del técnico (#192/#293), ni #231. #304 y #309 siguen requiriendo su revisión/integración humana. La copia temporal se retiró al terminar.

## Regresión real del contexto del detalle · 2026-12-06

Comprobación adicional de #205 sobre `98a3140`, con PostgreSQL 16 nuevo, API/JWT reales y el build de producción. No se interceptaron peticiones API. Se prepararon dos incidencias sintéticas dentro de Málaga y **un activo de prueba identificado como `SYNTHETIC-P5-1`**, sin inventar barrios/distritos ni presentarlo como un dato municipal verificado. Solo la fuente de ese activo tenía vigencia local, por lo que la calidad esperada era `DEGRADED`.

| Comprobación | Resultado |
|---|---|
| Alta y enriquecimiento asíncrono | Dos contextos persistidos para dos incidencias; un candidato cercano y ninguno para la segunda |
| Elección explícita | Ningún activo elegido inicialmente; selección desde la UI confirmada por API y conservada tras recargar |
| Procedencia y degradación | Se muestran fuente, identificador, fechas locales y observación municipal ausente; no se fabrica una fecha de observación |
| Contexto protegido | Sin token: 401. ADMIN, CITIZEN y TECHNICIAN: 403 `FORBIDDEN`, sin `nearbyAssets` en el error; se mantiene el contrato vigente de acceso exclusivo OPERATOR |
| Sin activo | El mensaje de ausencia de candidatos y el reporte siguen visibles |
| Caída aislada del contexto | Renombrar temporalmente `urban_contexts` en la BD de prueba provoca 500 `INTERNAL_ERROR` sin nombre de tabla en la respuesta; el reporte principal y el reintento siguen visibles |
| Recuperación | Restaurar la tabla y pulsar Reintentar recupera el activo ya seleccionado; siguen existiendo exactamente dos contextos |
| Tamaños y temas | 360/1366 px, claro/oscuro: sin desbordamientos ni errores JavaScript |

La captura de escritorio oscuro se inspeccionó visualmente. Las teselas se bloquearon y la UI mostró su aviso; no acredita el proveedor externo. Al terminar se restauró la tabla y se retiraron el backend, preview, contenedor PostgreSQL y almacenamiento aislados. No se modificó código, esquema versionado, migraciones ni datos del equipo.

Esta prueba cubre el comportamiento vigente del detalle. No cierra el control de ámbito por asignación pendiente de #192/#293 ni sustituye la comprobación desde el tablero.

## Límites

- No acredita disponibilidad de datos municipales ni teselas OpenStreetMap. Las teselas se bloquearon durante la navegación; se comprobó el estado degradado con coordenadas visibles.
- No se valida un proveedor externo real: se prueba un fallo de disco con el contrato publicado de #291. Respuestas perdidas y otros errores siguen cubiertos por MSW y mantienen D-F4 abierta.
- No son mediciones de capacidad/pico ni sustituyen la integración desde «Mis trabajos» o la política pendiente de #192.
