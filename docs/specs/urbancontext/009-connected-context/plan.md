# Plan · 009 · Contexto conectado

- [x] Combinar dependencia #66 en rama aislada sin conflictos ni cambios propios ajenos.
- [x] Controlador/DTO/error P5; tests web 200/400/401/403/404/409/422 y fronteras.
- [x] Adaptar únicamente tests P5 al usuario real de #66; integración HTTP PostgreSQL.
- [x] Generar y verificar OpenAPI acotado P5, tipos generados.
- [x] Cliente/contenedor, entrada funcional Málaga y tests MSW.
- [x] Backend completo, UI, lint, builds y navegador.
- [x] Documentación, changelog, push y PR de integración con dependencias explícitas.

Comandos: ./mvnw -Dtest=UrbanContextControllerTest,UrbanContextHttpIntegrationTest,UrbanContextOpenApiTest,ModularityTests test;
./mvnw -B verify; cd frontend && npm run test:urban-context && npm run lint && npm run build && npm run build:urban-context.

## Trazabilidad

| Criterio | Evidencia |
|---|---|
| Rol y errores | UrbanContextControllerTest; UrbanContextAuthenticatedHttpTest con JWT real |
| Persistencia HTTP | UrbanContextHttpIntegrationTest y navegador con PostgreSQL |
| Contrato generado | UrbanContextOpenApiTest, instantánea y script generate:urban-context |
| Estados/selección HTTP | ConnectedUrbanContext.test.tsx con MSW |
| Málaga y marcadores | ContextMap.test.tsx y Chromium 1440/360 |
| Token en memoria | ConnectedUrbanContext.test.tsx y navegador sin almacenamiento/URL |
| Verificación completa | ./mvnw -B verify; pruebas UI, lint y ambos builds |

Entrega publicada en PR #90, borrador sobre feature/urban-context-dependencies, sin merges de PR. Los
pendientes de fuentes/teselas reales quedan explícitos en spec y uso-local.md.
