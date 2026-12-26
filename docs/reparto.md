# UrbanPulse · Segunda iteración: reparto del trabajo

Fecha: 2026-11-18 · Punto de partida: `v0.1.0` · Sustituye al reparto del 2026-11-15 · Última revisión: 2026-12-15

## Qué cambia respecto al reparto anterior

El reparto del 15 de noviembre separaba un grupo de pruebas (tres personas) y otro de aplicación (dos personas). Desde entonces, el profesor ha añadido funcionalidades y requisitos que cambian la arquitectura: dos servicios nuevos con su propia base de datos, la meteorología, imágenes en un servicio externo, incidencias normalizadas, un rol nuevo y la observabilidad completa. Hay mucho más trabajo de backend.

Por eso este reparto sigue otra lógica: **cada uno se queda con lo que toca su módulo actual,** y además con una parte del estudio de calidad. Así:

- nadie tiene que aprender código ajeno para empezar;
- cada uno mide lo que construye;
- la carga queda más equilibrada.

Lo que ya está empezado se respeta: **Juanjo sigue con el endpoint del mapa y el experimento de capacidad** (issues #180, #182 y #184).

## 1. Inventario del trabajo

### A. Funcionalidades nuevas (profesor)

| ID | Funcionalidad | Design Doc |
|---|---|---|
| F1 | Panel para operadores y técnicos: mapa de incidencias, indicadores generales y filtros | DD-006 |
| F2 | Imágenes de las incidencias en un servicio externo (por ejemplo, Cloudinary) | DD-005 |
| F3 | Unificar los reportes de varios ciudadanos en una incidencia normalizada, con trazabilidad entre los reportes y la incidencia | DD-004 |
| F4 | Servicio de extracción, normalización y gestión de datos externos, con base de datos propia: elegir qué datos abiertos se usan, añadir la meteorología de la AEMET y refrescar periódicamente | DD-002 |
| F5 | Servicio de auditoría con base de datos propia: todos los estados y cambios de cada incidencia y quién los hizo, con un panel de análisis y el rol nuevo de auditor (con acceso también para los administradores) | DD-003 |

### B. Requisitos transversales (profesor)

| ID | Requisito | Quién lo coordina | Quién lo aplica |
|---|---|---|---|
| R1 | Paginación en todos los servicios REST de lectura masiva | Nacho (revisa todos los endpoints) | El dueño de cada endpoint |
| R2 | UUID en la incidencia para la trazabilidad entre servicios | Fernando (la incidencia es suya), con el DD-001 | Todos los que reciben o guardan incidencias |
| R3 | Estrategias de fiabilidad y resiliencia si cae un componente | Nacho (patrón común en el DD-001) | Cada servicio en su DD |
| R4 | Entorno de observabilidad con k6, Micrometer, logs estructurados, Prometheus y Grafana | Nacho (DD-007) | Cada servicio expone sus métricas |
| R5 | Documento de diseño validado por el cliente antes de implementar | Nacho (calendario) | Cada responsable de DD |

### C. Estudio de calidad (práctica de k6 y temario de SLI y SLO)

| ID | Qué | Quién |
|---|---|---|
| Q1 | SLI y SLO de la aplicación, con alertas | Nacho (DD-007), validados por el equipo |
| Q2 | Kit común de k6: dónde viven los scripts y los resultados, inicio de sesión, umbrales y tres repeticiones | Nacho |
| Q3 | Experimento 1 · Línea base de cada operación | Nacho |
| Q4 | Experimento 2 · Capacidad: usuarios crecientes y tasa de llegada fija y creciente | Juanjo (ya empezado) |
| Q5 | Experimento 3 · Pico de altas mientras muchos usuarios consultan el mapa, y recuperación | Javi (el mapa y el panel son suyos) |
| Q6 | Experimento 4 · Volumen de datos (1.000 a 1.000.000 de incidencias), índices antes y después, y carga de datos por SQL | José (carga de datos por SQL y mediciones) y Fernando (índices: la tabla de incidencias es suya) |
| Q7 | Pruebas de resiliencia: fallo inyectado en cada servicio y en cada fuente externa (con los servicios nuevos) | Cada dueño de servicio (José, Juanjo, Fernando) |
| Q8 | Informe final: tablas, gráficas, variabilidad, `dropped_iterations` y conclusiones | Nacho monta la plantilla; cada uno escribe su experimento |

### D. Pendientes de la v1

Los RF que quedaron fuera, las mejoras que salieron al probar la aplicación y las deudas técnicas abiertas, ordenados por módulo. Se identifican como `V1-NN` (pendiente de la v1) para no confundirlos con los bloques P1 a P5 de la primera versión.

| ID | Pendiente | Origen | Quién | Prioridad |
|---|---|---|---|---|
| V1-01 | Mapa de incidencias (RF08) | RF sin hacer | Juanjo (endpoint), Javi (pantalla en el panel) | Alta (F1) |
| V1-02 | Estadísticas (RF15) | RF sin hacer | Javi | Alta (F1) |
| V1-03 | Análisis por zona y periodo (RF17) | RF sin hacer | Javi | Media |
| V1-04 | Técnicos con departamento: cola por departamento, perfil con sus departamentos, y avisos al departamento cuando se le asigna una incidencia (RF11, D-L4, D-L5) | Deuda y pruebas | Nacho (usuario y departamento en `identity`) y José (cola y avisos en `lifecycle`) | Alta |
| V1-05 | Cada miembro del personal ve solo lo suyo (D-22) | Deuda | Fernando, con V1-04 | Media |
| V1-06 | El detalle muestra el departamento asignado y el historial de prioridad con su motivo | Pruebas | Juanjo (el detalle es suyo) y José (los datos ya están en la API) | Media |
| V1-07 | Bandeja: elegir el orden, conservar los filtros al volver del detalle, y "Cargar más" con filtros que no traiga páginas casi vacías | Pruebas | Javi | Media |
| V1-08 | "Mis incidencias": filtrar y ordenar | Pruebas | Fernando | Baja |
| V1-09 | Contador de avisos sin leer (D-F2) | Deuda | José | Media |
| V1-10 | Cuentas de personal creadas por el administrador | Pruebas | Nacho | Media |
| V1-11 | Reasignar una incidencia en curso (D-L7) y plazo de cierre por categoría (D-L16) | Deuda | José | Baja |
| V1-12 | Confirmación del ciudadano antes de cerrar (D-L17) | Deuda | José | Baja |
| V1-13 | Rechazo por duplicado enlazado con el candidato (D-L18) | Deuda | Fernando, dentro de F3 | Alta (F3) |
| V1-14 | Adjuntos: huérfanos (D-14), cuotas (D-15), vídeos MOV (D-16) y quitar el EXIF (D-17) | Deuda | Fernando, dentro de F2 | Media |
| V1-15 | Contexto de las incidencias anteriores al servicio (D-UC5) y fechas de observación (D-UC4) | Deuda | Juanjo, dentro de F4 | Media |
| V1-16 | Datos históricos en la demo: fechas repartidas a lo largo de un año (D-I3) | Deuda | José, con la carga por SQL del experimento 4 (Fernando revisa, porque D-I3 es de `incidents`) | Media |
| V1-17 | `incidentIdsAssignedTo` sin paginar (D-L8) | Deuda y R1 | José | Media |
| V1-18 | Tests del frontend que se cuelgan en "Cargando" (issue #157) | Bug | Nacho (base del frontend) | Baja |

Los RF que quedaron fuera de la `v0.1.0` entran en la entrega final (actualizado el 2026-12-08): la prioridad asistida ya está hecha (spec `lifecycle/012`), y los informes exportables (RF19, #45, Nacho), la similitud por texto (RF16, #334, Javi) y la dirección normalizada (RF04, #335, Juanjo, dentro de F4) van en la etapa 4. Lo que el enunciado marca en rojo queda fuera de alcance (profesor, 2026-12-15; sección 6): el actor analista, entrenar y evaluar modelos, el RAG y `KnowledgeDocument`. La asistencia inteligente (RF20) y la correlación histórica (RF25) se quedan en lo que ya hay, sin modelos.

## 2. Reparto por persona

| Persona | Design Docs | Funcionalidades | Calidad | Pendientes de la v1 |
|---|---|---|---|---|
| **Nacho** | DD-001 (coordina) y DD-007 | R3 y R4: observabilidad y resiliencia común; rol `AUDITOR` y autenticación entre servicios en `identity`; despliegue final en AWS | Q1, Q2, Q3 y Q8 | V1-04 (parte de `identity`), V1-10 y V1-18; revisión de R1 |
| **José** | DD-003 | F5: servicio de auditoría, panel de análisis y rol de auditor | Q6 (carga de datos por SQL y mediciones), Q7 en su servicio y apoyo en Q8 | V1-04 (parte de `lifecycle`), V1-06 (datos), V1-09, V1-11, V1-12, V1-16 y V1-17 |
| **Juanjo** | DD-002 | F4: servicio de datos externos y AEMET; endpoint del mapa (issue #180) | Q4 (issues #182 y #184) y Q7 en su servicio | V1-01 (endpoint), V1-06 (detalle) y V1-15 |
| **Fernando** | DD-004 y DD-005 | F3: incidencias normalizadas; F2: imágenes en un servicio externo; R2: UUID | Q6 (índices) y Q7 en las imágenes | V1-05, V1-08, V1-13 y V1-14 |
| **Javi** | DD-006 | F1: panel de operación con mapa, indicadores y filtros | Q5 | V1-01 (pantalla), V1-02, V1-03 y V1-07 |

**Sobre el equilibrio:**
- **Juanjo y Fernando** son los más cargados. Juanjo tiene un servicio nuevo más el mapa y el experimento 2; Fernando, dos DD más los índices del experimento 4. Para aliviar a Fernando, la carga de datos por SQL y las mediciones del experimento 4 pasan a José (las tablas de historial son de `lifecycle`). Si Juanjo no llega, lo primero que pasa a otra persona es el experimento 2, a Javi (los dos experimentos de carga quedarían juntos).
- **Nacho** tiene mucha coordinación (DD-001, informe y requisitos transversales). Por eso no lleva ninguna funcionalidad de producto grande.

## 3. Dependencias

| # | Quién necesita qué | De quién | Cómo no bloquearse |
|---|---|---|---|
| D1 | Todos: cómo se comunican los servicios, el UUID y la autenticación entre servicios | DD-001 (Nacho) | Es lo primero que se decide. Mientras tanto, cada DD avanza en sus secciones 2 a 6 |
| D2 | DD-003 y DD-002: los eventos que publica el monolito, con el UUID | Fernando (incidencias), José (estados) y DD-001 | Se escribe el contrato del evento en el DD-001 antes de implementar |
| D3 | Q4 a Q7: el kit de k6 y las métricas | Nacho | Es la primera entrega de Nacho. Mientras tanto, cada uno prepara sus datos y sus endpoints |
| D4 | Q3 a Q5: la base de datos precargada para las mediciones finales | José (carga por SQL) | Primero los tamaños pequeños. Para ensayar sirve el script de demo actual |
| D5 | F1: los datos de incidencias normalizadas para los indicadores | Fernando (DD-004) | El panel empieza con el modelo actual y se adapta cuando se implante el DD-004 |
| D6 | F5: el rol `AUDITOR` en el token | Nacho | Se hace al principio: es un cambio pequeño en `identity` |
| D7 | Mediciones finales: la aplicación congelada en una etiqueta | Todos | Los cambios del backend entran antes de congelar. Después solo cambios de aspecto |

## 4. Prioridades: las cuatro etapas

El trabajo se hace en este orden de prioridad. Una etapa puede empezar antes de que acabe la anterior si no depende de ella: por ejemplo, la etapa 2 avanza mientras se escriben los ADR derivados.

| Prioridad | Etapa | Qué entra | Termina con |
|---|---|---|---|
| 1 | **Documentos** | Los siete Design Docs (el DD-001 primero), su revisión cruzada y su validación con el profesor. Después, los ADR derivados y la actualización de AGENTS.md, `architecture.md` y el modelo C4 | Los DD validados por el profesor (1 de diciembre) y aceptados al escribir sus ADR derivados |
| 2 | **Terminar la primera versión** | Lo que completa la aplicación actual sin la arquitectura nueva, **sobre todo el mapa**: V1-01, V1-04, V1-05, V1-06, V1-07, V1-08, V1-09, V1-10, V1-17 y V1-18 | Una etiqueta de la primera versión terminada (por ejemplo, `v0.2.0`), congelada |
| 3 | **Métricas y atributos de calidad** | El entorno de observabilidad (R4), los SLI y SLO (Q1), el kit de k6 (Q2), los cuatro experimentos (Q3 a Q6) con la carga de datos por SQL (V1-16) y el informe (Q8) | El informe de la práctica de k6, medido sobre la etiqueta de la etapa 2 |
| 4 | **Resto de funcionalidades para la entrega final** | F1 a F5 (panel, imágenes externas, incidencias normalizadas, servicio de datos externos y servicio de auditoría), R1 a R3, las pruebas de resiliencia (Q7) y los pendientes que van con ellas: V1-02, V1-03, V1-11, V1-12, V1-13, V1-14 y V1-15. Al final, el despliegue en AWS | La versión final, desplegada en AWS |

**Etiquetas y milestones.** Cada issue lleva la etiqueta de su etapa (`etapa: 1` a `etapa: 4`). El milestone dice en qué versión sale: `v0.2.0` para la etapa 2 y `v1.0.0` para la entrega final (etapa 4). Los documentos (etapa 1) y los experimentos (etapa 3) no llevan milestone, como el resto de tareas que no son funcionalidad del producto (`AGENTS.md`, "Issues y Project").

**La línea base se mide sobre la primera versión terminada (etapa 2), antes de las funcionalidades nuevas (etapa 4).** Así la práctica de k6 mide una aplicación completa y estable, y en la entrega final se puede comparar con lo que cambie la arquitectura nueva. La etapa 2 tardó más de lo previsto y algunas funcionalidades de la etapa 4 entraron en `develop` antes de congelar, así que la `v0.2.0` las incluye; el informe de calidad dice cuáles y a qué operaciones medidas afectan. Desde que se decidió (2026-12-15), nada más de la etapa 4 entra en `develop` hasta que existe la etiqueta.

**Lo que cada uno hace primero, según estas prioridades:**

| Persona | Etapa 1 | Etapa 2 | Etapa 3 |
|---|---|---|---|
| Nacho | DD-001 y DD-007 | V1-04 (`identity`), V1-10 y V1-18 | Observabilidad, SLO, kit de k6, experimento 1 e informe |
| José | DD-003 | V1-04 (`lifecycle`), V1-06 (datos), V1-09 y V1-17 | Experimento 4: carga de datos por SQL (V1-16) y mediciones; ayuda con el informe |
| Juanjo | DD-002 | V1-01 (endpoint del mapa, issue #180) y V1-06 (detalle) | Experimento 2 |
| Fernando | DD-004 y DD-005 | V1-05 y V1-08 | Experimento 4: índices |
| Javi | DD-006 | V1-01 (pantalla del mapa) y V1-07 | Experimento 3 |

### Calendario

| Cuándo | Qué |
|---|---|
| **Jueves 20** | Borrador completo del DD-001: los demás lo necesitan para cerrar sus secciones de comunicación, UUID y resiliencia |
| **Sábado 22** | Borradores de los DD-002 a DD-007, en su PR |
| **Domingo 23 y lunes 24** | Revisión cruzada de las PR y ajustes |
| **Desde el 25** | Etapas 2 y 3: terminar la primera versión (el mapa primero), congelarla y medir. Cada uno empieza su parte de la etapa 4 en cuanto su DD tenga sus ADR (la validación del profesor ya está hecha) |
| **Lunes 30 y martes 1 de diciembre** | Entrega de la versión preliminar de los siete DD en el Campus Virtual y sesión de validación con el profesor |
| **10 de enero, como máximo** | Entrega final, con la aplicación desplegada en AWS. No hay entregas intermedias (confirmado por el profesor; fecha fijada el 15 de diciembre) |

Las fechas hasta el 1 de diciembre ya se han cumplido.

## 5. Reglas comunes

- **Sigue mandando AGENTS.md:** issue, spec con preguntas abiertas, plan, PR con una revisión y CI en verde. Cada tecnología nueva lleva su ADR.
- **Primero el diseño:** ningún servicio nuevo se implementa sin su DD validado (1 de diciembre) y sus ADR derivados.
- **AGENTS.md y los ADR cambian con la segunda iteración:**
  - el ADR-0003 (monolito modular) se sustituye en parte;
  - el ADR-0010 (adjuntos en disco), entero;
  - la meteorología deja de estar fuera de alcance.

  Esos cambios entran con los ADR derivados de cada DD, no antes.
- **La propiedad de los módulos no cambia.** Quien toque el módulo de otro lo declara en su plan y le pide la revisión a su dueño.
- **Los secretos** (claves de la AEMET y de Cloudinary) solo en variables de entorno, nunca en el repositorio.
- **Las mediciones finales:** cada experimento en una sola máquina, la de su responsable (decisión del equipo del 2026-12-18), sobre la etiqueta congelada, con la misma base de datos y tres repeticiones. Ningún experimento depende de los números de otro, así que no se comparan valores absolutos entre experimentos.

## 6. Dudas abiertas

Resueltas con el profesor el 1 de diciembre:

1. **El experimento 4:** sobre todo volumen de datos, aunque los dos enfoques le valen. Se mantiene como volumen.
2. **La entrega final** es a principios de enero, sin entregas intermedias.

Resueltas con el profesor el 15 de diciembre:

3. **La fecha máxima de la entrega final** es el 10 de enero.
4. **Lo que el enunciado marca en rojo queda fuera de alcance:** el actor analista, el caso de uso de entrenar y evaluar modelos (clasificación, priorización y *hotspots*), el de consultar procedimientos con RAG y la entidad `KnowledgeDocument`. RF20 y RF25 no se revisan en detalle: se quedan como están, sin modelos (la sugerencia de prioridad por categoría, spec `lifecycle/012`, y la similitud por texto de los duplicados, RF16). RF02 queda cubierto con los roles actuales, sin analista.
