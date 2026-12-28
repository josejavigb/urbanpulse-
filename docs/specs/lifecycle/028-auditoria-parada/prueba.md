# Prueba · 028 · Seguir funcionando con la auditoría parada

Spec: [spec.md](spec.md) · Plan: [plan.md](plan.md) · Guion: [prueba.mjs](prueba.mjs) · Entorno: [prueba.compose.yml](prueba.compose.yml)

## Resultado

**Con el servicio de auditoría parado, la aplicación siguió funcionando. Al volver, no faltó ni se repitió ningún registro.** Hecha el 28 de diciembre de 2026.

| Criterio | Qué se comprobó | Resultado |
|---|---|---|
| 1 | Con el servicio parado, 50 altas y 50 validaciones | Las 100 responden bien |
| 2 | Dónde quedan esas acciones | Las 100 en `audit_logs` y pendientes de enviar; ninguna en el servicio |
| 3 | La aplicación se corta de golpe y vuelve a arrancar | Siguen pendientes las mismas 100 |
| 4 | El servicio vuelve | Los pendientes llegan a cero solos, en 53 s |
| 5 | Qué ha llegado | Exactamente las 100 que estaban pendientes |
| 6 | Los dos registros completos, con `audit-compare` | Sin diferencias |
| 7 | Las tablas resumen | Cuadran con las 120 altas y las 120 validaciones de toda la prueba |

Son 120 y no 100 porque cuentan también 20 incidencias de calentamiento y 50 con el servicio en marcha.

## Cuánto tarda en ponerse al día

**53 s**, desde que el servicio está listo hasta que no queda ningún envío pendiente. Una ejecución anterior, el mismo día, tardó 52 s.

La aplicación reenvía cada 15 s y espera 30 s entre dos intentos del mismo evento. Por eso no es inmediato.

## Cuánto tardan las acciones

Con el servicio parado, crear y validar no tardaron más:

| Acción | Veces | Mediana (ms) | p95 (ms) | Máximo (ms) |
|---|---|---|---|---|
| Crear, auditoría en marcha | 50 | 12,2 | 18,0 | 23,0 |
| Crear, auditoría parada | 50 | 9,7 | 14,0 | 14,7 |
| Validar, auditoría en marcha | 50 | 16,1 | 21,4 | 27,3 |
| Validar, auditoría parada | 50 | 12,7 | 19,8 | 22,5 |

**No demuestra que la aplicación vaya más rápido sin auditoría.** La fase con el servicio parado va siempre la segunda, con la aplicación más caliente. Son cifras orientativas, sin límite (decisión 7 de la spec).

## La prueba sabe fallar

Se estropeó a propósito de tres formas. Las tres veces terminó con 1 y dijo qué fallaba:

| Qué se estropeó | Qué falló |
|---|---|
| Borrar un envío pendiente | Criterios 5, 6 y 7: falta un registro |
| Sumar 1 a una fila de `activity_by_day` | Criterio 7: una validación de más |
| No parar el servicio | Criterios 2, 3 y 5: no hay nada pendiente |

## Cómo repetirla

Hace falta Docker en marcha, Node y el puerto 29080 libre. Desde la raíz del repositorio:

```bash
node docs/specs/lifecycle/028-auditoria-parada/prueba.mjs
```

- **Tarda unos 2 minutos**, y más la primera vez, porque construye las imágenes.
- **Termina con** 0 si todo va bien, 1 si falla alguna comprobación y 70 si no puede acabar o quitar sus contenedores.
- **No toca el entorno de desarrollo.** Crea sus propias incidencias en bases nuevas.
- **Quita sus contenedores y conserva sus dos volúmenes**, también con Ctrl+C. Al final dice cómo se llaman.

## Dónde se hizo

Portátil con Windows 11, Intel i7-12650H (16 hilos) y 16 GB de memoria. Docker Desktop 4.46 con 16 hilos y 8 GB, y Node 24. Sin otras pruebas en marcha.

Sobre el código de `develop` del 28 de diciembre de 2026, con las acciones por rol (spec `lifecycle/023`) ya integradas.
