# Probar el detalle de P5

Base P1 #126 integrada. Backend con perfil `dev` y claves RS256 según
[desarrollo local](../../../development.md): `JWT_PRIVATE_KEY` y `JWT_PUBLIC_KEY`
generadas una vez con `node scripts/jwt-keys.mjs >> .env`, sin conservar las
asignaciones vacías de `.env.example`. PostgreSQL en Docker. En frontend:
`npm ci && npm run dev`. Tras #359 o una rotación, iniciar sesión de nuevo;
el cliente conserva el uso del token de login sin leer su contenido.

1. Crear una incidencia mediante el formulario de P2 cuando esté integrado, o por
   Swagger POST /api/v1/incidents con el token ciudadano. Guardar su id.
2. Abrir /incidents/{id}. Si no hay sesión, el login común de P1 recuerda la ruta.
   Usuarios dev: ciudadano@urbanpulse.dev, operador@urbanpulse.dev,
   tecnico@urbanpulse.dev y admin@urbanpulse.dev; contraseña urbanpulse-dev.
3. Revisar datos, categoría, estado, prioridad (puede no estar asignada), ubicación,
   historial y comentarios. Los actores salen como Tú/Persona que reportó/Personal/
   Sistema, sin inventar nombres ni roles que no están en el contrato.
4. Como dueño con cualquier rol, operador o técnico, añadir comentario y evidencia
   JPEG/PNG/MP4 de hasta 20 MB. Recargar: ambos persisten. ADMIN ajeno y estados
   CLOSED/REJECTED solo leen.
5. Como operador, revisar contexto urbano y elegir explícitamente un candidato.
   Los otros roles no consultan ese endpoint protegido. Una base sin importación
   válida muestra fuentes no disponibles; no se inventa barrio ni distrito.
6. Probar errores/reintentos, cursores, cambio de incidencia y cierre de sesión.
   Fotos descargadas con fetchBlob; nunca se pone el JWT en la URL.

## Acciones de P3 integradas

#131 ya está en develop. IncidentActions monta StaffActionPanel para operador/técnico
y ReopenAction para el ciudadano dueño en RESOLVED. Un éxito vuelve a cargar la
incidencia, historial, comentarios y archivos sin desmontar el panel. Tras reabrir,
el ciudadano conserva la confirmación hasta salir del detalle. ADMIN no tiene acciones.
Se pasa priority ?? undefined a P3 cuando todavía no está asignada.

## Evidencia

- 280 pruebas UI completas, 32 ficheros sobre develop a14f0dc; incluye seis casos
  nuevos de dueño con cualquier rol y de restricciones en estados finales.
- npm run lint, npm run build y npm run build:urban-context correctos.
- npm run test:urban-context: 27 pruebas correctas, incluidas en la suite general.
- Backend de develop sin modificaciones propias: 1355 pruebas, 0 fallos/errores/
  omitidas; BUILD SUCCESS. Script de demo: 38 pruebas correctas.
- Regresión de prioridad nula roja antes y verde después del arreglo propio.
- Chromium contra JAR y PostgreSQL desechable: login real P1, alta y consulta P2,
  historial real P3, comentario/subida de PNG y selección contextual P5 auditada;
  recarga conserva datos. Capturas 360/1440, sin errores JS ni overflow.
- Integración P3/P5 real: operador valida y asigna, técnico empieza/resuelve y
  ciudadano reabre; estado e historial se actualizan y la confirmación sobrevive
  a otra recarga. Técnico también comprobado a 390 px.
- Fotos decodificadas (naturalWidth > 0), object URLs; no mocks de la API en esa
  comprobación de navegador. Fixtures explícitamente sintéticas en BD de pruebas.
- Teselas abortadas deliberadamente: valida el fallback, no la descarga real de
  OSM. Datos municipales/teselas reales siguen pendientes; importación desactivada.

Capturas actualizadas tras integrar #131: screenshots/citizen-mobile.png y
operator-desktop.png. Incluyen la confirmación de reapertura y el panel de acciones
real. Las regresiones se verifican además en IncidentDetailPage.test.tsx e
IncidentActions.test.tsx.
