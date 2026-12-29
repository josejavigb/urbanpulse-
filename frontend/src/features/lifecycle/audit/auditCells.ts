// Las cifras de las tablas: el número dibuja la barra y el texto es lo que se lee
const number = new Intl.NumberFormat('es-ES', { maximumFractionDigits: 2 })

export const countCell = (value: number) => ({ value, text: number.format(value) })

export const hoursCell = (value: number) => ({ value, text: `${number.format(value)} h` })
