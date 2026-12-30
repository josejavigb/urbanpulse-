# Plan · 014 · Similitud por texto

Spec: [spec.md](spec.md) · Issue: #334

## Pasos

### 1. Parecido de texto

- Ficheros: `search/domain/TextSimilarity.java` (normalización, raíces y Dice; sin estado).
- Test: `search/domain/TextSimilarityTest.java` (criterios 1, 4, 5 y 6, casos en español).
- Verificar: `./mvnw -Dtest=TextSimilarityTest test`.

### 2. Puntuación en la detección

- Ficheros: `search/DuplicateDetectionService.java` (lee el texto de cada candidata y lo combina con la cercanía).
- Tests: `DuplicateDetectionServiceTest` (criterios 1, 2, 3 y 7) y `DuplicateDetectionIntegrationTest` con Testcontainers (criterio 1 de punta a punta, criterio 8).
- Verificar: `./mvnw -Dtest='DuplicateDetection*' test`.

### 3. Documentación

- Nota en la spec `search/006` (decisión 5), D-S4 en `docs/specs/search/deuda-tecnica.md` y `CHANGELOG.md`.

## Verificación final

- [ ] `./mvnw -B verify` en verde (CI)
- [ ] Cada criterio con su test
- [ ] `ModularityTests` en verde: no se usa nada nuevo de otros módulos
