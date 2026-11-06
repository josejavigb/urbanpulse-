# Plan · 004 · Detalle de incidencia

Issue #137. Rama feature/frontend-incident-detail desde develop 2859cdd,
actualizada contra 586f8eb con #131 integrada.
La base P1 #126 está integrada. Spec y plan corresponden al encargo frontend
confirmado por el usuario; decisiones rutinarias delegadas, revisión al final.

1. Cliente tipado y colecciones por cursor en features/incidents/detail.
   Tests MSW: rutas/parámetros, errores, paginación y cancelación.
2. Datos, historial y comentarios con permisos del backend, formulario y errores
   por code. Tests de ruta con renderApp: ciudadano/personal/admin, 404 y reintento,
   historial Sistema, paginación, envío/validación/conflicto y cambio de incidencia.
3. Galería y subida propias: fetchBlob, object URLs y FormData, validación/cleanup.
   Tests MSW y spies de URLs: autenticación, fallo, cancelación, tamaño/tipo.
4. Contexto integrado mediante API común y tipos generales, conservando la entrada
   aislada existente. Ubicación Leaflet para otros roles sin llamar a RF24.
   Tests de operador/otros roles, pending, error/conflicto y cambio de sesión.
5. Sustituir solo la ruta asignada a P5, estilos propios con tokens comunes.
   Verificar móvil/escritorio; montar componentes P3 desde #131 integrada.
6. npm test, npm run lint, npm run build, npm run build:urban-context; suite backend
   completa según AGENTS; revisar límites de diff y abrir PR contra develop.

## Resultado inicial de los pasos 1–6 (063b590)

Implementados y verificados en esta rama. Suite frontend: 141 pruebas completas
(35 nuevas sobre 106 de base), 22 ficheros. Lint sin avisos, build principal y
build aislado P5 correctos. Backend intacto: 1323 pruebas, 0 fallos, 0 errores,
0 omitidas; BUILD SUCCESS. No se modifica el contrato ni se suben tipos generados.
El runner aislado test:urban-context también pasa sus 27 pruebas (incluidas en
las 141 generales); el test de sesión limpia su montaje en ambos runners.

| Criterio | Evidencia |
|---|---|
| Datos/permisos/errores/sesión | IncidentDetailPage.test.tsx; 404/403/401, id inválido, reintento y respuesta tardía |
| Historial y cursores | IncidentDetailPage.test.tsx; orden, cursor, creación y actor Sistema |
| Comentarios | IncidentDetailPage.test.tsx; vacío/éxito/422/409, borrador y cursor inválido |
| Archivos | IncidentAttachments.test.tsx; token, URL cleanup, vídeo, cancelación, FormData, límites y 413/409 |
| Contexto común | SessionUrbanContext.test.tsx y caso operador en IncidentDetailPage.test.tsx; selección, 409 sin reenvío y cambio de id |
| Móvil/diseño/flujo real | Chromium 360/1440 con JWT, API/BD reales; capturas y uso-local.md |

Regresión encontrada en navegador: prioridad nula legítima antes de asignarla.
El test falló antes del arreglo y pasa con el texto "Sin prioridad asignada",
sin tocar PriorityBadge compartido. Solo se adaptó el caso de detalle del test
de navegación, que aún esperaba el antiguo placeholder. No se desactivó ningún test.

Ese primer corte dejó pendiente #131. Su integración vigente se documenta abajo.

No se modifican app/access.ts, sesión, API base, UI común, código backend ni
tipos generados. Solo la línea/import del detalle en routes.tsx y el caso de su
ruta en navigation.test.tsx (antes esperaba el placeholder), changelog propio,
componentes del detalle y urbancontext propios, y esta spec/plan. P3 se consume
desde develop; no se usa una rama mixta ni se hace merge de PR.

## Revisión de José del 31/10

- Regresiones antes del arreglo: etiqueta de reasignación, estado local y
  confirmación de renderActions al recargar, identificación del reportante.
- Recarga conserva el panel y cambia key solo en historial/comentarios/adjuntos.
  Verificar también conservación ante 500 y retirada de datos ante 403/404.
- Identificación del reportante propia de P5 sin cambiar lib/actor.ts: reporterId
  no revela un rol (el personal también puede crear incidencias).
- Actualizar con develop, conservar ambas entradas de CHANGELOG, ejecutar suites
  y publicar actualización en la misma PR #138 para una nueva revisión.
- Base actualizada: develop b1818b3 (#134). Solo conflicto en CHANGELOG, resuelto
  conservando exactamente sus entradas y la propia. Ningún cambio en código de
  otros responsables, helpers compartidos ni API.
- Regresiones antes del arreglo: 3 casos fallidos. Después: 27 pruebas focalizadas
  correctas y suite general de **147 pruebas**, con 27 del runner aislado también
  en verde. Lint/builds completos correctos; ver resultado backend de esta base.

## Integración final con P3

- #131 llegó a develop durante esta revisión; actualizada la rama con 586f8eb.
  Conflicto solo en CHANGELOG; conservadas las entradas de ambos lados.
- IncidentActions monta los componentes originales de P3; mantiene ReopenAction
  tras una reapertura exitosa y no lo muestra de nuevo como acción inválida.
- Se consume messageForError compartido; no se modifica ningún helper de la base.
- IncidentActions.test.tsx verifica validación OPERATOR, resolución TECHNICIAN,
  reapertura del ciudadano, persistencia de confirmaciones/recargas y exclusión ADMIN.
- 42 pruebas focalizadas del detalle/adjuntos/integración P3 correctas.
- El código/backend/tests Java/pom son idénticos a la base previamente verificada:
  1323 pruebas, sin fallos/errores/omitidas. No se regenera ni cambia el contrato.
- Esta entrega pasa a Closes #137: no quedan montajes de P3 diferidos en esa Issue.
- Suite frontend ampliada: **247 pruebas**, 28 ficheros (46 propias nuevas sobre
  las 201 de la base P3). Runner aislado: 27 pruebas; lint y builds correctos.
- Chromium con JWT/API/BD reales: operador valida y asigna, técnico empieza y
  resuelve, ciudadano reabre y actualiza conservando confirmación e historial.
  360/390/1440 px, sin errores JS ni overflow; fotos/comentarios persistidos y
  asociación contextual auditada. Capturas actualizadas, fixtures sintéticas y
  teselas deliberadamente abortadas, sin certificar verificaciones externas.

## Revisión de Fernando y actualización posterior

- Permiso de aportar conforme a incidents/008: dueño con cualquier rol, o personal
  OPERATOR/TECHNICIAN; CLOSED/REJECTED no admiten aportaciones. Regresión del dueño
  ADMIN roja antes del arreglo y verde después; seis casos de roles/estados probados.
- Se conserva features/incidents/detail/, useCursorList y la carga de categorías
  en sus ubicaciones para la reutilización anunciada por P2.
- Base actualizada a develop a14f0dc: conflictos en CHANGELOG y los imports de rutas.
  Conservadas todas las entradas de develop más la propia, y ambas pantallas,
  IncidentDetailPage y NotificationsPage. No se modifica código de otros bloques.
- Descripción de #138 ajustada a .github/pull_request_template.md, con la evidencia
  final y el checklist del repositorio; pendiente la nueva aprobación del equipo.
- Suite frontend actualizada: 280 pruebas, 32 ficheros; runner aislado P5, 27;
  script de datos de demo, 38. Lint y builds principal/aislado correctos.
- Suite backend de la base actual: **1355 pruebas, 0 fallos, 0 errores, 0 omitidas;
  BUILD SUCCESS**. Diff sin cambios propios de backend, API ni componentes ajenos.

## Presentación del criterio 6 · issue #160

Continuación autorizada el 2026-11-05 por el usuario: mejoras visuales conforme a la guía existente, sin funciones nuevas y sin merge. Independiente de #159; rama desde develop a1b3f0b.

1. Lista temporal accesible: `IncidentHistory.tsx` y su prueba de orden/cursor en `IncidentDetailPage.test.tsx`. Añadir nombre accesible y rol de lista para conservar la semántica al retirar la numeración visual. Primero comprobar la prueba en rojo; después conservar todos los elementos y aserciones de paginación/orden.
   - Verificar: `npx vitest run src/features/incidents/detail/IncidentDetailPage.test.tsx`.
2. Presentación en `incident-detail.css`: puntos/conectores de la maqueta, separación de motivos y metadatos, galería enmarcada y comentarios con espaciado uniforme, con tokens existentes. Sin tocar componentes ni estilos P1–P4, permisos o lógica.
   - Verificar: navegador a 360/390/1024/1440px, nombres/orden de la lista, marcadores visibles, ausencia de desbordamiento, evidencias y formularios utilizables; capturas con datos sintéticos explícitos.
3. Suite frontend completa, lint, build, build aislado P5 y changelog propio. Comparar el diff con la base; el backend/contrato sin cambios ya tienen 1409 tests correctos sobre exactamente a1b3f0b en la aceptación previa y en #159. No presentar ese resultado como una ejecución nueva de esta rama ni repetir infraestructura sin cambios que lo justifiquen.
   - Verificar: `npm run lint && npm run build && npm test && npm run build:urban-context`; aceptación real de detalle/acciones y de lista/cursores.
   - Entrega por PR separada contra develop, sin merge automático. Si ambos changelog coinciden tras integrar #159, conservar ambas entradas al actualizar la base.

Estado: implementado y verificado. La nueva comprobación de lista accesible falló antes del cambio y las 33 pruebas del detalle pasan después. Lint, build principal y build aislado P5 correctos; suite completa de esta base: 374 tests, 39 ficheros, todos correctos. #159 no está integrada en esta rama: sus ocho tests adicionales pertenecen a la entrega compartida, no se han eliminado pruebas.

Chromium con API real verifica alta con foto, lista/detalle, comentarios/adjuntos, selección auditada, acciones de P3 y ADMIN dueño. Aceptación visual: cuatro roles por 360/390/1024/1440px, lista OL accesible, puntos/conectores, mismo orden de elementos al redimensionar, fotos cargadas, sin desbordamiento ni errores JavaScript. Evidencia externa al repositorio: `/workspace/artifacts/frontend160/`, scripts `frontend160-browser.py` y `frontend160-visual-browser.py`.

El backend y OpenAPI permanecen idénticos a a1b3f0b, verificado por diff; los 1409 tests correctos documentados corresponden a la aceptación de esa base y a #159, no a una ejecución backend nueva de esta entrega de estilos. La PR ejecutará además el CI general. Validaciones municipales y teselas externas siguen pendientes; los polígonos/fotos de aceptación son sintéticos.
