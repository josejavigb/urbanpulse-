/**
 * La clave de Idempotency-Key (ADR-0026): un UUID v4. Con getRandomValues y no con crypto.randomUUID, que no existe
 * en una página por HTTP que no sea localhost, como la web abierta desde el móvil (spec frontend/023, criterio 16).
 */
export function newIdempotencyKey(): string {
  const bytes = crypto.getRandomValues(new Uint8Array(16))
  bytes[6] = (bytes[6] & 0x0f) | 0x40
  bytes[8] = (bytes[8] & 0x3f) | 0x80
  const hex = Array.from(bytes, byte => byte.toString(16).padStart(2, '0')).join('')
  return hex.replace(/^(.{8})(.{4})(.{4})(.{4})/, '$1-$2-$3-$4-')
}
