# Plan · 008 · Concurrencia

- [x] Regresión de dos selecciones simultáneas primero en rojo.
- [x] Flush y traducción del conflicto dentro de P5; conservar rollback.
- [x] Verificar duplicados simultáneos y versión final con PostgreSQL real.
- [x] Ejecutar `./mvnw -Dtest=UrbanContextConcurrencyTest,UrbanContextIntegrationTest,ModularityTests test`
  y suite completa `./mvnw -B verify`: 485 pruebas, 0 fallos, 0 errores;
  BUILD SUCCESS. Diff revisado.
- [ ] Actualizar docs y changelog, commits pequeños y PR encadenada sin merge.

Evidencia focalizada: 8 pruebas, 0 fallos, 0 errores; BUILD SUCCESS.
