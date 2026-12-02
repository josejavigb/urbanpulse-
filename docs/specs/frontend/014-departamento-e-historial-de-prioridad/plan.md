# Plan · 014 · Departamento e historial de prioridad en el detalle

Spec: [spec.md](spec.md). Spec y plan aprobados por Juanjo en la conversación de trabajo del 2026-12-02. Refs #205; solo pendiente V1-06, no cierra el resto del issue.

## Pasos

### 1. Departamento actual y resolución de su nombre

- Ficheros: `frontend/src/features/incidents/detail/detailApi.ts`, nuevos `IncidentDepartment.tsx` e `IncidentDepartment.test.tsx` en ese directorio.
- Usar tipos generados `AssignmentResponse` y `DepartmentResponse`, el cliente común y cancelación con `AbortSignal`. Consultar solo `assignments?pageSize=1`; resolver por ID exclusivamente si la primera fila tiene `endedAt=null`. No listar el catálogo completo ni recorrer asignaciones antiguas.
- Estado local de carga, vacío, error y reintento; nombre por ID también si el departamento está inactivo. Si falla el nombre, mantener el ID con aviso y reintento. Si falla la autorización del historial, retirar el departamento protegido. Descartar respuestas canceladas, incluido el segundo GET.
- Tests MSW: activa, sustituida, ausencia, inactivo, error del historial, error del nombre, reintento y cancelación con respuesta tardía. Cubren CA1, CA2, CA5 y parte de CA7.
- Verificar desde `frontend/`: `npm test -- src/features/incidents/detail/IncidentDepartment.test.tsx`.
- [x] Hecho: diez tests del componente en verde; sin recorrer el cursor de asignaciones.

### 2. Historial de prioridad con cursor y errores independientes

- Ficheros: `detailApi.ts`, nuevos `IncidentPriorityHistory.tsx` e `IncidentPriorityHistory.test.tsx`, todos en el directorio del detalle.
- Usar `PriorityChangeResponse`, `useCursorList` con seis filas, `ListStatus`, `PriorityBadge`, `detailActorLabel` y el formato de fecha existente. Mostrar anterior/nueva, motivo, actor y fecha; anterior nula tiene texto propio. Mantener el orden y cursor del servidor, sin ordenar ni combinar con estados.
- Ante 401/403/404 no renderizar filas protegidas retenidas por el hook; conservar el tratamiento común de sesión. El reintento sigue el flujo existente; `INVALID_PAGE_TOKEN` reinicia desde la primera página. No modificar el hook compartido ni sus consumidores para esta funcionalidad.
- Tests MSW: valores nulos, texto seguro, orden, cursor opaco, filas repetidas, fin de página, vacío, fallo inicial y posterior, retirada tras denegación, reintento y cursor inválido. Cubren CA3, CA4 y CA5.
- Verificar desde `frontend/`: `npm test -- src/features/incidents/detail/IncidentPriorityHistory.test.tsx src/features/incidents/detail/useCursorList.test.ts`.
- [x] Hecho: once casos del componente y tres regresiones existentes del hook. Incluye reinicio tras denegación sin reaparecer filas retenidas.

### 3. Montaje condicionado por rol y refresco del detalle

- Ficheros: `IncidentDetailPage.tsx`, `IncidentDetailPage.test.tsx`, `incident-detail.css`; ampliar `testFixtures.ts` solo si los tests anteriores necesitan fixtures comunes.
- Montar ambos bloques únicamente para OPERATOR, TECHNICIAN y ADMIN después de cargar el detalle. Asociar su identidad a incidencia, usuario/rol y revisión; no cambiar el contrato `onChanged`, las acciones de José ni las reglas del servidor.
- Desmontar al perder acceso al detalle; al cambiar rol, incidencia o revisión cancelar peticiones y reiniciar páginas. No conservar filas del usuario anterior. No modificar sesión, navegación ni cliente común.
- Tests MSW: los tres roles, ciudadano sin llamadas protegidas, detalle 403/404 sin llamadas adicionales, cambio de incidencia/usuario/rol, respuesta tardía y refresco tras acción. Confirmar que comentarios, adjuntos, historial de estados y contexto continúan disponibles. Cubren CA5, CA6 y CA7; ejecutar también las regresiones existentes del detalle y acciones.
- Verificar desde `frontend/`: `npm test -- src/features/incidents/detail`.
- [ ] Hecho

### 4. Accesibilidad, verificación completa y entrega

- Ficheros: los componentes/tests/CSS anteriores; esta spec y plan; `CHANGELOG.md` con entrada acotada al entregar la implementación.
- Reutilizar tarjetas, botones, tokens y regiones de estado; prioridad con texto, encabezados identificables y motivos con salto de línea seguro. Tests de nombres accesibles y controles con teclado; comprobación manual a 360 px y escritorio, tema claro/oscuro, texto largo y todos los estados de carga/error/vacío. CA8. Registrar qué pruebas manuales se realizaron; no presentar JSDOM como prueba visual.
- Verificar desde `frontend/`: `npm run lint`, `npm run build`, `npm test`. La generación de tipos usa `npm run generate:api` ya incorporado en build/test; no editar ni versionar tipos generados.
- Verificar desde la raíz: `./mvnw -B verify`, `git diff --check`, `git diff` y `git status`. No cambiar OpenAPI ni backend para hacer pasar pruebas.
- Commits pequeños previstos: `feat(frontend): show current incident department`, `feat(frontend): show incident priority history`, `feat(frontend): integrate staff detail history`. Agrupar documentación y tests con su cambio; abrir PR contra `develop` con plantilla, `Refs #205` y revisión del consumo de contratos por José. No hacer merge.
- [ ] Hecho

## Verificación final

- [ ] `./mvnw -B verify` en verde; registrar resumen real.
- [ ] Frontend lint, build y suite completa en verde; registrar resumen real.
- [ ] Cada criterio tiene tests y evidencia:

| Criterio | Evidencia prevista |
|---|---|
| CA1 | `IncidentDepartment.test.tsx`: activa, cerrada por sustitución, ninguna |
| CA2 | `IncidentDepartment.test.tsx`: inactivo, nombre fallido e ID conservado |
| CA3 | `IncidentPriorityHistory.test.tsx`: datos, orden y anterior nula |
| CA4 | `IncidentPriorityHistory.test.tsx`: cursor, deduplicación, fin y vacío |
| CA5 | Tests de ambos bloques y página: errores, reintentos, denegación y detalle conservado ante fallo de bloque |
| CA6 | `IncidentDetailPage.test.tsx`: roles, ciudadano y detalle denegado/no encontrado |
| CA7 | Tests de bloques y página: respuestas tardías, cambios de identidad y refresco tras acciones |
| CA8 | Tests de accesibilidad y comprobación visual/manual a 360 px y escritorio en ambos temas |

- [ ] Sin cambios de contrato: `docs/api/openapi.json` no se modifica.
- [ ] Sin cambios estructurales: no se necesitan ADR ni C4 nuevos.
- [ ] Revisión de alcance: solo detalle, tests, spec/plan y entrada de CHANGELOG; ningún módulo backend ni acción de otro responsable modificado.
- [ ] Spec a `implementada` únicamente tras verificar todos los criterios.

## ¿Qué haría fallar esto?

- Confundir una asignación histórica con la actual → test con última fila `endedAt` no nulo; no buscar otra fila ni inferir desde categoría.
- Exponer historial retenido tras una denegación → test de segunda página 403 y comprobación de ausencia de filas protegidas.
- Una respuesta tardía restaura datos de otro usuario/incidencia → tests con respuestas diferidas y cambio de identidad/revisión.
- Romper los consumidores existentes del detalle → suite completa del directorio y del frontend, sin modificar el hook común.

## Riesgos y notas

- Las API de lifecycle/identity se consumen tal como están. No cambia su autorización; las futuras restricciones de #192 seguirán siendo responsabilidad del servidor. Una incompatibilidad real de contrato detiene la implementación.
- Mostrar `Departamento {id}` ante fallo del catálogo es un estado explícito, no un nombre inventado ni un vacío válido. No conserva datos del historial tras denegación.
- La consulta de asignación está acotada a una fila; prioridad mantiene cursor y seis filas. Sin consultas por actor ni llamadas masivas.
- No se añade dependencia, endpoint, esquema, índice, caché ni almacenamiento de sesión. No se toca backend, urbancontext, frontend de otros bloques, kit k6 ni restauración de datos.
- El plan concreta nombres de componentes y comandos; aún no representa implementación ni pruebas ejecutadas.
