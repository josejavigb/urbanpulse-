---
status: accepted
date: 2026-10-29
---

# Añadir el correo como segundo canal de notificaciones con Spring Mail por SMTP

## Contexto

- RF14 pide notificar "mediante canales configurables". Hoy solo existe el aviso dentro de la app (spec `lifecycle/003`, #107): con un único canal, el requisito queda cubierto a medias.
- `AGENTS.md` deja hoy el correo fuera de la v1, y `workspace.dsl` dibuja el servicio de correo con el tag `Futuro`. Añadirlo es un **cambio de alcance** que el equipo tiene que aceptar.
- El enunciado pide la solución más sencilla que cumpla los atributos de calidad, y `AGENTS.md` prohíbe colas, brokers o servicios nuevos sin un ADR aprobado.
- Las notificaciones ya se crean en listeners asíncronos después del commit (ADR-0004). Un fallo del aviso no revierte la acción que lo provoca (spec `lifecycle/003`, criterio 5). El correo tiene que mantener esa garantía.
- Más adelante desplegaremos en AWS. El código no puede depender de un proveedor de correo concreto.
- Las credenciales del servidor de correo son secretos: nunca en el repositorio ni en los logs.

## Opciones consideradas

1. Un solo canal, la app. No cumple "canales configurables".
2. Correo con Spring Mail (`JavaMailSender`) por SMTP configurable, y Mailpit en `docker-compose` para desarrollo y pruebas locales.
3. Un servicio externo de correo con su SDK (SendGrid, Amazon SES por API…). Tecnología nueva sin justificar en la v1, y ata el código a un proveedor.
4. Una cola o un broker para el envío (RabbitMQ, SQS…). `AGENTS.md` lo prohíbe sin un problema medido, y con un solo intento de envío no hace falta.

## Decisión

Opción 2.

- Dependencia nueva: `spring-boot-starter-mail`. El envío usa `JavaMailSender` y nada específico de un proveedor.
- La conexión SMTP se configura **solo con variables de entorno**: host, puerto, usuario y contraseña (`SPRING_MAIL_HOST`, `SPRING_MAIL_PORT`, `SPRING_MAIL_USERNAME`, `SPRING_MAIL_PASSWORD`), más la dirección del remitente. Nunca en el repositorio ni en los logs. Los logs llevan el id de la notificación, no la dirección de correo.
- **Mailpit** entra en `docker-compose` solo para desarrollo y pruebas locales: recibe el SMTP y muestra los correos en su interfaz web. **No envía nada real.**
- En AWS, el mismo código apunta a un SMTP gestionado (por ejemplo, Amazon SES por SMTP) cambiando solo las variables de entorno.
- El correo se envía en un listener asíncrono, **después del commit** de la notificación (ADR-0004). Un fallo de envío no bloquea ni revierte la acción que lo provoca ni la notificación en la app.
- **Un solo intento de envío.** Si falla, la entrega queda en `FAILED`. Los reintentos quedan como deuda técnica de `lifecycle`.
- Lo construye P3 (`lifecycle`). P1 (`identity`) da el correo de un usuario con un método público de su fachada (spec `lifecycle/005`).
- Cuando el equipo acepte este ADR, se actualizan `AGENTS.md` (alcance de la v1), `.agents/context/domain.md` (RF14), `workspace.dsl` (sin el tag `Futuro` en el servicio de correo y sus relaciones) y `docs/deployment.md` (Mailpit).

## Consecuencias

- (+) RF14 queda cubierto con dos canales: la app y el correo.
- (+) Pasar a un SMTP gestionado en AWS es cambiar la configuración, sin tocar el código.
- (+) Sin colas ni brokers: el envío reutiliza los listeners asíncronos de ADR-0004.
- (−) Una dependencia nueva (`spring-boot-starter-mail`) y un servicio nuevo en `docker-compose` (Mailpit).
- (−) Con un solo intento, un correo que falla no se reenvía: queda en `FAILED` y el aviso en la app es la única garantía.
- (−) Hasta que entre el registro de publicaciones de la #82 (D-L10), si la aplicación se para justo después de la notificación, el correo no se envía.
- Criterio para revisar la decisión: si los correos en `FAILED` dejan de ser casos aislados, se añaden reintentos (deuda de `lifecycle`) antes de plantear una cola.

## Verificación

Tests de `lifecycle` (spec `lifecycle/005`), con `JavaMailSender` simulado:

- Con la preferencia activada, una notificación nueva envía un correo al usuario con el mensaje, y la entrega queda en `SENT`.
- Con la preferencia desactivada, no se llama a `JavaMailSender`.
- Si `JavaMailSender` lanza una excepción, la entrega queda en `FAILED`, la notificación en la app se mantiene, la acción confirmada no se revierte y no se reintenta.
- Un evento repetido no envía el correo dos veces.

Prueba manual con el perfil `dev`: el correo aparece en la interfaz de Mailpit.

## Aceptación

Aceptado el 2026-10-30 (issue #12): el equipo decidió en la reunión de ese día meter el correo en la v1.

- Se actualizan `AGENTS.md` (alcance de la v1), `.agents/context/domain.md` (RF14) y `workspace.dsl` (el servicio de correo y sus relaciones dejan de llevar el tag `Futuro`).
- Mailpit entra en `docker-compose` y en `docs/deployment.md` con la implementación de la spec `lifecycle/005`.
- El correo de un usuario lo da `identity` con un método nuevo de su fachada (issue #121).
