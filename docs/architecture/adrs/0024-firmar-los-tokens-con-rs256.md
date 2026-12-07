---
status: proposed
date: 2026-12-06
---

# Firmar los tokens con RS256 y verificarlos con la clave pública en cada servicio

Derivado del [DD-001](../../design-docs/DD-001-arquitectura-segunda-iteracion.md) (6.3 y 7.5). Modifica [0001](0001-arquitectura-base-y-stack-tecnologico.md) solo en la firma del token: el JWT sigue siendo manual con `jjwt` y sin Spring Security ([0007](0007-autenticacion-jwt-con-spring-security.md) sigue rechazado).

## Contexto

- Hoy `identity` emite un JWT **HS256** de 1 h, con `sub` (id del usuario) y `roles`, firmado con el secreto de `JWT_SECRET` (spec `identity/003`). Quien tiene ese secreto puede **emitir** tokens, también de `ADMIN`.
- Con los servicios de ADR-0022, el panel de auditoría (y cualquier ruta pública futura de otro servicio) tiene que comprobar quién llama y con qué rol, sin preguntar a `identity` en cada petición.
- Criterio medible (DD-001, 7.5): un servicio que no es `identity` puede verificar un token, pero no fabricar uno válido; con un token de otro rol, 403; sin token o con uno no válido, 401.
- Restricciones: sin Spring Security (ADR-0007 rechazado), la solución más sencilla que cumpla (RC-01) y sin pasarela (N3).

## Opciones consideradas

1. Cada servicio valida el mismo JWT con el **secreto compartido** (HS256, como hoy). Ningún cambio en `identity`, pero el secreto llega a tres procesos y cualquiera de ellos podría emitir un token de `ADMIN`.
2. **`identity` firma con una clave privada (RS256) y los servicios solo tienen la pública.** Cambio pequeño en `identity`; un servicio comprometido no puede crear tokens.
3. Una **pasarela** delante que valida el token y reenvía. Un solo punto de control, pero una pieza más y un punto único de fallo.

## Decisión

Opción 2.

- **Emisión:** `identity` sigue siendo el único que emite tokens. Los firma con **RS256** (`Jwts.SIG.RS256` de `jjwt`), con la misma duración (1 h) y los mismos datos: `sub` y `roles`. El rol `AUDITOR` ([ADR-0021](0021-rol-auditor-de-solo-lectura.md), propuesto) es un valor más de `roles`.
- **Claves:** un par RSA de 2048 bits.
  - La **privada** solo la tiene el monolito, en la variable de entorno `JWT_PRIVATE_KEY`.
  - La **pública**, en `JWT_PUBLIC_KEY`, la tienen el monolito y cada servicio que verifique tokens.
  - Las dos sustituyen a `JWT_SECRET`. Como hoy, sin ellas la aplicación no arranca. Nunca van en el repositorio ni en los logs.
  - El formato exacto (PEM o Base64 en una línea, para que quepa en `.env`) y cómo generarlas con `openssl` los fija la spec de implantación, en `docs/development.md`.
- **Verificación en cada servicio:** comprueba la firma con la clave pública y la caducidad. El rol se comprueba en el servicio, como hoy con `requireAnyRole` (spec `identity/005`): sin token o con uno no válido, 401; sin el rol, 403 `FORBIDDEN`. El código de verificación se copia en cada servicio (ADR-0022).
- **Tests:** generan un par de claves en memoria. No hay claves de prueba en el repositorio.
- **Rotación:** una sola clave activa. Cambiarla es generar un par nuevo, actualizar las variables y reiniciar; los tokens anteriores dejan de valer (como mucho, una hora de sesión).
- **Llamadas entre servicios:** no usan el token del usuario, sino la clave de servicio de [ADR-0023](0023-comunicar-servicios-por-http-desde-el-registro-de-eventos.md).

## Consecuencias

- (+) Un servicio comprometido, o quien lea su configuración, no puede fabricar un token de `ADMIN`.
- (+) Cada servicio verifica los tokens por su cuenta, sin llamar a `identity`.
- (−) Hay que generar, guardar y repartir un par de claves, y cambiar la configuración local y del CI.
- (−) Al desplegar el cambio, los tokens emitidos antes dejan de valer: los usuarios vuelven a entrar (como mucho, una hora de sesión).
- (−) Sin rotación sin cortes: cambiar la clave cierra todas las sesiones.
- Criterio para revisar la decisión: si al desplegar en AWS hace falta rotar las claves sin cerrar sesiones, se añade el identificador de clave (`kid`) con un ADR nuevo.

## Verificación

- Test unitario de `JwtTokenService`: un token firmado con la clave privada se valida con la pública; uno firmado con otra clave, o con HS256 y el antiguo secreto, se rechaza; uno caducado se rechaza.
- Test web en cada servicio con rutas protegidas: con el rol permitido, 200; con otro rol, 403; sin token o con uno no válido, 401.
- Revisión de la configuración: solo el monolito tiene `JWT_PRIVATE_KEY`.
