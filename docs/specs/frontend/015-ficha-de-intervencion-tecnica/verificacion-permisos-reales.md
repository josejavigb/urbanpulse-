# Verificación de permisos reales · RF08 y ficha

Base actualizada: `develop b7327a93`, con #346, RS256 y el canal de entrega
integrados. Relacionada con #205 y #231. La implementación de permisos ya está
disponible; esta entrega incorpora su cobertura permanente y permite cerrar
los criterios propios de la ficha al integrarse.

## Prueba reproducible

`TechnicianIncidentJourneyIntegrationTest`, en el módulo de tests de `search`, usa
PostgreSQL 16/Testcontainers, el login real, JWT, asignaciones y almacenamiento
temporal. No sustituye `CurrentUserService`, `UserDirectory` ni la política de acceso.
Las cuentas, departamentos, categorías y equipos son sintéticos y propios de cada
caso; no se publican tokens. El almacenamiento se elimina al terminar.

```bash
./mvnw -B -Dtest=TechnicianIncidentJourneyIntegrationTest test
./mvnw -B verify
```

## Casos verificados

| Caso | Resultado esperado y verificado |
|---|---|
| Dos ámbitos, `limit=1`, prioridad mayor fuera del ámbito | El mapa limita solo los puntos visibles. Dos visibles dan `truncated=true`; uno o ninguno, `false`. |
| Reasignación a otro departamento | Con los mismos JWT, el antiguo técnico pierde el punto y las lecturas directas en la siguiente petición. |
| Designación individual | El designado comenta y sube PNG; el técnico de otro ámbito recibe 404 y no crea filas ni ficheros. |
| Descarga de evidencia | 200 dentro del ámbito y 404 fuera; tras reasignar, el permiso cambia sin renovar sesión. |
| Equipo antes de empezar | Un miembro aporta; al salir del equipo conserva lectura por departamento, pero comentar/subir da 403 sin efectos. |
| Equipo después de empezar | Solo quien inició el trabajo aporta, aunque otro técnico vuelva al equipo. |
| Pérdida del departamento | El mismo token deja de permitir detalle, mapa, comentarios, adjuntos e historiales. |

Las lecturas directas incluyen detalle, comentarios, adjuntos, estados, asignaciones,
prioridad y sugerencia de prioridad. Fuera de ámbito devuelven 404
`INCIDENT_NOT_FOUND`; quien ve pero no puede aportar recibe 403 `FORBIDDEN`.

El test específico pasa con **3 casos, 0 fallos/errores/omitidos**. La revisión
dirigida de #346 aporta otros **236 tests aprobados**, incluidos la política real,
su wiring, equipos, historiales, mapa, adjuntos y modularidad.

## Límites y cierre

Es una verificación HTTP con JWT reutilizados, no una prueba visual de navegador.
No modifica DTO ni requiere cambios funcionales en la ficha. La retirada del
editor durante refrescos 403/404 está cubierta por `IncidentInterventionPage.test.tsx`;
`IncidentDetailPage.test.tsx` y `useTechnicianAssignment.test.ts` cubren el detalle
pendiente/denegado, sesión y respuestas antiguas. Es cobertura de componentes con
MSW, separada de los tres casos HTTP con permisos reales. La revisión de #379
ejecutó los 821 tests del frontend actual, incluidos estos casos, sin fallos;
solo cambia Vite respecto a develop. No se afirma un nuevo recorrido real de
navegador: el recorrido móvil/escritorio y ambos temas consta en #231.

Las pruebas se han ejecutado con la base conjunta de develop. El cierre de
#205/#231 se vincula a la integración de esta cobertura. La navegación del técnico al mapa y el filtrado de la bandeja
sin `departmentId` corresponden a Javier; esta evidencia no los da por resueltos.
El contexto urbano completo conserva el rol OPERATOR. La congelación de v0.2.0
ya existe; la campaña #238 usa exclusivamente su dataset v2, HS256 y kit 1.0.0.
