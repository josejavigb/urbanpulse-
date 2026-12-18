---
name: backend-module
description: "Convenciones para escribir código backend en UrbanPulse (Spring Boot): estructura de paquetes por módulos de dominio, propiedad por bloque, DTO, controladores REST, errores ProblemDetail, eventos, esquema de BD y permisos. Úsala al crear o modificar clases Java en src/main/java."
---

# Backend: cómo escribir código en un bloque

Antes de empezar, mira "Decisiones" y "Estado de implantación" en `AGENTS.md`. **Vigentes:** los `accepted` de esa lista; los que más se usan aquí son ADR-0001 (seguridad), 0003 (módulos), 0004 (eventos), 0005 (Flyway), 0006 (geo), 0008 (API) y 0010 y 0028 (adjuntos). **Rechazada:** 0007 (Spring Security), así que no se aplica.

Flyway, Spring Modulith y Testcontainers ya están implantados (`AGENTS.md`, "Estado de implantación"): cada cambio de esquema va en una migración y `ModularityTests` verifica las fronteras entre módulos en el CI.

## Estructura de paquetes (ADR-0003)

```
com.urbanpulse.backend.<modulo>/        identity | incidents | lifecycle | search | urbancontext | shared
├── <Modulo>Service.java    API pública (paquete raíz): servicio de fachada, eventos y DTO que intercambia con otros módulos
├── web/                    controladores + DTO HTTP
└── domain/                 entidades, repositorios, lógica   (subpaquetes internos: los verifica Spring Modulith)
```

`shared` (errores ProblemDetail, `X-Request-ID`) lo mantiene P1, salvo `shared.geo`, que lo mantiene P5 (ADR-0006).

`incidents/` ya sigue esta estructura: úsalo como referencia. Ningún bloque reorganiza código ajeno.

## Reglas

1. **Propiedad:** otro bloque solo llama a tu `Service`. Nadie inyecta el `Repository` de otro bloque. No hay `@ManyToOne` hacia entidades de otro bloque: se guarda el id. Spring Modulith lo verifica en `ModularityTests`.
2. **Controlador fino:** valida (`@Valid`), llama al service y devuelve un DTO. Sin lógica de negocio.
3. **La lógica va en el dominio**, testeable sin Spring siempre que se pueda. Por ejemplo, las transiciones de estado son un método del enum, no un `if` en el controlador.
4. `@Transactional` va en el service, nunca en el controlador.
5. **Errores:** lanza excepciones de dominio que extienden `shared.DomainException` con su estado HTTP, un `code` en `MAYUSCULAS_SNAKE` y el mensaje (`IncidentNotFoundException`, `InvalidStatusTransitionException`). El manejador de P1 (`shared.web.ApiExceptionHandler`) las traduce a ProblemDetail. No uses `@ResponseStatus` ni construyas respuestas de error a mano. La validación (`@Valid` y restricciones en los parámetros) ya responde 422 `VALIDATION_ERROR` sin hacer nada más.
6. **Tipos:** instantes con `Instant` (UTC); distancias en metros con sufijo (`distanceMeters`). Nunca `double` para cantidades que necesiten precisión exacta.
7. **Geo:** una sola implementación compartida (ADR-0006).
8. **Permisos (spec `identity/005`):** cada acción protegida exige su rol **en el servicio**, al empezar, con `currentUserService.requireAnyRole(Role.OPERATOR, ...)`. Sin token responde 401, y sin ninguno de esos roles, 403 `FORBIDDEN`. Primero el rol y después si el recurso es del usuario. `ADMIN` no hereda nada: si una acción la puede hacer, ponlo en la lista. No crees 403 propios: usa `identity.ForbiddenException`. **Solo en los métodos que llegan desde una petición HTTP:** un método de la fachada que otro módulo llame desde un listener de eventos no tiene petición ni token, y `requireAnyRole` daría siempre 401. Si un mismo caso de uso se llama desde los dos sitios, separa el método del endpoint (con el rol) del método interno (sin él). Ejemplo en `references/examples.md`, sección 7.
9. **Eventos (ADR-0004, en propuesta; se sigue como convención):** se publican con `ApplicationEventPublisher` dentro de la transacción. Se consumen con `@ApplicationModuleListener` (después del commit y en su propia transacción). `@EnableAsync` está activo desde el PR #77, así que los listeners son asíncronos. El registro JDBC de publicaciones (PR #82) guarda cada evento pendiente y lo reenvía al arrancar y cada 15 s si su listener falló (spec `shared/004`), así que la entrega es al menos una vez: los listeners deben ser idempotentes. Cada publicación se borra al completarse. Para entregar a otro servicio, usa `shared.delivery.ServiceDeliveryClient` (ejemplo en `references/examples.md`, sección 9). **Auditoría (RF18, spec `identity/008`):** si tu acción es un cambio relevante, publica `shared.AuditableAction` en el servicio, dentro de la transacción (fuera de una, el evento se descarta sin avisar) y solo si la acción cambia algo; `identity` lo guarda. Acción y tipo en `MAYUSCULAS_SNAKE` con el prefijo del recurso (`INCIDENT_PRIORITY_CHANGED`, `INCIDENT`), y un detalle que lea una persona. No esperes que `identity` escuche tus eventos de dominio para auditar (formaría un ciclo entre módulos) ni crees eventos solo para la auditoría. Ejemplo en `references/examples.md`, sección 8.
10. **Esquema (ADR-0005):** migración nueva `V<yyyyMMddHHmm>__<modulo>_<desc>.sql`, sin editar nunca una migración ya integrada. Con `ddl-auto: validate`, la entidad y la migración deben coincidir: declara bien las columnas (`nullable`, `length`) y comprueba que la aplicación arranca. Para no equivocarte, genera el DDL de Hibernate y revísalo antes de copiarlo a la migración.
11. **Inyección por constructor**, con campos `final`. Sin `@Autowired` en campos.
12. **Logs** con SLF4J y contexto (`incidentId`). Nunca contraseñas, tokens ni datos personales innecesarios.

## Checklist al añadir un endpoint

- [ ] Ruta, método y códigos según la spec y el ADR-0008 (`/api/v1/...`, `201` + `Location` al crear)
- [ ] DTO `record` de petición y respuesta, con Bean Validation
- [ ] Control de rol
- [ ] Si es público (no pide token), `@SecurityRequirements` en el método del controlador. Sin nada, el contrato lo declara protegido con `bearerAuth` (spec `identity/007`)
- [ ] Test web: éxito, 422/400, 401, 403 y 404/409 si aplica (skill `testing`)
- [ ] Instantánea OpenAPI regenerada: `./mvnw -Dtest=OpenApiContractTest -DupdateSnapshot=true test`, y `docs/api/openapi.json` en el PR

Ejemplos de código: [references/examples.md](references/examples.md)
