---
estado: implementada        # borrador | aprobada | implementada
modulo: lifecycle       # identity | incidents | lifecycle | search | urbancontext | frontend
rf: [RF12]
autor: Jose Javier
fecha: 2026-12-21
---

# 021 · Máximo de cierres por ejecución

Issue: #384 · Deuda: [D-L23](../deuda-tecnica.md) · Amplía la [spec 017](../017-plazo-de-cierre-por-categoria/spec.md), decisiones 9 y 12

## Objetivo

Que ninguna ejecución del cierre automático pueda encadenar cierres sin límite. Hoy, si el `ADMIN` acorta el plazo de una categoría grande, la siguiente ejecución cierra de golpe todo el atraso: hasta unos 7 minutos con «Limpieza viaria».

## Alcance

- Incluye: un máximo de cierres por ejecución de `AutoCloseTask`, configurable. Lo que no cabe se cierra en las ejecuciones siguientes.
- Fuera de alcance: cambiar los plazos, la hora de la tarea, la consulta de candidatas o la forma de cerrar cada incidencia.

## Situación actual

- Acortar un plazo no lanza la tarea. El plazo nuevo se aplica en la siguiente ejecución programada, a las 03:00 por defecto.
- La tarea recorre todas las candidatas (las que llevan resueltas el tiempo suficiente para necesitar un aviso o un cierre), de la resuelta hace más tiempo a la más reciente. Cada cierre va en su propia transacción.
- El coste está en los cierres: unos 54 por segundo, según la [medición de la spec 017](../017-plazo-de-cierre-por-categoria/medicion.md).

| Caso (base de 1.000.000) | Cierres | Duración sin máximo | Origen |
|---|---:|---:|---|
| Día a día | 432 | 24 s | Medido |
| Acortar el plazo de «Limpieza viaria», peor caso | 24.015 | unos 7 min | Calculado: 24.015 / 54 |
| Primer despliegue con atrasos | 74.905 | 22 min 57 s | Medido |

## Decisiones

1. **Un máximo de cierres por ejecución.** Al alcanzarlo, si quedan candidatas, la tarea termina. Las pendientes siguen en `RESOLVED`, así que la siguiente ejecución las vuelve a encontrar sin guardar nada.
2. **Vale para todas las ejecuciones**, no solo para la que sigue a un cambio de plazo. Distinguirlas exigiría guardar qué cambió y cuándo. En el día a día no se nota: 432 cierres quedan muy por debajo del máximo.
3. **10.000 por defecto**, con `urbanpulse.lifecycle.auto-close-max-per-run`. Son unos 3 minutos y 20 segundos: 185 s de cierres más los 14 s que cuesta consultar y revisar las demás candidatas del día a día. Queda por debajo de los 5 minutos que la spec 017 fija para una ejecución normal.

   | Máximo | Duración aproximada | Noches para «Limpieza viaria» | Noches para el primer despliegue |
   |---:|---:|---:|---:|
   | 5.000 | 1 min 50 s | 5 | 15 |
   | **10.000** | **3 min 20 s** | **3** | **8** |
   | 15.000 | 4 min 50 s | 2 | 5 |

   Las noches cuentan solo el atraso inicial, sin las incidencias que venzan mientras tanto.

4. **Solo cuentan los cierres hechos.** Un aviso, un 409 o un fallo no gastan cupo. Si lo gastaran, unas pocas incidencias que fallan siempre, al ser las más antiguas, podrían bloquear a las demás cada noche.
5. **Se mantiene el orden:** primero la resuelta hace más tiempo. El atraso avanza cada noche.
6. **Al llegar al máximo también se dejan de enviar avisos** esa noche. Es una limitación aceptada: ver [Limitación conocida](#limitación-conocida).
7. **Queda en el log.** Si la tarea se corta, una línea dice el máximo y cuántas candidatas quedan sin revisar. La línea de resumen actual no cambia.
8. **El máximo es 1 o más.** Con 0 o un valor negativo la aplicación no arranca, como con las otras propiedades de la tarea. Para desactivar el cierre ya está `auto-close-cron: "-"`.

### Alternativas descartadas

| Alternativa | Por qué no |
|---|---|
| Medir la ejecución y dejarla como está | No toca el código de producción, pero hay que restaurar y preparar la base de 1.000.000. Además, no basta: el cálculo ya da más de 5 minutos, y la cifra solo valdría para ese volumen y esa máquina. El máximo cuesta unas pocas líneas y acota cualquier caso |
| Seguir revisando candidatas tras el máximo, solo para avisar | Ningún aviso se retrasaría, pero revisar cada una cuesta unos 8 ms (14,1 s con 1.686). Con las 65.000 que sobrarían en el primer despliegue serían casi 9 minutos más, y la ejecución dejaría de estar acotada |
| Máximo de tiempo en lugar de cierres | Acota mejor la duración en una máquina lenta, pero el número de cierres deja de ser predecible. D-L23 pide un máximo de cierres |
| Límite en la consulta SQL | Limitaría candidatas, no cierres: las que aún no vencen, si son las más antiguas, ocuparían el cupo cada noche |

## Limitación conocida

Las incidencias que vencen mientras dura un atraso pueden cerrarse sin el aviso previo al ciudadano.

- **Por qué:** las que están a punto de vencer son las más recientes, así que quedan al final y no se revisan las noches que llegan al máximo. Reciben el aviso en una ejecución posterior, salvo que su plazo haya vencido antes.
- **Por qué se acepta:** la spec 017 ya cierra sin aviso previo la incidencia que ya toca cerrar (criterio 18). El ciudadano recibe igualmente el aviso de "cerrada".
- **Cuántas:** con unos 432 vencimientos al día, serían cientos en el atraso de «Limpieza viaria» y unos miles en el del primer despliegue. Es una estimación, no una medida.
- **Cuándo ocurre:** solo si una ejecución llega al máximo. En el día a día no pasa.

## Criterios de aceptación

1. Dado un máximo de 2 y tres incidencias con el plazo vencido, cuando se ejecuta la tarea, entonces se cierran las dos resueltas hace más tiempo y la tercera sigue en `RESOLVED`. *Unitario e integración.*
2. Dado el caso anterior, cuando la tarea se ejecuta otra vez, entonces se cierra la tercera. *Integración.*
3. Dado un máximo de 2 y tres candidatas vencidas, de las que la primera falla o responde 409, cuando se ejecuta la tarea, entonces se cierran las otras dos. *Unitario.*
4. Dado un máximo de 1, una candidata en ventana de aviso y, después, una vencida, cuando se ejecuta la tarea, entonces se avisa a la primera y se cierra la segunda: el aviso no gasta cupo. *Unitario.*
5. Dado un máximo de 1, una candidata vencida y, después, una en ventana de aviso, cuando se ejecuta la tarea, entonces se cierra la primera y la segunda no recibe aviso en esa ejecución. *Unitario.*
6. Dado que la tarea se corta por el máximo, cuando termina, entonces el log dice el máximo y cuántas candidatas quedan sin revisar. Si hay tantas vencidas como el máximo y ninguna candidata más, esa línea no aparece. *Unitario.*
7. Dado un máximo de 0 o negativo, cuando arranca la aplicación, entonces falla y el mensaje nombra `auto-close-max-per-run`. *Arranque.*
8. Los tests de las specs 006 y 017 siguen en verde, sin más cambios que el parámetro o la propiedad nuevos.

## Contrato (ADR-0008)

No cambia.

## Eventos (ADR-0004)

No cambian. Cada cierre publica lo mismo que hoy.

## Datos (ADR-0005)

Sin migraciones. Propiedad nueva en `application.yml`: `urbanpulse.lifecycle.auto-close-max-per-run: ${URBANPULSE_AUTO_CLOSE_MAX_PER_RUN:10000}`, documentada en `docs/deployment.md`.

## Impacto en otros módulos

Ninguno.

## Supuestos

1. `[INFERIDO]` El ritmo de 54 cierres por segundo se midió en un portátil. En AWS puede ser otro: por eso el máximo se configura sin tocar el código.
2. `[CONFIRMADO]` Es aceptable que un atraso tarde varias noches en cerrarse: mientras tanto, la incidencia sigue resuelta y el ciudadano aún puede confirmarla o reabrirla.
3. `[INFERIDO]` El máximo es por ejecución y por instancia. Con varias instancias, cada una lleva su propia cuenta.

## Preguntas abiertas

Ninguna.
