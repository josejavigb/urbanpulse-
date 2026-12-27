# Plan · 027 · Rechazar una asignada, devolver y cerrar con motivo

Spec: [spec.md](spec.md) · Issue: [#400](https://github.com/josejavigb/urbanpulse-/issues/400)

## Contexto

Se añade una transición (`ASSIGNED → REJECTED`) y una acción (`:return`), y cerrar pasa a llevar motivo. La auditoría deja de repetir los estados en el texto. No hay migración.

**Se hace en dos PR.** La auditoría es independiente, es pequeña y la revisa otra persona:

| PR | Pasos | Issue | Revisan |
|---|---|---|---|
| Primera: auditoría | 1 y 2 | `Refs #400` | @IgnacioUMA |
| Segunda: ciclo de vida | 3 a 11 | `Closes #400` | @fernan92005, @Javier-Hernando, @juanjosolerg y @IgnacioUMA |

- La segunda no se parte más. `:close` cambia a la vez en el servidor, la web y la demo: por separado, cerrar dejaría de funcionar entre una PR y otra.
- Las dos salen de la rama de la spec 023, y se abren cuando esté en `develop`.
- Cada PR lleva su `CHANGELOG.md` y sus documentos.

**Decisiones para construirlo:**

| Decisión | Por qué |
|---|---|
| Rechazar se programa antes que devolver | Es más corto y deja lista la forma de los avisos |
| Devolver va en `AssignmentService` | Reutiliza el cambio de asignación activa que ya existe |
| El contrato se regenera en cada paso que lo cambia | `OpenApiContractTest` no se queda en rojo entre pasos |
| Los dos avisos usan eventos nuevos | `IncidentAssigned` avisaría a todo el departamento |

## Pasos

Cada paso deja el proyecto compilando y sus tests en verde. Para regenerar el contrato:

```bash
./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test
```

### Primera PR · Auditoría

#### Paso 1 · El texto, sin los estados

`LifecycleAudit` junta solo lo que haya: departamento, técnico, equipo, técnico anterior y motivo. Si no hay nada, el texto es nulo.

- **Ficheros:** `LifecycleAudit`. El comentario de `scripts/volume-data/sql/60-audit-logs.sql`.
- **Se comprueba:** criterio 19. El motivo más largo se sigue recortando a 2000 caracteres. Los tests que fijan el texto antiguo pasan a esperar el nuevo, y comprueban también `fromStatus` y `toStatus`, para no comprobar menos.
- **Comando:**

```bash
./mvnw -q -Dtest='LifecycleAuditTest,StatusChangeServiceTest,AssignmentServiceTest,ReassignInProgressIntegrationTest,AutoCloseIntegrationTest' test
```

#### Paso 2 · Los estados en `/audit-logs`

La respuesta añade `fromStatus` y `toStatus`. La pantalla los traduce con `statusLabels`, y enseña el código si no lo conoce.

- **Ficheros:** `AuditLogEntryResponse`, `openapi.json` y `AuditLogPage`.
- **Se comprueba:** criterios 20 y 21, con una entrada de cada fila de la tabla de la spec.
- **Comando:**

```bash
./mvnw -q -Dtest='AuditLogControllerTest,OpenApiContractTest' test
cd frontend && npm test -- src/features/identity/admin/AuditLogPage.test.tsx
```

### Segunda PR · Ciclo de vida

#### Paso 3 · La transición

`ASSIGNED` admite `REJECTED`, y `ActionRules` exige que nunca se haya resuelto. Van juntas: la transición sola dejaría rechazar una ya resuelta.

- **Ficheros:** `IncidentStatus`, `ActionRules` y `StatusChangeRepository` (si existe un cambio a `RESOLVED`).
- **Se comprueba:** criterios 1 a 4. `IncidentStatusTest` pasa a 11 transiciones. El caso de `IncidentServiceTest` que usa `ASSIGNED → REJECTED` como prohibida pasa a usar `ASSIGNED → CLOSED`.
- **Comando:**

```bash
./mvnw -q -Dtest='IncidentStatusTest,IncidentServiceTest,ActionRulesTest,AvailableActionsIntegrationTest,TechnicianDepartmentScopeIntegrationTest,StatusChangeIntegrationTest' test
```

#### Paso 4 · El aviso del rechazo

`reject` publica `AssignedIncidentRejected` con los datos de la asignación activa, solo si estaba asignada. `NotificationListener` elige a quién avisar con la misma regla que al asignar, en un único método.

- **Ficheros:** `AssignedIncidentRejected` (nuevo), `StatusChangeService`, `NotificationListener`, `NotificationMessages` y `EventKeys`.
- **Se comprueba:** criterios 5 y 6: técnico elegido, equipo, departamento y evento repetido.
- **Comando:**

```bash
./mvnw -q -Dtest='StatusChangeServiceTest,NotificationListenerTest,NotificationListenerIntegrationTest,NotificationMessagesTest,EventKeysTest' test
```

#### Paso 5 · Devolver

- `LifecycleAction.RETURN`: destino `ASSIGNED`, motivo obligatorio, `INCIDENT_RETURNED`, solo `TECHNICIAN`.
- `ActionRules`: solo desde `IN_PROGRESS`, y solo quien la empezó. Sin esas dos líneas valdría desde validada y reabierta, y para cualquier técnico.
- `AssignmentService.returnToDepartment`: 404 si no la ve, bloquea la fila, comprueba, cambia el estado y sustituye la asignación. El actor del cambio es el técnico, y `assignedBy`, el operador.
- Etiqueta "Incidencia devuelta" en `adminMessages.ts`. Va aquí y no en la primera PR, porque aquí nace el código.
- En la web, `StaffActionPanel` excluye `RETURN`, como ya hace con `RESOLVE`. Sin eso, el tipo nuevo del contrato no compila.
- **Ficheros:** los anteriores, `IncidentLifecycleController` y `openapi.json`.
- **Se comprueba:** criterios 7 a 9, 12, 13, 18 y 22. El test de que una validada, asignada o reabierta no se devuelve se escribe primero.
- **Comando:**

```bash
./mvnw -q -Dtest='LifecycleActionTest,ActionRulesTest,AssignmentServiceTest,ReturnIncidentIntegrationTest,AvailableActionsIntegrationTest,HistoryByRoleIntegrationTest' test
./mvnw -q -Dtest='IncidentLifecycleControllerTest,LifecycleOpenApiErrorsIntegrationTest,OpenApiContractTest,ModularityTests' test
cd frontend && npm run build && npm test -- src/features/lifecycle src/features/identity/admin
```

#### Paso 6 · El aviso de la devolución

`returnToDepartment` publica `IncidentReturned` y no publica `IncidentAssigned`.

- **Ficheros:** `IncidentReturned` (nuevo), `AssignmentService`, `NotificationListener`, `NotificationMessages` y `EventKeys`.
- **Se comprueba:** criterios 10 y 11. Ningún técnico del departamento recibe aviso.
- **Comando:**

```bash
./mvnw -q -Dtest='AssignmentServiceTest,NotificationListenerTest,NotificationMessagesTest,EventKeysTest,ReturnIncidentIntegrationTest' test
```

#### Paso 7 · Cerrar con motivo, en el servidor, la web y la demo

- **Ficheros del servidor:** `LifecycleAction`, `StatusChangeService`, `IncidentLifecycleController` y `openapi.json`.
- **Ficheros de la web:** `lifecycleApi.ts` y `StaffActionPanel`: "Cerrar" pasa de `ConfirmForm` a `ReasonForm`, con su etiqueta y su aviso.
- **Ficheros de la demo:** `plan.mjs` y `texts.mjs`, con motivos de cierre.
- **Se comprueba:** criterios 14 a 16, 25 y 27. Los tests que cierran sin cuerpo pasan a llevar motivo.
- **Comando:**

```bash
./mvnw -q -Dtest='LifecycleActionTest,StatusChangeServiceTest,StatusChangeIntegrationTest,IncidentLifecycleControllerTest,LifecycleOpenApiErrorsIntegrationTest,OpenApiContractTest' test
./mvnw -q -Dtest='AutoCloseIntegrationTest,ResolutionDatesIntegrationTest' test
cd frontend && npm test -- src/features/lifecycle
node --test 'scripts/demo-data/**/*.test.mjs'
```

#### Paso 8 · Dos personas a la vez

Solo tests. Una transacción retiene la fila y la otra espera, como en los que ya hay.

- **Ficheros:** `AssignmentConcurrencyIntegrationTest`.
- **Se comprueba:** criterio 17, en los dos órdenes de cada fila de la tabla.
- **Comando:** `./mvnw -q -Dtest=AssignmentConcurrencyIntegrationTest test`

#### Paso 9 · Los módulos que usan lo que cambia

- **Panel de operación:** un rechazo de una asignada y una devolución llegan a `incident_facts` con el estado nuevo y el mismo departamento. Solo tests.
- **Datos de volumen:** las reglas 1 y 5 de `verify.sql`. El test aplica un rechazo y una devolución en una copia de la base, y comprueba que no incumplen ninguna. Después pone a un técnico a asignar una validada, y la regla 5 lo detecta. El cierre de `VolumeDataIntegrationTest` lleva motivo.
- **Ficheros:** `IncidentFactsProjectorIntegrationTest`, `verify.sql` y `VolumeDataIntegrationTest`.
- **Se comprueba:** criterios 23 y 24.
- **Comando:**

```bash
./mvnw -q -Dtest='IncidentFactsProjectorIntegrationTest,VolumeDataIntegrationTest' test
node --test 'scripts/volume-data/**/*.test.mjs'
```

#### Paso 10 · La web

1. **Ayuda del campo:** `TextField` admite un texto debajo, unido al campo con `aria-describedby`. `ReasonForm`, `PriorityForm`, `AssignForm`, `IncidentResolutionForm`, `IncidentIntervention` e `IncidentComments` ponen quién lo leerá.
2. **Devolver:** botón y formulario en `IncidentIntervention`, con el mismo bloqueo por borrador que resolver.
3. **Tarjeta del ciudadano:** los textos de `ReopenAction`. Al confirmar, `ConfirmForm` recibe el aviso de que ya no podrá reabrirla.
4. **Rechazada y cerrada:** `IncidentActions` pone "Si el problema sigue, puedes crear otro aviso", con el enlace a `/incidents/new`, solo al ciudadano.

- **Se comprueba:** criterios 26 y 28 a 31. El del borrador, con texto y con archivo.
- **Comando:**

```bash
cd frontend && npm run lint && npm run build
npm test -- src/ui src/features/lifecycle src/features/incidents/detail
```

#### Paso 11 · Documentos

- `README.md` de `lifecycle`: diagrama, transiciones, acciones, avisos y códigos de auditoría.
- `docs/architecture.md` y `.agents/context/domain.md`: el diagrama. En el segundo, también las decisiones.
- `AGENTS.md`: el texto de `AuditableAction` no repite los estados.
- `docs/design-docs/DD-003-servicio-auditoria.md`: nota con fecha con `INCIDENT_RETURNED`.
- `deuda-tecnica.md`: D-L26.
- Una nota con fecha en cada documento de "Qué deja de valer". Las de la auditoría van en la primera PR.
- **Se comprueba:** los enlaces abren, y las tablas dicen lo mismo que la spec.

## Verificación final

- [ ] Suite completa en verde en el CI de cada PR.
- [ ] `docs/api/openapi.json` regenerado.
- [ ] `workspace.dsl` no cambia: no hay contenedores ni relaciones nuevas entre módulos.
- [ ] Prueba a mano con el perfil `dev`: rechazar una asignada, devolver, volver a empezar y cerrar con motivo.
- [ ] Cada criterio de aceptación tiene su test:

| Criterio | Test |
|---|---|
| 1 a 4. Rechazar | `StatusChangeIntegrationTest`, `ActionRulesTest`, `TechnicianDepartmentScopeIntegrationTest` |
| 5 y 6. Avisos del rechazo | `NotificationListenerTest`, `NotificationListenerIntegrationTest` |
| 7 a 12. Devolver | `ReturnIncidentIntegrationTest`, `ActionRulesTest`, `IncidentLifecycleControllerTest` |
| 13. Quién ve el motivo | `HistoryByRoleIntegrationTest` |
| 14 a 16. Cerrar | `StatusChangeIntegrationTest`, `IncidentLifecycleControllerTest`, `AutoCloseIntegrationTest` |
| 17. A la vez | `AssignmentConcurrencyIntegrationTest` |
| 18. Las tablas | `AvailableActionsIntegrationTest` |
| 19 a 22. Auditoría | `LifecycleAuditTest`, `AuditLogControllerTest`, `AuditLogPage.test.tsx` |
| 23. Panel | `IncidentFactsProjectorIntegrationTest` |
| 24. Datos de volumen | `VolumeDataIntegrationTest` |
| 25. Demo | `plan.test.mjs` |
| 26. Devolver en la web | `IncidentIntervention.test.tsx` |
| 27. Cerrar en la web | `StaffActionPanel.test.tsx` |
| 28, 29 y 31. Ciudadano | `ReopenAction.test.tsx`, `IncidentActions.test.tsx` |
| 30. Quién lo leerá | `TextField.test.tsx`, `StaffActionPanel.test.tsx`, `ReopenAction.test.tsx`, `IncidentIntervention.test.tsx` e `IncidentDetailPage.test.tsx` |

## ¿Qué haría fallar esto?

| Riesgo | Cómo se evita | Cómo se detecta |
|---|---|---|
| Un técnico pasa a asignada una reabierta (**seguridad**) | `ActionRules` exige en curso | El test que se escribe primero en el paso 5 |
| Al devolver, el técnico queda como quien asignó | `assignedBy` se copia de la asignación anterior | Criterio 11: devolver dos veces |
| Se avisa a todo el departamento al devolver | No se publica `IncidentAssigned` | Criterio 10 |
| Otro cliente cierra sin motivo | Cambian a la vez la web, la demo y los tests | `OpenApiContractTest` y los tests de la demo |
| Un test de auditoría deja de comprobar los estados | Pasa a mirar los campos | Revisión del paso 1 |

## Riesgos y notas

- **Conflictos con otras ramas abiertas.** El panel de auditoría añade su propia pantalla y ya enseña los estados desde sus campos. Comparte `adminMessages.ts` y `openapi.json`: se conservan las dos entradas y el contrato se regenera.
- **La copia de la auditoría anterior** (spec 026) lleva el texto antiguo tal cual, que es lo que dice la tabla de esta spec.
