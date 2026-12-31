# Comprobación Docker sin proveedores · 31/12/2026

Refs #243/#434, plan014/paso6. **Resultado: correcto para el alcance siguiente.**
No es una medición oficial de rendimiento, validación de AWS ni recorrido
completo del contexto. No se repiten pilotos ni se usa el entorno de Exp2.

## Identidad y aislamiento

- Código externo correspondiente al head `7f33e2bd09ee4be96fdbd0a5de282b82c90baf3b`.
  Sus fuentes externas no difieren de `f657c851`; el artefacto procede del
  `verify` completo de182tests ya registrado, sin recompilar la aplicación.
- JAR SHA256: `c217a8ec72276e80ee1cbc8fe9159ca4b0e03a654ce30cfde367726ce106e9a4`.
- Runtime: imagen local `urbanpulse-external-data-validation:local`, ID
  `sha256:abcd0a7a2fbd6f333b8b6e8715e5904525b82210a81d2263cebafd39a8dbf561`,
  Temurin17.0.21.1. El JAR actual se montó de solo lectura sobre `/app/app.jar`.
  **No se ha reconstruido ni certificado aquí el Dockerfile estándar.**
- Compose raíz más overlay de validación013 y un override privado de imagen/JAR;
  `up --no-build` levantó solo `external-data-db` y `external-data-service`.
- Proyecto/red propios `urbanpulse-p5-validation`; contenedores
  `urbanpulse-p5-validation-db` y `urbanpulse-p5-validation-service`;
  PostgreSQL16 con volumen `urbanpulse-p5-validation_urbanpulse_external_data_pgdata`.
  Sin puertos al host ni acceso a fotografías o referencias congeladas.
- Ambos proveedores desactivados, clave AEMET vacía y clave interna sintética
  privada. Se comprobó el entorno efectivo sin imprimir secretos. No hubo OOM.

## Observaciones

Ventana de comprobación: **15:03:28–15:04:57UTC** del31/12/2026.

| Caso | Esperado | Observado |
|---|---|---|
| Arranque con BD disponible | Readiness200 y liveness200 |200/200 |
| GET interno de distritos, clave correcta pero sin catálogo |503, sin catálogo inventado |503 |
| Exportación de métricas | Gestión accesible y métricas JVM/P5 | Se verificaron ambas; extracto privado |
| BD detenida a15:03:32UTC | Readiness503, liveness200 |503/200 |
| Arranque de BD solicitado a15:04:05UTC | Readiness recupera sin reiniciar la aplicación |200, observado9,372s después de solicitar el arranque |
| Reinicio del servicio solicitado a15:04:15UTC | Readiness/liveness vuelven a200 |200/200; readiness observada38,370s después de terminar la orden de reinicio |
| Estado SQL antes/después de ambas recuperaciones | Esquema conservado, sin importación ni recibos nuevos |2migraciones correctas;0catálogos/observaciones/recibos/reservas de proveedor en las tres capturas |

Los tiempos anteriores son observaciones de esta comprobación, con puntos de
inicio distintos indicados en la tabla. No son SLO nuevos, percentiles ni
coste comparable con los experimentos. Los sondeos de salud son acotados, sin k6.

## Conservación y límites

Ambos contenedores se detuvieron al terminar; volumen y evidencia privada se
conservaron. No se ejecutó `down -v`, `prune`, generación/restauración de dataset,
etiquetado, creación de incidencias ni activación de proveedores.

Los resultados originales y el extracto de métricas quedan en la carpeta ignorada
`data/p5-validation/probe-20261231T150328Z/`; el entorno privado no se versiona.
La tabla anterior es el extracto saneado para el repositorio.

Esto acredita la salud y recuperación del proceso/BD y la ausencia explícita
del catálogo. Al estar las tablas de negocio vacías, **no** acredita conservación
de recibos poblados, fotografías, selección, unión/split ni drenaje real del
outbox del monolito. Tampoco acredita HTTP municipal/AEMET, frescura, cuota real,
RS256 del recorrido de usuario ni el consumidor del panel de Javier.

Esos casos siguen en el [runbook integrado](validacion-despliegue.md). Las
comprobaciones sin proveedores no satisfacen por sí solas F4 ni la puerta de #389.
