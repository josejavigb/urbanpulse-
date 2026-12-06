---
status: proposed
date: 2026-12-06
---

# Aplicar una resiliencia común con Resilience4j en las llamadas a otros servicios

Derivado del [DD-001](../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (7.4, sección 8 y H-4). Complementa [0023](0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md), que fija cómo viajan los eventos; este ADR fija qué se hace cuando una llamada falla.

## Contexto

- El monolito llama a la auditoría y a los datos externos (ADR-0023), y el servicio de datos externos llama al Ayuntamiento y a la AEMET (DD-002). Cualquiera puede estar caído o lento.
- Atributos de calidad medibles (DD-001, secciones 4 y 10):
  - **RQ-04:** con un receptor que tarda 10 s, cada intento se corta a los 5 s de lectura, hay como mucho 3 intentos y la llamada termina antes de 15 s. La petición del usuario no espera.
  - **RQ-04:** con un `429` y `Retry-After`, se reintenta tras la espera indicada, sin pasar del plazo total.
  - **RQ-02:** con un receptor que falla 5 veces seguidas, el circuito se abre y las siguientes llamadas fallan al momento, sin llegar al receptor. Cinco eventos rechazados con `422` no lo abren.
- El temario usa Resilience4j para los cuatro mecanismos (*Retry*, *Circuit Breaker*, *Rate Limiter* y *Bulkhead*), y sus métricas salen por Actuator (DD-007).
- Restricción: la solución más sencilla que cumpla (RC-01). No está comprobado qué versión de Resilience4j funciona con Spring Boot 4 (H-4): el temario usa `resilience4j-spring-boot3`.

## Opciones consideradas

1. **Resilience4j** como librería común, solo en los proyectos que llaman a otro servicio.
2. Reintentos y tiempos de espera escritos a mano en cada cliente HTTP. Sin dependencia nueva, pero cada servicio lo haría a su manera y sin métricas comunes.
3. Solo lo que trae Spring Framework 7 (`@Retryable` y `@ConcurrencyLimit`). Sin librería nueva, pero sin *Circuit Breaker*.
4. Nada más que el reenvío periódico del registro de eventos (ADR-0023). Lo más sencillo, pero no corta las llamadas lentas ni deja de llamar a un receptor caído.

## Decisión

Opción 1, con la 3 como alternativa si falla H-4.

- **Dónde:** en el monolito y en el servicio de datos externos. El de auditoría solo recibe y no llama a nadie, así que no la lleva.
- **Tiempos de espera** en las llamadas entre servicios, configurables por variable de entorno:
  - por intento, 2 s para conectar y 5 s para leer;
  - por llamada, un plazo total de 15 s, que corta aunque falten intentos.

  El cliente municipal que ya existe (3 s y 5 s) no cambia (DD-002).
- ***Retry*** (comprometido):
  - **Qué reintenta:** solo las llamadas HTTP salientes idempotentes, entre servicios y a proveedores externos.
  - **Cuántas veces:** como mucho 3 intentos, con esperas crecientes de 0,5 s y 1 s y un *jitter* del ±25 %.
  - **Ante qué errores:** errores de red, 5xx, `408` y `429`. Con `429` respeta `Retry-After` dentro del plazo total.
  - **Excepción:** la escritura de adjuntos en el almacén de imágenes no se reintenta de forma automática (DD-005, 7.4).
- ***Circuit Breaker*** (comprometido):
  - **Dónde:** uno por servicio o proveedor al que se llama: auditoría y datos externos desde el monolito; Ayuntamiento y AEMET desde el servicio de datos externos. Para el almacén de imágenes lo decide el DD-005, que propone empezar sin él.
  - **Configuración de partida:** ventana de 10 llamadas; se abre con un 50 % de fallos a partir de 5 llamadas; 10 s abierto y 2 llamadas de prueba.
  - **Qué cuenta como fallo:** errores de red, tiempos de espera (también `408`), `429`, 5xx y los `401` o `403` de la clave de servicio. Un evento rechazado por no ser válido (cualquier otro `4xx`) no cuenta: va a la tabla de eventos fallidos (ADR-0023).
  - **Con el circuito abierto:** la publicación queda pendiente y la recoge el reenvío periódico.
- ***Rate Limiter*** y ***Bulkhead*** (condicionados): solo si la cuota de la AEMET (DD-002) o la medición de las subidas al almacén de imágenes (DD-005) los piden, con la configuración que fije ese DD. El *Rate Limiter* a la entrada de nuestra API queda fuera de esta iteración.
- **Métricas:** las de Resilience4j por Actuator, con la alerta de circuito abierto del DD-007.
- **Si falla H-4** (no hay versión que funcione con Spring Boot 4): los reintentos se hacen con `@Retryable` y el límite de concurrencia con `@ConcurrencyLimit`, de Spring Framework 7. Se pierde el *Circuit Breaker*; entre servicios cubre su papel el reenvío periódico del registro de eventos. Este ADR se actualiza con el resultado antes de aceptarse.

## Consecuencias

- (+) Mecanismos probados y con métricas, iguales en los dos proyectos, sin escribirlos a mano.
- (+) Un receptor caído no recibe una avalancha de reintentos.
- (−) Una dependencia nueva en dos proyectos, con su configuración.
- (−) Valores de partida sin medir: se ajustan con la medición del DD-007.
- Criterio para revisar la decisión: si la medición muestra que los tiempos o el umbral del circuito no cumplen el SLO de 60 s de entrega (DD-007), se cambian los valores. Si Resilience4j no sirve con Spring Boot 4, se aplica la alternativa de H-4.

## Verificación

- **H-4:** prueba de concepto en el paso 1 del DD-001 (Nacho). Su resultado se anota en este ADR.
- Las pruebas de integración de RQ-04 y RQ-02 del DD-001 (sección 10): receptor lento, `429` con `Retry-After`, cinco fallos seguidos con el circuito abierto, y cinco `422` sin abrirlo.
- Las métricas de Resilience4j en Prometheus (DD-007).
