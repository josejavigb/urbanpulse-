import { deflateSync } from 'node:zlib'

// Una imagen PNG válida y pequeña, hecha en memoria, para las fotos de la demo (spec identity/010, criterio 5). El
// backend comprueba el tipo por el contenido real del fichero (spec incidents/005), así que tiene que ser un PNG de
// verdad: firma, IHDR, IDAT e IEND con su CRC.
const SIGNATURE = Buffer.from([0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a])

const CRC_TABLE = Array.from({ length: 256 }, (_, n) => {
  let c = n
  for (let k = 0; k < 8; k++) c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1
  return c >>> 0
})

function crc32(buffer) {
  let crc = 0xffffffff
  for (const byte of buffer) crc = CRC_TABLE[(crc ^ byte) & 0xff] ^ (crc >>> 8)
  return (crc ^ 0xffffffff) >>> 0
}

function chunk(type, data) {
  const length = Buffer.alloc(4)
  length.writeUInt32BE(data.length)
  const body = Buffer.concat([Buffer.from(type, 'ascii'), data])
  const crc = Buffer.alloc(4)
  crc.writeUInt32BE(crc32(body))
  return Buffer.concat([length, body, crc])
}

/** Un PNG RGB de 64 × 48 con un degradado del color dado ([r, g, b]). */
export function photoPng([r, g, b], width = 64, height = 48) {
  const header = Buffer.alloc(13)
  header.writeUInt32BE(width, 0)
  header.writeUInt32BE(height, 4)
  header.set([8, 2, 0, 0, 0], 8) // 8 bits por canal, RGB, sin entrelazado
  const rows = []
  for (let y = 0; y < height; y++) {
    const row = Buffer.alloc(1 + width * 3) // el primer byte de cada fila es el filtro (0: ninguno)
    for (let x = 0; x < width; x++) {
      const shade = (x + y) / (width + height)
      row.set([r * (0.6 + shade * 0.4), g * (0.6 + shade * 0.4), b * (0.6 + shade * 0.4)].map(Math.round), 1 + x * 3)
    }
    rows.push(row)
  }
  return Buffer.concat([
    SIGNATURE,
    chunk('IHDR', header),
    chunk('IDAT', deflateSync(Buffer.concat(rows))),
    chunk('IEND', Buffer.alloc(0)),
  ])
}
