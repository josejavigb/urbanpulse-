# Plan · NNN · Título corto

Spec: [spec.md](spec.md)

## Pasos

### 1. Nombre del paso

- Ficheros: …
- Test que lo demuestra: …
- Verificar: `./mvnw -Dtest=NombreDelTest test`
- [ ] Hecho

### 2. Nombre del paso

- Ficheros: …
- Test que lo demuestra: …
- Verificar: …
- [ ] Hecho

## Verificación final

- [ ] `./mvnw -B verify` en verde (pega aquí el resumen de la salida)
- [ ] Cada criterio de aceptación tiene su test:
  - Criterio 1 → `ClaseTest.metodo`
  - Criterio 2 → …
- [ ] `docs/api/openapi.json` regenerado, si cambió el contrato
- [ ] `workspace.dsl` y ADR actualizados, si cambió la estructura

## ¿Qué haría fallar esto?

- Riesgo 1: … → se detecta con …
- Riesgo 2: … → se detecta con …

## Riesgos y notas

- …
