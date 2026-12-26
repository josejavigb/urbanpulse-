# Ejemplos de tests (referencia)

Se omiten los imports. Spring Boot 4 movió las anotaciones de test a módulos propios (por ejemplo, `@WebMvcTest` necesita el starter de test de webmvc), así que deja que el IDE los resuelva. Para mocks de beans se usa `@MockitoBean`; `@MockBean` ya no existe.

## Unitario: tabla de transiciones (lógica pura, sin Spring)

```java
class IncidentStatusTest {

    @ParameterizedTest(name = "{0} → {1} permitido={2}")
    @CsvSource({
        "REPORTED,VALIDATED,true",
        "REPORTED,REJECTED,true",
        "REPORTED,ASSIGNED,false",
        "VALIDATED,ASSIGNED,true",
        "RESOLVED,REOPENED,true",
        "CLOSED,REOPENED,false",
        "REJECTED,VALIDATED,false"
    })
    void canTransitionTo_followsLifecycle(IncidentStatus from, IncidentStatus to, boolean allowed) {
        assertThat(from.canTransitionTo(to)).isEqualTo(allowed);
    }
}
```

## Unitario: `shared.geo` (ADR-0006)

```java
class GeoDistanceTest {

    @Test
    void distance_toItself_isZero() {
        GeoPoint p = new GeoPoint(36.7213, -4.4214);
        assertThat(GeoDistance.distanceMeters(p, p)).isZero();
    }

    @Test
    void distance_isSymmetric() {
        GeoPoint a = new GeoPoint(36.7213, -4.4214), b = new GeoPoint(36.7196, -4.4200);
        assertThat(GeoDistance.distanceMeters(a, b)).isEqualTo(GeoDistance.distanceMeters(b, a));
    }

    @Test
    void oneDegreeOfLatitude_isAbout111195Meters() {
        double d = GeoDistance.distanceMeters(new GeoPoint(36.0, -4.4), new GeoPoint(37.0, -4.4));
        assertThat(d).isCloseTo(111_195.0, within(1.0));
    }
}
```

> **Cálculo para revisar:** sobre un meridiano, Δλ = 0, así que Haversine se reduce a `d = R · Δφ`. Con `R = 6 371 008,8 m` y `Δφ = 1° = π/180 rad`, sale `d ≈ 111 194,9 m`. Por eso la tolerancia de 1 m.

## Web: códigos HTTP, ProblemDetail y seguridad

**Cómo se prueba hoy (ADR-0001, specs `identity/003` e `identity/005`):**

- **Usuario actual:** simula `CurrentUserService` con `@MockitoBean` y `when(currentUserService.currentUserId()).thenReturn(...)`. Así lo hacen los tests de `incidents`.
- **401:** haz que el mock lance `new UnauthenticatedException()` y comprueba `status().isUnauthorized()` y `jsonPath("$.code").value("UNAUTHENTICATED")`. Un test de punta a punta puede iniciar sesión con `POST /api/v1/auth/login` y enviar `Authorization: Bearer <token>`.
- **403:** con el mock, `doThrow(new ForbiddenException()).when(currentUserService).requireAnyRole(Role.OPERATOR)`, y comprueba `status().isForbidden()` y `jsonPath("$.code").value("FORBIDDEN")`. Sin configurar, el mock deja pasar `requireAnyRole`, así que los tests que no prueban permisos no cambian. De punta a punta, envía el token de un usuario con un rol que no vale.
- **Que no se olvide la comprobación:** como el mock deja pasar `requireAnyRole`, un servicio que se olvide de llamarlo seguiría en verde. En el test del servicio, comprueba que lo llama: `verify(currentUserService).requireAnyRole(Role.OPERATOR)`.
- **Si tu servicio decide según `currentUserRoles()`** (por ejemplo, mirar la propiedad solo si es `CITIZEN`), configúralo en el test: sin configurar, el mock devuelve un conjunto vacío.
- **Cada acción protegida** tiene al menos tres tests: sin token (401), con un rol que no vale (403) y con el rol correcto (2xx).

Ejemplo con la forma de `lifecycle/web/IncidentLifecycleControllerTest`. El controlador no comprueba roles: lo hace el servicio, así que el test web simula el servicio y le hace lanzar la excepción.

```java
@WebMvcTest(IncidentLifecycleController.class)
class IncidentLifecycleControllerTest {

    @Autowired MockMvc mvc;
    @MockitoBean StatusChangeService statusChanges;

    @Test
    void validate_withoutSession_returns401() throws Exception {
        when(statusChanges.validate(7L, "Datos completos")).thenThrow(new UnauthenticatedException());

        mvc.perform(post("/api/v1/incidents/7:validate")
                .contentType(APPLICATION_JSON).content("{\"reason\":\"Datos completos\"}"))
           .andExpect(status().isUnauthorized())
           .andExpect(jsonPath("$.code").value("UNAUTHENTICATED"));
    }

    @Test
    void validate_withoutTheRole_returns403() throws Exception {
        when(statusChanges.validate(7L, "Datos completos")).thenThrow(new ForbiddenException());

        mvc.perform(post("/api/v1/incidents/7:validate")
                .contentType(APPLICATION_JSON).content("{\"reason\":\"Datos completos\"}"))
           .andExpect(status().isForbidden())
           .andExpect(jsonPath("$.code").value("FORBIDDEN"));
    }

    @Test
    void reject_withBlankReason_returns422WithoutCallingTheService() throws Exception {
        mvc.perform(post("/api/v1/incidents/7:reject")
                .contentType(APPLICATION_JSON).content("{\"reason\":\"\"}"))
           .andExpect(status().is(422))
           .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
           .andExpect(jsonPath("$.errors[0].field").value("reason"));

        verifyNoInteractions(statusChanges);
    }
}
```

Que el servicio llama a `requireAnyRole` se prueba en el test del servicio, con `verify(currentUserService).requireAnyRole(Role.OPERATOR)`.

El manejador de errores de `shared` y el filtro de `X-Request-ID` sí los carga `@WebMvcTest` sin configurar nada (spec `identity/002`): cualquier test web ya ve el ProblemDetail definitivo, con `code` y `requestId`.

## Integración: base de datos real y eventos

Se usa `@ApplicationModuleTest` y `Scenario` de Spring Modulith (ADR-0003), con un PostgreSQL de Testcontainers. Para no levantar un contenedor por clase, reutiliza el de `TestcontainersConfiguration` con `@Import(TestcontainersConfiguration.class)` en lugar de declarar uno propio como en este ejemplo.

```java
@ApplicationModuleTest            // arranca solo el módulo incidents (y sus dependencias)
@Testcontainers
class IncidentsModuleIntegrationTest {   // sufijo *Test: lo ejecuta Surefire sin configurar Failsafe

    @Container @ServiceConnection
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:16");

    @Autowired IncidentService incidents;

    @Test
    void create_publishesIncidentCreated(Scenario scenario) {
        scenario.stimulate(() -> incidents.create(sampleCommand()))
                .andWaitForEventOfType(IncidentCreated.class)
                .toArriveAndVerify(event -> assertThat(event.incidentId()).isNotNull());
    }
}
```

En Testcontainers 2.x, `PostgreSQLContainer` está en `org.testcontainers.postgresql` y ya no es genérica, por eso aquí se usa sin `<?>`. Si todos los tests de integración comparten contenedor, extráelo a una clase base o a un `@TestConfiguration`, para no repetirlo en cada test.

## Arquitectura: fronteras de módulos (ADR-0003)

Ya existe en `src/test/java/com/urbanpulse/backend/ModularityTests.java` y se ejecuta en el CI: no hace falta escribir otro. Es así:

```java
class ModularityTests {

    private final ApplicationModules modules = ApplicationModules.of(BackendApplication.class);

    @Test
    void modules_currentStructure_respectBoundaries() {
        modules.verify();   // falla si un módulo usa internos de otro o hay ciclos
    }

    @Test
    void modules_currentStructure_includeIncidents() {
        assertThat(modules.getModuleByName("incidents")).isPresent();
    }
}
```

## Contrato: instantánea OpenAPI (ADR-0008)

Ya existe: `OpenApiContractTest`, en el paquete raíz de los tests (spec `identity/007`). No escribas otro. Compara `/v3/api-docs` con `docs/api/openapi.json` usando `OpenApiSnapshot`:

```java
OpenApiSnapshot.verify(Path.of("docs/api/openapi.json"), actual, Boolean.getBoolean("updateSnapshot"));
```

- Compara por contenido con JSONAssert (`STRICT`): el formato del fichero no importa, y el mensaje dice la ruta JSON de cada diferencia.
- Sin el fichero, **falla**: no lo crea por su cuenta, para que el CI no quede en verde sin comprobar nada.
- Con `-DupdateSnapshot=true`, lo reescribe con las claves ordenadas, sangría de 2 espacios y LF.
- Si tu PR cambia la API, regenera y sube el fichero. Si choca con otro PR, trae `develop` y regenera: no lo resuelvas a mano (`docs/api/README.md`).

## Regresión

```java
@Tag("regression")
@Test
void list_withSameCreatedAt_doesNotRepeatItemsAcrossPages() { ... }   // bug: el cursor repetía elementos
```

## Frontend: pantalla con la API simulada (Vitest + Testing Library + MSW)

Esqueleto de la **forma**. Vitest, Testing Library y MSW ya están instalados (ADR-0012). Para montar la aplicación con un rol, usa `renderApp(ruta, rol)` y, para la API simulada, `startApiServer()`, los dos en `frontend/src/test/`.

```tsx
// <pantalla>.test.tsx
import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { http, HttpResponse } from 'msw';
import { setupServer } from 'msw/node';
import { it, expect, beforeAll, afterAll } from 'vitest';

const server = setupServer(
  http.post('/api/v1/incidents', () =>
    HttpResponse.json({ id: 1, status: 'REPORTED' }, { status: 201 })),
);
beforeAll(() => server.listen());
afterAll(() => server.close());

it('muestra confirmación tras enviar el reporte', async () => {
  render(<ReportIncidentForm />);
  await userEvent.type(screen.getByLabelText('Título'), 'Farola rota');
  await userEvent.click(screen.getByText('Enviar'));
  expect(await screen.findByText('Incidencia registrada')).toBeTruthy();
});
```
