# Plan · 013 · Filtros de la bandeja ciudadana

Spec de [frontend/013](spec.md) · [Plan de la API](../../incidents/012-filtros-de-reportes-propios/plan.md) · [Spec y plan de origen](https://github.com/josejavigb/urbanpulse-/tree/56e22844d4d924475dc62cf20f35a93f16b13f0b/docs/specs/frontend/013-filtros-de-mis-incidencias)

La spec aprobada el 30 de noviembre de 2026 incluye los selectores de estado, categoría y orden. Fernando aprobó esta revisión del plan el 2 de diciembre de 2026.

## Punto de partida

- `/incidents` monta `MyIncidentsPage`. `myIncidentsApi.ts` aporta la ruta `?reporter=me` y el tipo de la tarjeta. `useCursorList` añade `pageSize=20` y el cursor usando `apiFetch`. `ListStatus` muestra carga, error y la acción de paginar.
- `MyIncidentsPage` pide el catálogo público activo con `detailApi.categories(signal)` al montar. Conserva los nombres por ID y, si el catálogo falla, renderiza las tarjetas con los datos disponibles. La misma carga abastecerá el selector y los nombres.
- El hook aborta la anterior al iniciar otra petición y comprueba la señal antes de aplicar el resultado, el error o el fin de carga. Al cambiar solo `path`, la limpieza cancela la petición anterior, pero se conservan temporalmente los elementos, el cursor y el estado de error. Una búsqueda de filtros necesita reiniciar ese estado completo. El hook también sirve a historial, comentarios y adjuntos en detalle.

## Pasos

Los archivos de la bandeja están en `frontend/src/features/incidents/list/`. Los comandos npm se ejecutan desde `frontend/`.

### 1. Construir la petición desde el contrato generado (20–35 min)

- **Archivos** `myIncidentsApi.ts` y `myIncidentsApi.test.ts` (nuevo). La entrada de generación es `docs/api/openapi.json`, incorporada en el paso 2 del plan de API.
- **Cambio** Tipar los criterios con la consulta generada del GET. Usar `URLSearchParams`, mantener `reporter=me` y añadir solo estado, categoría y orden no predeterminado cuando estén seleccionados. El hook sigue añadiendo `pageSize=20` y `pageToken`. Generar los tipos con `npm run generate:api`; `frontend/src/api/generated/api.d.ts` es un archivo derivado e ignorado por Git.
- **Criterios y pruebas** CA1 y CA3. `myIncidentsApi.test.ts` verifica la ruta histórica, cada criterio y su combinación, y que volver a los valores predeterminados devuelve exactamente la ruta inicial.
- **Verificación** `npm run generate:api` y `npm test -- src/features/incidents/list/myIncidentsApi.test.ts`.
- [x] Hecho. `npm run generate:api` generó los tipos. `npm test -- src/features/incidents/list/myIncidentsApi.test.ts` pasó 3 tests de CA1 y CA3 que cubren la ruta histórica, cada criterio y su combinación.

### 2. Controles, reinicio de la lista y estados (40–60 min)

- **Archivos** `MyIncidentsPage.tsx`, `MyIncidentsPage.test.tsx` y `list.css`. Reutilizar `frontend/src/ui/SelectField.tsx`, `frontend/src/lib/labels.ts`, `frontend/src/features/incidents/detail/ListStatus.tsx` y `useCursorList.ts`. La regresión compartida se verifica en `frontend/src/features/incidents/detail/useCursorList.test.ts`.
- **Cambio** Mantener los tres selectores y el catálogo en `MyIncidentsPage`. Montar los resultados en un componente hijo con clave igual a la ruta normalizada. Al cambiar un criterio se remonta solo la lista: se descartan filas, error y cursor, se cancela la petición anterior y la primera petición nueva sale sin token. Una respuesta anterior solo pertenece a la instancia desmontada. Los selectores conservan foco y opciones.
- **Cambio** Distinguir la cuenta vacía con «Crear incidencia», los filtros activos sin coincidencias con «Limpiar filtros» y el error recuperable con reintento de la selección vigente. Limpiar borra estado y categoría y conserva el orden. Las páginas siguientes mantienen criterios y token opaco; cuando acaba la lista desaparece «Cargar más incidencias». Con fallo de catálogo, la lista, el estado y el orden siguen operativos.
- **Criterios y pruebas** CA1–CA5. `MyIncidentsPage.test.tsx` amplía MSW y Testing Library: carga dos páginas, cambia cada criterio, comprueba los parámetros y la ausencia del cursor antiguo, y resuelve fuera de orden tanto una primera página como una petición de «Cargar más» de la búsqueda anterior. Verifica que la lista, el cursor y los avisos corresponden a la búsqueda vigente. Cubre categorías pedidas una vez, página final, los dos vacíos, limpiar, error con reintento, etiquetas y enlace al detalle. Ejecutar también las regresiones de `useCursorList`.
- **Verificación** `npm test -- src/features/incidents/list src/features/incidents/detail/useCursorList.test.ts`.
- [x] Hecho. Comando ejecutado, 26 tests en 4 archivos. CA1 y CA3 en `myIncidentsApi.test.ts` y los casos de ruta inicial y paginación de `MyIncidentsPage.test.tsx`. CA2 y CA3 en los casos de cambio de cada criterio y respuestas tardías de primera página y «Cargar más». CA4 en los casos de cuenta vacía, vacío filtrado, limpieza y reintento. Los controles con etiqueta y el enlace al detalle cubren CA5 junto a la prueba en navegador. También pasó `useCursorList.test.ts`.

### 3. Verificar en navegador y registrar evidencia (25–45 min)

- **Archivos** `MyIncidentsPage.tsx` y `list.css` si la revisión descubre un defecto, este `plan.md`, `spec.md` y `CHANGELOG.md` en la entrega conjunta.
- **Criterios y prueba manual** CA2–CA5. Con el backend real en perfil `dev` y dos cuentas ciudadanas de prueba, preparar suficientes reportes propios para dos páginas y reportes de otra cuenta. Entrar en `/incidents`, navegar con Tab y teclado, cambiar estado, categoría y orden, cargar más, limpiar filtros y abrir un reporte. Repetir a 360 px y en escritorio a 1280 px, en claro y oscuro; comprobar foco, etiquetas, ausencia de desbordamiento y recorrido táctil en móvil.
- **Verificación** Seguir `docs/development.md` para arrancar PostgreSQL y el backend con `dev`; desde `frontend/`, `npm ci`, `npm run dev`, `npm test`, `npm run lint` y `npm run build`. Registrar para CA1–CA5 los tests, los comandos, los resultados y la evidencia manual. Pasar la spec a `implementada` cuando todos los criterios estén verificados.
- [x] Hecho. `npm test -- --maxWorkers=2` con Node 22 pasó 475 tests en 49 archivos. La ejecución inicial en paralelo con Maven registró tiempos de espera. `npm run build` terminó correctamente y `npm run lint` terminó con dos avisos existentes en administración.
- CA2, CA3 y CA5 verificados con Playwright en Chrome, con PostgreSQL 16 y el backend local en perfil `dev`. A 360 y 1280 px en ambos temas se comprobó el foco por teclado, la paginación, los filtros, el orden, la limpieza, el acceso al detalle y el ancho de la pantalla. A 360 px también se usó interacción táctil. Con una segunda cuenta se comprobó el aislamiento de reportes. CA4 está cubierto por las pruebas de vacío y reintento de la bandeja.

## Integración y commits

Seguir el orden de integración de #265 descrito en el plan de API. Usar la misma rama `feature/filter-citizen-reports` con el snapshot regenerado y subir una PR para el recorrido completo.

1. `feat(frontend): build citizen report filter queries` después de la instantánea actualizada y las pruebas de serialización.
2. `feat(frontend): add citizen report filter controls` con las pruebas de paginación, carreras y estados.
3. `docs(incidents): record citizen report filter verification` con ambos planes, ambas specs y la entrada de changelog. Registrar las suites de backend y frontend y el recorrido manual antes de abrir la PR con `Closes #193`.
