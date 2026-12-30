---
estado: borrador
modulo: search
rf: [RF16]
autor: Javi
fecha: 2026-12-27
---

# 014 · Similitud por texto en los candidatos a duplicado

Issue: #334 · Amplía la spec `search/006` · RF16

## Objetivo

RF16 pide sugerir incidencias parecidas por proximidad, tiempo y semántica. Hoy `similarityScore` (spec `search/006`, decisión 5) solo mide la distancia: dos avisos a 20 m de la misma categoría puntúan igual aunque uno hable de una farola apagada y otro de una farola caída, y el operador no tiene forma de ver primero los que de verdad cuentan lo mismo. Esta spec añade al cálculo la similitud del título y la descripción, con la solución más sencilla: comparar en Java las palabras normalizadas, sin modelos, sin extensiones de PostgreSQL y sin librerías nuevas.

## Alcance

- Incluye:
  - Normalizar el texto en español (minúsculas, sin tildes, sin palabras vacías, raíz por prefijo) y medir el parecido con el coeficiente de Dice.
  - Combinar ese parecido con la cercanía en `similarityScore`, siempre entre 0 y 1.
  - Leer el título y la descripción de las candidatas con `IncidentService.findById`, que ya usa la detección y no exige rol. No cambia nada de `incidents`.
- Fuera de alcance:
  - Embeddings, modelos de lenguaje o RAG (fuera del alcance de la entrega, `AGENTS.md`).
  - `pg_trgm` o la búsqueda de texto de PostgreSQL: necesitarían ADR o cambiar `incidents`, y para los pocos candidatos que pasan el filtro no hacen falta.
  - Cambiar el filtro de candidatos (100 m, 30 días, misma categoría y estados abiertos) o descartar candidatos por texto: el texto ordena, no filtra. Ningún candidato que hoy aparece deja de aparecer.
  - Recalcular la puntuación de los candidatos ya guardados (decisión 5).

## Criterios de aceptación

1. Dadas dos incidencias cercanas y recientes de la misma categoría con textos parecidos ("Farola apagada en la esquina" y "La farola de la esquina no se enciende"), entonces su `similarityScore` es mayor que el de otro par a la misma distancia con textos que no se parecen ("Farola apagada en la esquina" y "Contenedor lleno de basura").
2. Dadas dos incidencias en el mismo punto con el mismo título, entonces `similarityScore` es 1,0.
3. Dadas dos incidencias sin palabras en común (o con solo palabras vacías), entonces el candidato se crea igual, con la puntuación que da la cercanía (decisión 3).
4. Dados textos que solo cambian en mayúsculas, tildes, signos o plural ("FAROLAS apagadas" y "farola apagada"), entonces su parecido de texto es 1.
5. Dada una descripción vacía, nula o solo con espacios en cualquiera de las dos, entonces se comparan solo los títulos: la descripción de la otra no cuenta, aunque repita el título de la primera.
6. Dadas dos incidencias con descripción, un título que coincide y descripciones que no, entonces el parecido de texto no baja del que da el título (decisión 2).
7. Dado un error al leer el texto de una candidata, entonces la detección de esa incidencia falla entera, sin dejar candidatos a medias, y se reintenta como cualquier otro fallo del listener (spec `search/006`, criterio 5); la incidencia ya estaba creada (RF26).
8. La detección sigue siendo asíncrona e idempotente (spec `search/006`, criterios 4 y 5).

## Contrato

Sin cambios: `similarityScore` sigue siendo un número entre 0 y 1 en `DuplicateCandidateResponse`, y la bandeja lo enseña como porcentaje. Cambia solo cómo se calcula.

## Decisiones de diseño

1. **Normalización:** minúsculas, sin tildes (Unicode NFD sin marcas), se parte por todo lo que no es letra ni dígito, se quitan las palabras de menos de 3 letras y una lista corta de palabras vacías en español, y cada palabra se reduce a sus 5 primeras letras ("farolas" y "farola" → "farol"; "encendida" y "encendido" → "encen"). El prefijo es una raíz tosca, pero junta plurales y género sin librería ni diccionario.
2. **Parecido de texto (0 a 1):** coeficiente de Dice entre los conjuntos de raíces, `2·|A∩B| / (|A|+|B|)`, que trata mejor que Jaccard los textos cortos. Si las dos tienen descripción, se calcula con los títulos y con título y descripción juntos, y se toma el mayor: una descripción larga puede confirmar el parecido, pero no esconder un título igual. Si a cualquiera le falta, solo con los títulos, para comparar lo mismo en los dos lados. Si un conjunto queda vacío, el parecido es 0.
3. **Puntuación:** `similarityScore = 0,7 · cercanía + 0,3 · texto`, con `cercanía = max(0,5; 1 − distancia/100 m · 0,5)`, la de la spec `search/006`. Así:
   - sin palabras en común queda entre 0,35 y 0,7, y con el mismo texto, entre 0,65 y 1;
   - a igual distancia, el texto decide el orden; a igual texto, la distancia;
   - el texto pesa menos que la cercanía porque los avisos son cortos y dos vecinos describen lo mismo con palabras distintas ("no luce", "apagada"). La cercanía solo mueve 0,35 puntos (de 0,5 a 1) y el texto 0,3: en el mismo punto sin palabras en común sale 0,70, por encima de 0,69 a 90 m con el mismo texto. Con 0,6/0,4 pasaba al revés (0,60 frente a 0,73).
4. **Lectura del texto:** una llamada a `IncidentService.findById` por candidata que pasa el filtro, además de la de la incidencia nueva que ya se hace. Con 100 m, 30 días y la misma categoría son muy pocas, y así no se toca `incidents`. Si el experimento de carga lo pide, se puede añadir el texto a `IncidentProximityCandidate` (cambio de P2). La lectura va en la misma transacción del listener: si falla, no se guarda ningún candidato y se reintenta todo, en vez de guardar unos sin texto y otros con él. Capturar el error no serviría, porque la transacción ya quedaría marcada para deshacerse.
5. **Candidatos ya guardados:** conservan su puntuación de solo distancia (de 0,5 a 1). No se recalculan: los datos de la demo se regeneran, y en el resto solo importa el orden entre los candidatos de una misma incidencia. Queda como deuda D-S4.

## Impacto en otros módulos

Ninguno. Usa `IncidentService.findById`, que ya usaba la spec `search/006`.

## Deuda técnica

- **D-S4 (nueva):** los candidatos anteriores a esta spec tienen la puntuación de solo distancia.

## Preguntas abiertas

Ninguna.
