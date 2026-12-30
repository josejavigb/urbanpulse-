# Plan · 029 · Avisar a todos los reportantes

Spec: [spec.md](spec.md) · Issue: [#385](https://github.com/josejavigb/urbanpulse-/issues/385)

## Contexto

Una sola PR, con `Closes #385`. No hay migración, contrato nuevo ni cambios en la web. Tiene que estar en `develop` antes que `:merge`.

Los pasos 1 a 3 son el acceso y los pasos 4 a 6, los avisos. El paso 1 toca `incidents` y lo revisa @fernan92005.

## Pasos

Cada paso deja el proyecto compilando y sus tests en verde. En los pasos 1 a 3, el test nuevo se escribe primero y tiene que fallar.

### 1. La fachada de `incidents`

- `currentIncidentIdOf`: para el ciudadano, una consulta que devuelve solo el `incidentId` de su reporte. Así no usa el reporte que ya está en memoria. El 404 no cambia. El log anota también el intento sobre un id que no existe.
- `IncidentReport` gana `title`, y `reportsOf` lo rellena.
- **Ficheros:** `IncidentService`, `ReportRepository`, `IncidentReport` y el criterio 17 de la spec 018, con una nota fechada.
- **Se comprueba:** en una misma transacción, resolver, separar desde otra y volver a resolver da la incidencia nueva. Lo mismo al unir. `reportsOf` da a cada uno su título.
- **Verificar:**

```bash
./mvnw -q -Dtest='IncidentServiceTest,IncidentMergeIntegrationTest,IncidentSplitIntegrationTest,CitizenReportAccessIntegrationTest' test
```

- [x] Hecho

### 2. Confirmar, reabrir y pedir información

- Un método privado en `StatusChangeService` resuelve, bloquea y vuelve a resolver. Si el id cambia, lanza `IncidentLockedException` con el id de la petición. Lo usan las tres acciones, después de comprobar el rol.
- `confirm` y `reopen` devuelven `findForCurrentUser(id)` después del cambio.
- El resto de acciones no se toca: son del personal y ya dan error en una absorbida.
- **Ficheros:** `StatusChangeService`.
- **Se comprueba:** criterios 1, 3, 5 y 6. En los de concurrencia, una transacción retiene la fila y la otra espera.
- **Verificar:**

```bash
./mvnw -q -Dtest='StatusChangeServiceTest,StatusChangeIntegrationTest,LinkedReportersIntegrationTest,LinkedReportersConcurrencyIntegrationTest' test
```

- [x] Hecho

### 3. Historiales y acciones disponibles

- `StatusHistoryService`, `PriorityService.history`, `AssignmentService.history` y `ActionRules.availableTo` buscan con el id que da `currentIncidentIdOf`.
- `ActorLookup` deja de recibir el reportante: un actor `CITIZEN` es `REPORTER`. Se mira el rol antes que el nombre, para no pedir nunca el de un ciudadano.
- En el historial de estados, el `incidentId` es el de la petición, y el ciudadano no recibe el motivo de un cambio `REPORTER`.
- **Ficheros:** los cuatro servicios y `ActorLookup`.
- **Se comprueba:** criterios 2, 3, 4, 16, 17 y 18. Los tests que simulan `findForCurrentUser` pasan a simular `currentIncidentIdOf`, con las mismas comprobaciones de 403, 404 y de no leer nada antes.
- **Verificar:**

```bash
./mvnw -q -Dtest='StatusHistoryServiceTest,PriorityServiceTest,AssignmentServiceTest,ActionRulesTest,HistoryByRoleIntegrationTest' test
./mvnw -q -Dtest='AssignmentAndPriorityByRoleIntegrationTest,AvailableActionsIntegrationTest,TechnicianHistoryScopeIntegrationTest,LinkedReportersIntegrationTest' test
```

- [x] Hecho

### 4. Avisos de estado, de petición de información y de respuesta

- `NotificationListener` recorre `reportsOf`, salta a quien hizo el cambio y crea un aviso por reporte, con su id y su título. Como van por id, la clave única deja a cada persona el de su reporte de menor id.
- En `CommentAdded`, responde un ciudadano si `UserDirectory.roleOf` dice `CITIZEN`. La lectura con bloqueo se mantiene.
- **Ficheros:** `NotificationListener`.
- **Se comprueba:** criterios 7, 8, 9, 11, 12 y 13.
- **Verificar:**

```bash
./mvnw -q -Dtest='NotificationListenerTest,NotificationListenerIntegrationTest,NotificationIntegrationTest,EmailNotificationIntegrationTest,LinkedReportersIntegrationTest' test
```

- [x] Hecho

### 5. Aviso previo al cierre automático

- `AutoCloseWarnings.warn` recibe la incidencia en vez del reportante y el título, y avisa a cada uno de `reportsOf`. Devuelve si ha creado alguno, que es lo que cuenta la tarea.
- **Ficheros:** `AutoCloseWarnings` y `AutoCloseTask`.
- **Se comprueba:** criterio 10, con una segunda ejecución y con alguien que se une entre las dos.
- **Verificar:**

```bash
./mvnw -q -Dtest='AutoCloseWarningsTest,AutoCloseTaskTest,AutoCloseIntegrationTest,AutoCloseByCategoryIntegrationTest' test
```

- [x] Hecho

### 6. Aviso de la separación

- `NotificationListener` escucha `IncidentReportSplit` y avisa a `reporterId` con el enlace a `reportId`. El título es el de la incidencia nueva, que nace con los datos de ese reporte.
- **Ficheros:** `NotificationListener`, `NotificationMessages` y `EventKeys`.
- **Se comprueba:** criterios 12, 14, 15 y 19.
- **Verificar:**

```bash
./mvnw -q -Dtest='NotificationListenerTest,NotificationMessagesTest,EventKeysTest,LinkedReportersIntegrationTest,ModularityTests,OpenApiContractTest' test
```

- [x] Hecho

### 7. Documentos

- `docs/specs/lifecycle/README.md`: la spec, la tabla de avisos y quién confirma o reabre.
- Deuda: D-35 cerrada en `incidents`; D-L18 actualizada y D-L27 nueva en `lifecycle`.
- Nota fechada en las specs 003, 016, 017 y 023, donde hablan de un solo reportante, y en el DD-004: la separada empieza sin historial, y los destinatarios se leen al crear el aviso.
- `CHANGELOG.md`.
- **Verificar:** los enlaces abren y las tablas dicen lo mismo que la spec.
- [x] Hecho

## Verificación final

- [ ] Suite completa en verde en el CI
- [x] `docs/api/openapi.json` no cambia: lo confirma `OpenApiContractTest`
- [x] `workspace.dsl` no cambia: `lifecycle` ya depende de `incidents`
- [x] Cada criterio tiene su test. `LinkedReportersIntegrationTest` y `LinkedReportersConcurrencyIntegrationTest` son nuevos:

| Criterio | Test |
|---|---|
| 1 a 3 | `LinkedReportersIntegrationTest`, `StatusChangeServiceTest` |
| 4 | `LinkedReportersIntegrationTest` y los tests por rol que ya existen |
| 5 y 6 | `LinkedReportersConcurrencyIntegrationTest`, `StatusChangeServiceTest` |
| 7 a 9 y 11 | `NotificationListenerTest`, `LinkedReportersIntegrationTest` |
| 10 | `AutoCloseWarningsTest`, `AutoCloseByCategoryIntegrationTest` |
| 12 | `NotificationListenerIntegrationTest` |
| 13 | `EmailNotificationIntegrationTest` |
| 14 a 16 | `LinkedReportersIntegrationTest`, `NotificationMessagesTest` |
| 17 y 18 | `StatusHistoryServiceTest`, `LinkedReportersIntegrationTest` |
| 19 | `LinkedReportersIntegrationTest` |

## ¿Qué haría fallar esto?

| Riesgo | Cómo se evita | Cómo se detecta |
|---|---|---|
| Volver a resolver devuelve el reporte en memoria y no protege de nada | La consulta del paso 1 | El test del paso 1 y el criterio 5 |
| Un texto de un ciudadano llega a otro por una respuesta que nadie miró | Confirmar y reabrir devuelven el reporte propio | Criterio 19, con títulos y motivos distintos |
| Un aviso enlaza al reporte de otro y da 404 | El id sale de `reportsOf` | Criterio 7: cada uno abre su enlace |
| Al separar, el operador ve el nombre de un ciudadano | Decide el rol, no la lista de reportantes | Criterio 18 |

## Riesgos y notas

- **Conflictos:** la #403 toca `search` y no estos ficheros. En `CHANGELOG.md` y en las tablas de deuda se conservan las dos entradas.
- **`:merge` no existe todavía:** los tests unen con `IncidentService.merge` y separan con `split`.
