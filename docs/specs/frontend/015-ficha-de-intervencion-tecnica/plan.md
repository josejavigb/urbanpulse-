# Plan · 015 · Ficha de intervención técnica

Spec: [spec.md](spec.md). Spec y plan aprobados por Juanjo el 2026-12-03 en la conversación de trabajo. Refs #231: entrega parcial del editor en el detalle, no cierre automático del issue.

## Pasos

### Verificación de integración con #192/#346

- `search/TechnicianIncidentJourneyIntegrationTest`: PostgreSQL, login/JWT, asignaciones y almacenamiento reales, sin mocks de seguridad.
- Comprobar dos ámbitos antes de `limit/truncated`, designación individual/equipo, quién inició el trabajo, reasignación y pérdida de pertenencias reutilizando el mismo token.
- Verificar detalle, comentarios, adjuntos, descarga e historiales por URL directa; 404 fuera de ámbito y 403 sin permiso de aportar, sin filas ni ficheros nuevos.
- Ejecutar el test específico y `./mvnw -B verify`. #346 ya está integrada; la cobertura se verifica sobre develop y el cierre de #205/#231 se vincula a esta entrega.

### 0. Confirmar la base de integración

- La rama sale de `develop 829582c`; no incorporar por cuenta propia la rama de #275 ni modificarla para esta funcionalidad.
- Antes de implementar, comprobar que #275 esté integrada en `develop` y actualizar esta rama. Reutilizar sus tipos/cliente de asignaciones, su control de refresco y sus listas. #275 ya tiene CI verde y aprobación de Fernando, pero el merge necesita autorización explícita y no forma parte de este plan.
- Si llegan cambios de #192/#198, revisar los contratos reales antes de continuar; no simular su seguridad en producción.
- Juanjo autorizó expresamente el merge tras comprobar la aprobación y todos los checks verdes: #275 integrada en `develop f38c957`; rama actualizada por fast-forward antes de implementar. No se ha fusionado ninguna otra PR como parte de esta entrega.
- Ficheros: ninguno funcional en este paso. Test: comprobar base, árbol limpio, spec/plan de #275 y contratos de asignación/resolución presentes.
- Verificar: `git fetch origin develop:refs/remotes/origin/develop`, `git log`, `git status`, lectura del contrato generado. No hace falta ejecutar suites para esta comprobación documental.
- [x] Hecho: base `f38c957`, aprobación y contratos comprobados antes de implementar.

### 1. Confirmar la asignación del técnico

- Ficheros nuevos en `frontend/src/features/incidents/detail/`: `useTechnicianAssignment.ts` y `useTechnicianAssignment.test.ts`.
- Usar `detailApi.assignments` y el DTO generado que aporta #275: última fila con `pageSize=1`, `endedAt` nulo y `technicianId` igual al usuario. No inferir aceptación desde categoría, estado o autor, ni recorrer el historial completo.
- Consultar solo para TECHNICIAN/IN_PROGRESS después del detalle validado. La elegibilidad depende también de la incidencia, identidad y revisión actuales: al comenzar un refresco se deshabilita sin esperar a una respuesta antigua. Cancelar/descartar consultas anteriores.
- Mantener carga, asignación no propia, error y reintento diferenciados. 401 usa la sesión común; 403/404 retiran autorización visual. No modificar la consulta del departamento de #275 ni introducir caché/refactor transversal para compartirla.
- Tests MSW: propietario, otro técnico, sin asignación, fila terminada, técnico nulo, fallo/reintento, roles ajenos, detalle pendiente/denegado y respuesta tardía tras cambio de usuario/incidencia/revisión. CA1 y CA8.
- Verificar desde `frontend/`: `npm test -- src/features/incidents/detail/useTechnicianAssignment.test.ts`.
- [x] Hecho: 11 casos en verde.

### 2. Estado local y guardado secuencial de la visita

- Ficheros nuevos: `useInterventionDraft.ts` y `useInterventionDraft.test.ts`, en el directorio del detalle. Consumir `detailApi.comment`, `detailApi.upload` y `ALLOWED_ATTACHMENT_TYPES` existentes, sin añadir endpoints ni dependencias.
- Estado local por incidencia/usuario: texto, archivo, envío en curso, confirmaciones, error parcial/ambiguo. Texto de hasta 2000 caracteres; archivo no vacío JPEG/PNG/MP4 hasta 20 MB; al menos uno obligatorio. El mismo guardado no se inicia dos veces.
- Enviar comentario y esperar confirmación antes del archivo; omitir cada operación vacía. Tras confirmar comentario, conservar su resultado como guardado y bloquear su reenvío en ese ciclo, aunque falle/cambie el archivo. Limpiar únicamente campos confirmados; una nueva visita empieza tras completar o descartar expresamente el resto de la anterior.
- Un fallo de comentario no dispara subida; uno de archivo conserva ese archivo y el éxito parcial. Un resultado desconocido por transporte no se reenvía automáticamente: mostrar advertencia y ofrecer consultar las listas antes de que el usuario decida repetir. No deducir éxito comparando textos iguales ni inventar idempotencia.
- Comprobar que componente/sesión/incidencia siguen vigentes después de cada `await` y antes de iniciar el siguiente POST. Si cambian mientras se confirma el comentario, no subir después el archivo con la nueva sesión. Cancelar una consulta no equivale a revertir una escritura ya recibida por el servidor.
- Tests MSW: texto/archivo/ambos, límites y MIME, doble envío, orden, fallo inicial, fallo parcial y reintento sin repetir comentario, respuesta perdida sin reintento automático, respuesta tardía y cambio de sesión entre los dos POST. Comprobar que guardar no llama a `:resolve` ni a otras transiciones. CA2–CA5 y CA8.
- Verificar desde `frontend/`: `npm test -- src/features/incidents/detail/useInterventionDraft.test.ts`.
- [x] Hecho: 17 casos en verde; los cambios de identidad/permisos durante la secuencia no disparan el siguiente POST.

### 3. Editor y resolución separada

- Ficheros nuevos: `IncidentIntervention.tsx`, `IncidentResolutionForm.tsx` y `IncidentIntervention.test.tsx` en el directorio del detalle; estilos limitados a `incident-detail.css`.
- Reutilizar Card, Button, TextField, Alert, tokens y mensajes comunes. Editor visible según maqueta y etiquetas claras para guardado completo, parcial o incierto. Listas y descargas siguen usando sus componentes vigentes.
- «Registrar resolución» es una acción independiente. Con texto/archivo pendiente, no envía y permite volver al editor o descartar expresamente; no borra automáticamente. Con borrador limpio, nota obligatoria hasta 2000 caracteres y confirmación del servidor.
- Usar el cliente público `runAction(id, 'resolve', reason)` de lifecycle sin modificar P3. La nota vive en el estado del nuevo contenedor para conservarla al cancelar; no modificar `ReasonForm` de José para añadir un contrato controlado. El nuevo formulario solo gestiona presentación/validación del contrato existente.
- Tras éxito, conservar la confirmación, mostrar el estado recibido y pedir refresco; ante 403/409/422 conservar nota y mostrar el error correspondiente, sin transición optimista. El técnico ajeno no obtiene un control nuevo de resolución.
- Tests Testing Library/MSW: etiquetas, validación, éxito parcial, solo operación pendiente, bloqueo de resolución con borrador, descarte explícito, cancelar conservando nota/archivo, payload de resolución, errores y confirmación tras éxito. CA2–CA7 y CA9.
- Verificar desde `frontend/`: `npm test -- src/features/incidents/detail/IncidentIntervention.test.tsx`.
- [x] Hecho: 12 casos de editor y resolución; incluye resolución concurrente y nuevo trabajo en curso sin observar los estados intermedios. Tras 409 y refresco a `RESOLVED`, la nota sigue visible, sin permitir envíos ni mostrar éxito propio.

### 4. Integración en el detalle sin perder borradores

- Ficheros: `IncidentDetailPage.tsx`, `IncidentInterventionPage.test.tsx` e `IncidentActions.test.tsx`; los componentes anteriores y CSS si hace falta. La integración nueva se prueba en un archivo dedicado, conservando `IncidentDetailPage.test.tsx` y las fixtures comunes sin cambios. No modificar `IncidentActions.tsx` ni el panel interno de lifecycle: la selección del montaje se hace en la página propia de P5.
- Para TECHNICIAN/IN_PROGRESS, sustituir el montaje genérico de resolver por la ficha nueva. Solo con asignación activa propia confirmada, sustituir también los formularios separados de comentarios/adjuntos por el editor; las listas siguen presentes. Los técnicos no asignados conservan las aportaciones genéricas de `incidents/008`; no pueden usar las acciones nuevas de intervención/resolución. Evitar dos editores habilitados para el técnico asignado. Los demás roles/estados conservan su montaje vigente.
- Mantener el contenedor de intervención estable por incidencia/usuario, sin key por revisión. Se oculta/deshabilita su editor según estado/elegibilidad, pero conserva borrador ante un refresco o fallo temporal y la confirmación al pasar a RESOLVED. Desmontar al perder acceso al detalle o cambiar identidad/incidencia.
- Separar revisión del detalle y actualización de listas para no destruir el estado local al guardar. Reutilizar el flujo de refresco validado de #275; nunca consultar asignación mientras el detalle esté pendiente o denegado.
- Adaptar las fixtures del caso técnico de `IncidentActions.test.tsx` para representar una asignación aceptada por ese usuario y el nombre aprobado «Registrar resolución». Conservar las aserciones de token, cuerpo, transición y confirmación: no desactivar ni debilitar regresiones.
- Tests de página: guardado parcial → refresco → reintento solo del archivo; detalle 500 conserva borrador pero no permite enviar; 403/404 lo retira; sesión/ID distintos no lo heredan; respuesta tardía no habilita acciones; resolución conserva confirmación. Regresiones de propietario ciudadano, otros roles, adjuntos, contexto, departamento y prioridad. CA1 y CA3–CA9.
- Verificar desde `frontend/`: `npm test -- src/features/incidents/detail` y después `npm run lint`, `npm run build`, `npm test`.
- [x] Hecho: 133 tests del detalle y 549 del frontend completos en verde; lint/build correctos. Se mantienen payload, token, transición y confirmación de las regresiones existentes.

### 5. Comprobación real, documentación y PR

- Ficheros: spec/plan presentes, `CHANGELOG.md` con entrada acotada al editor y `docs/specs/frontend/deuda-tecnica.md` (D-F1 resuelta y D-F4 explícita); evidencias/capturas bajo este directorio si se generan. No cambiar docs ni contratos de otros bloques.
- Verificar con PostgreSQL 16 y backend reales en una base aislada: crear/asignar/empezar trabajo por API, guardar «Falta una pieza» y PNG desde UI sin cambiar estado, comprobar persistencia y resolver solo con el técnico propietario. Repetir móvil/escritorio y ambos temas, controles por teclado y textos largos.
- Probar en MSW los fallos parciales y el resultado de escritura desconocido sin provocar errores artificiales en backend. La prueba real no acredita por sí sola el ámbito futuro #192 ni completa el acceso desde «Mis trabajos».
- Ejecutar `./mvnw -B verify`; registrar resumen real junto con lint/build/suite frontend y matriz de criterios. Generar tipos mediante npm; OpenAPI backend no cambia y no se edita a mano. Revisar `git diff --check`, `git diff`, `git status` y base actualizada.
- Commits pequeños previstos: `feat(frontend): model technician intervention drafts`, `feat(frontend): add technician intervention editor`, `feat(frontend): integrate technician work detail`. Documentación y tests junto a su cambio.
- Abrir PR con la plantilla contra `develop`, `Refs #231`, alcance parcial explícito y revisión de José/Fernando. No cerrar #231 ni hacer merge automáticamente.
- [x] Hecho: comprobación real, suites completas sobre `develop a46d601`, documentación y commits preparados; publicación con plantilla, sin merge automático.

## Verificación final

- [x] Actualización del 2026-12-07 sobre `develop 46eb12b`: incorpora #185 y #286 sin conflictos de código. Aplicada la observación de Nacho en #309 (lista continua en Fixed) y eliminada la duplicación exacta de frontend/014 tras #285, conservando una entrada. Sin cambios funcionales propios adicionales ni modificaciones manuales de P3.
- [x] Verificación tras actualizar: **1730 tests backend, cero fallos/errores/omitidos; BUILD SUCCESS**, incluidos OpenAPI y modularidad; **604 tests frontend en 56 archivos**, lint/build correctos; **97 tests de scripts**, cero fallos. Tipos regenerados mediante npm; contrato sin editar manualmente. `git diff --check` correcto. Los avisos previos de lint en identity y tamaño de bundle se mantienen.
- [x] Dependencias contrastadas: #184 está cerrada tras integrar #185 y #225 cerrada tras #286. La política de lectura #192/#293 y el tablero #204 siguen pendientes. #312 publica observabilidad y un smoke, no el kit #237; no se ejecutan mediciones finales ni se implementan cambios de #313 aún sin integrar.

- [x] Integración #309 sobre `984cf93`: `./mvnw -B verify` con **1689 tests, cero fallos/errores/omitidos; BUILD SUCCESS**. Frontend: **591 tests en 56 archivos**, lint/build correctos. Actualización real de BD y fallo/recuperación del almacén también comprobados. Tipos regenerados por los scripts npm existentes; avisos de lint ajenos y tamaño del bundle documentados, sin errores.
- [x] Matriz criterio → evidencia:

| Criterio | Tests previstos |
|---|---|
| CA1 | `useTechnicianAssignment.test.ts` y `IncidentInterventionPage.test.tsx`: acceso/asignación y montaje |
| CA2 | `useInterventionDraft.test.ts` y `IncidentIntervention.test.tsx`: entradas, límites, MIME y doble envío |
| CA3 | Hook y página: campos confirmados, listas y ausencia de transición al guardar |
| CA4 | Hook y página: fallo parcial, archivo conservado y comentario enviado una sola vez |
| CA5 | Hook/editor: resultado desconocido, aviso y ausencia de reintento automático |
| CA6 | Editor/página: bloqueo, descarte, cancelación y borrador aislado por identidad |
| CA7 | Editor/página y regresiones de acciones: payload, 403/409/422, estado/confirmación tras éxito, reapertura y nuevo inicio sin salir del detalle |
| CA8 | Hook/página: refresco, permisos perdidos, respuesta tardía y sesión cambiada entre POST |
| CA9 | Tests accesibles y comprobación visual real a 320/390/768/1366 px, ambos temas y teclado |

- [x] Contrato, C4 y esquema sin cambios; no requiere ADR nuevo ni migración.
- [x] Solo archivos declarados del detalle, sus tests y documentación; ninguna modificación interna de otros bloques.
- [x] Spec a `implementada` tras verificar los criterios; revisión y CI de PR no se sustituyen por ello.

## ¿Qué haría fallar esto?

- Reenviar comentario confirmado al fallar la foto → test de reintento con contador de POST por operación.
- Subir un archivo con otra sesión tras una respuesta tardía → test que cambia usuario entre los POST y exige cero subidas del ciclo anterior.
- Perder borrador por key de revisión o cambio de panel → tests de refresco/fallo temporal y cancelación de resolución.
- Afirmar atomicidad o agrupar mensajes/fotos sin vínculo de servidor → revisión de payloads, textos y listas; no se crea un identificador de intervención.
- Confundir una asignación antigua con permiso vigente → tests de elegibilidad vinculada a detalle/usuario/revisión y 403 real del backend para otro técnico al resolver.

## Riesgos y notas

- La infraestructura actual no ofrece idempotencia de POST ni transacción comentario/adjunto: la UI conserva confirmaciones y hace explícito el resultado incierto. No promete evitar duplicados después de un reenvío manual de una respuesta perdida.
- La dependencia inicial de #275 quedó satisfecha antes de implementar mediante el merge autorizado por Juanjo. #192/#204 y #198 siguen bajo sus responsables y no se implementan aquí.
- No se añade runner, librería, caché global, API, almacenamiento persistente del borrador ni tecnología nueva. No se preparan experimentos ni se hacen mediciones finales.
- Los pasos se marcan completados únicamente con sus comprobaciones; las verificaciones globales se registran con la base concreta usada.

## Evidencia durante la implementación

### Integración real de #291 · 2026-12-06 · Refs #231

- Corrección de CA4/CA5 al consumir el error nuevo de `incidents/013`, ya integrado en `develop ba86fae`. No se añade contrato, proveedor ni tecnología; se utiliza el 503 y código publicados por P2. Rama nueva `fix/frontend-attachment-storage-errors` desde esa base, sin continuar en la rama fusionada de #279.
- Ficheros productivos: `detailApi.ts` (mensaje por código) y `useInterventionDraft.ts` (distinguir rechazo de subida confirmado frente a resultado incierto). Sin reintento automático, el comentario confirmado y el archivo pendiente conservan su tratamiento anterior.
- Tests primero: dos regresiones fallaron antes del arreglo; otras tres confirmaron el comportamiento conservador. `useInterventionDraft.test.ts` cubre 503/código conocidos de la subida, otro código 503, estado 500 y código del almacén recibido en comentarios. `IncidentIntervention.test.tsx` comprueba el mensaje, archivo conservado y reintento manual solo del archivo, sin duplicar comentario.
- Verificación específica: **34 tests en dos archivos, todos en verde**. Comandos: `npm test -- src/features/incidents/detail/useInterventionDraft.test.ts src/features/incidents/detail/IncidentIntervention.test.tsx`; después lint, build, suite frontend y `./mvnw -B verify` antes de declarar la PR preparada.
- Documentación: spec/plan, entrada de changelog y aclaración de D-F4. No se modifican backend, migraciones, OpenAPI ni código de otros responsables. El adaptador externo real y la incertidumbre por respuesta perdida siguen fuera de esta corrección.
- Primera verificación completa sobre `ba86fae` (#291): **591 tests frontend en 56 archivos**, lint/build correctos; **1675 tests backend, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**.
- Mientras se verificaba, #292 se integró en `develop 984cf93`. Rama actualizada; se restauran únicamente las entradas de changelog ya integradas de #205/#231 que ese merge había eliminado. No se alteran entradas ajenas ni migraciones.
- **Rectificación del diagnóstico de actualización:** la prueba temporal con Flyway directo no cargaba `spring.flyway.out-of-order: true`, configurado en la aplicación desde `d145d49`. Su fallo `Detected resolved migration not applied to database: 202612051800` no reproducía la configuración efectiva de UrbanPulse y no acreditaba un bloqueo de P2. Se retira esa conclusión, también en #309/#231. La configuración y las migraciones de P2 no se modifican.
- Actualización real y suite backend final completadas: se retira el motivo anterior de borrador y #309 queda preparada para revisión humana, sin merge automático. Las cifras de #279 de abajo se conservan como histórico.
- Actualización y recuperación reales completadas: aplicación `ba86fae` → código `561d777` sobre la misma BD/archivos, con configuración Flyway existente; UUID aplicado después de almacenamiento y datos anteriores conservados. Subida 503 real por fallo temporal del directorio, recuperación manual con un solo comentario y un solo archivo nuevo. Cuatro variantes visuales sin desbordamiento ni errores JS. [Informe y capturas](verificacion-almacen-real.md). No se mantiene el diagnóstico anterior de bloqueo.
- Verificación final del código sobre `984cf93`: **1689 tests backend, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**. Se conserva la ejecución de **591 tests frontend en 56 archivos**, lint y build del mismo código; después solo se corrigen documentos y se añaden evidencias. Capturas/resultados y enlaces comprobados, recursos aislados retirados, `git diff --check` correcto. Ningún cambio en configuración de Flyway ni migraciones.

### Compatibilidad con #299 y revisión consumidora de #304 · 2026-12-05

- Rama actualizada sin conflictos con `develop 52510a8` (#299). Solo cambia la configuración compartida de tests frontend; código, contrato y pruebas backend son idénticos a `602ef34`, cuya suite completa de 1635 tests ya pasó en esta revisión.
- Lectura del cliente de #304 desde el contrato RF08: ruta y tipos generados, bbox, filtros admitidos, límite 500, petición en `moveend`, cancelación de consultas anteriores y aviso de truncado. No se modifica la pantalla ni se afirma una nueva prueba real de teselas o una ejecución integrada de ambas ramas.
- La PR #304 propone `D-F3` para filtros ausentes del mapa. La deuda propia de visita/respuesta perdida se renombra de `D-F3` a `D-F4`, con sus referencias, para mantener IDs únicos al integrar ambas entregas. No cambia la decisión ni se edita el trabajo de Javi.
- Comprobación tras #299: **586 tests en 56 archivos, lint y build correctos**. `git diff --quiet 602ef34 HEAD -- src pom.xml mvnw .mvn docs/api/openapi.json` confirma que backend y contrato no han cambiado; no se repite Maven por un ajuste exclusivo de configuración frontend/documentación. Referencias de deuda revisadas y `git diff --check` correcto.

### Revisión de José y Fernando · 2026-12-05

- `develop` actualizado a `602ef34`: #280 (departamentos de técnicos), #278 (DD) y demás cambios integrados. Actualización sin conflictos; no se ha hecho merge de #279 a `develop`.
- La observación de ambos revisores restaura el contrato vigente de `incidents/008`, no adopta la política futura de #293. Dos regresiones de página fallaron primero: el técnico no asignado no encontraba los formularios; lo mismo sucedía al fallar la consulta de asignación.
- `DetailContent` ejecuta la consulta acotada de asignación una vez y comparte el resultado con `IncidentIntervention`. El editor conserva su estado local; los formularios genéricos solo se sustituyen con asignación propia confirmada. No se duplica la consulta del editor ni se reestructura la consulta independiente de departamento. Un detalle pendiente/denegado o con fallo temporal no habilita envíos alternativos.
- Tests: técnico no asignado envía un comentario y un PNG sin resolver; fallo de asignación mantiene las aportaciones anteriores pero no habilita la intervención; el caso del asignado sigue exigiendo que no haya formularios duplicados. Se refuerza la regresión del detalle 500 para impedir formularios alternativos. El test de componente recibe el resultado del hook mediante un arnés, conservando todas las aserciones anteriores.
- El formulario de resolución de P3 no se cambia: José coordinará su reutilización en otra entrega, como indicó en la revisión. Sin cambios de contrato, nuevas dependencias, esquema ni código interno de otros módulos.
- Verificación final sobre `602ef34`: **586 tests frontend en 56 archivos**, lint y build correctos; **1635 tests backend, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**. Se ejecutaron las suites completas de forma secuencial. `git diff --check` correcto; el diff frente a `develop` solo incluye detalle y documentación propia. Los resultados del 3 y 4 de diciembre de abajo son históricos.

### Revisión de Fernando · 2026-12-04

- [Observación de #279](https://github.com/josejavigb/urbanpulse-/pull/279#pullrequestreview-6192767669): la bandera permanente de éxito impedía volver a intervenir tras resolver → reabrir → reasignar → empezar.
- Primero se reprodujo el fallo en `IncidentInterventionPage.test.tsx`: al volver a `IN_PROGRESS` seguía visible la confirmación y faltaba el editor. La corrección guarda el `updatedAt` previo y el confirmado por `:resolve`; conserva el éxito mientras llega el refresco y en esa versión resuelta, pero deja de bloquear versiones posteriores.
- Se conserva el montaje y el estado del borrador; no se añade una key por revisión, no se cambian contratos ni módulos ajenos. El recorrido de página comprueba un nuevo guardado y su borrador tras refrescar. Una segunda regresión de componente cubre saltar directamente al nuevo `IN_PROGRESS`, sin observar reapertura/asignación, y que otro refresco no reactive el aviso antiguo.
- Las pruebas de esta revisión son MSW/Testing Library, no una nueva ejecución concurrente con servicios reales. Los resultados del 3 de diciembre de abajo se conservan como evidencia histórica.
- Verificación backend repetida el 4 de diciembre sobre `develop a46d601`: `./mvnw -B verify`, **1583 tests, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**.
- La primera suite frontend en paralelo con Maven terminó con 559 tests aprobados y un fallo de espera de `InboxPage.test.tsx:67` (bandeja, archivo ajeno sin modificar). La repetición sin concurrencia pasó ese test. Al ampliar el nuevo test para pulsar «Empezar», se corrigieron sus rutas MSW con expresiones exactas: `:start` y `:resolve` no deben interpretarse como parámetros intercambiables.
- Verificación definitiva sin Maven en paralelo: **560 tests en 55 archivos, todos en verde**, lint y build correctos. No se modificaron aserciones, timeouts ni código de la bandeja. Los dos tests nuevos comprueban la observación de Fernando; no hay desviación funcional respecto al plan.

- Asignación y borrador: 28 casos en verde. Editor/resolución: 10 casos. Integración nueva: seis casos; detalle completo: 133 tests.
- Suite frontend completa: `Test Files 54 passed (54)`, `Tests 549 passed (549)`. Lint/build correctos, con dos avisos previos de lint en identity y el aviso previo de tamaño del bundle.
- Producción con PostgreSQL/backend reales: 32 combinaciones visuales, visita con comentario/PNG sin cambiar estado, refresco del borrador y resolución por propietario comprobados. [Protocolo, capturas y límites](verificacion-real.md).
- Ajustes internos respecto al listado inicial: archivo separado `IncidentInterventionPage.test.tsx` para mantener intactas las regresiones originales; corrección CSS propia de un desbordamiento a 320 px detectado en la comprobación real. Sin cambios de contrato ni de módulos ajenos.
- Verificación final frontend sobre `a46d601`: **558 tests en 55 archivos**, lint/build correctos. Incluye la nota conservada tras resolución concurrente; los ejemplos de errores usan los códigos reales de ProblemDetail. Los 549 tests de la primera pasada corresponden a la base inicial, no sustituyen esta repetición final.
- Sobre la base inicial `f38c957`, `./mvnw -B verify`: **1566 tests, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**. Tras integrar `develop a46d601` (#276), la combinación final vuelve a pasar: **1583 tests, 0 fallos, 0 errores, 0 omitidos; BUILD SUCCESS**. El único conflicto fue en `CHANGELOG.md`; se conservaron las entradas de las tres entregas.
