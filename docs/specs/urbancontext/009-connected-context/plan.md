# Plan · 009 · Adaptación del mapa a develop

Preparación local desde 7338e41; Issue #78. No abrir PR definitiva mientras
#82/#85 sigan pendientes de develop. No crear PR exclusivamente documentales.

- [x] Recuperar únicamente código propio de #90, sin su rama temporal ni commits P1.
- [x] Separar el servicio de operador; requireAnyRole y ForbiddenException comunes.
- [x] Emitir AuditableAction solo si cambia la selección, en la misma transacción.
- [x] Tests unitarios del servicio y HTTP/JWT/auditoría por API pública: 26 pruebas
  focalizadas incluidas fronteras, sin fallos ni errores.
- [x] Usar el OpenAPI general, sin cambiar rutas/esquemas ajenos; generar tipos P5.
- [x] Mantener contenedor, mapa Málaga y entrada propia sin tocar navegación ajena.
- [x] Verificar suites completas, tipos reproducibles, lint/builds y navegador.
- [ ] Con #82/#85 en develop, actualizar esta rama y repetir verificación completa.
- [ ] Publicar la PR funcional contra develop y pedir revisión; sin merges automáticos.

Comandos: ./mvnw -B verify; ./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test;
cd frontend && npm run generate:urban-context && npm run test:urban-context &&
npm run lint && npm run build && npm run build:urban-context.

La evidencia previa de #90 es histórica, no sustituye esta verificación.

## Evidencia nueva de esta preparación

- 884 pruebas backend, 0 fallos, 0 errores, 0 omitidas; BUILD SUCCESS.
- 23 pruebas UI, lint, build principal y build P5 en verde.
- El contrato general conserva todas las rutas/esquemas previos y añade solo P5;
  OpenApiContractTest pasa sin regeneración durante la suite completa.
- Segunda generación de tipos idéntica por hash, sin otro snapshot mantenido.
- Chromium 1440 px y 360 px, JWT real, consulta y selección persistida, auditoría
  visible por API pública (una entrada incluso tras repetir la selección), dos
  marcadores, Ver Málaga, sin errores JS ni overflow ni token en URL/almacenamiento.
- Fixture sintética en PostgreSQL desechable y teselas abortadas deliberadamente:
  se verifica la alternativa de lista/coordenadas, no datos ni mapa base reales.
- La aceptación con #82/#85 integradas y el montaje final en sesión/navegación
  siguen pendientes; esta evidencia no se extrapola a ese develop futuro.
