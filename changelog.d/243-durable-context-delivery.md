### Added

- Contexto remoto durable (urbancontext/014, #243): recibos idempotentes, selección geográfica y AEMET histórica desde copias locales, visualización meteorológica, distritos versionados y conservación de fotos tras unir/separar reportes. La entrega usa el cliente común; los fallos transitorios se recuperan y un DTO inválido no provoca reintentos infinitos.

### Fixed

- El test de paginación de distritos aísla su catálogo dentro de la transacción de prueba, sin reutilizar las entradas de otras clases que comparten BD y huellas sintéticas. Mantiene la comprobación de cursor/versiones y añade precondiciones explícitas de primera página.
