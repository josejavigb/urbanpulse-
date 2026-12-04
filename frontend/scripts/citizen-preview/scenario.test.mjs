import assert from 'node:assert/strict'
import test from 'node:test'
import { createCitizenScenario, previewToken } from './scenario.mjs'

const list = 'incidents?reporter=me'
function client(scenario) {
  const api = createCitizenScenario(scenario)
  const call = (path, method = 'GET', body) => api.respond(new Request('http://localhost/api/v1/' + path,
    { method, body, headers: { Authorization: 'Bearer ' + previewToken } }))
  async function items(path) { return (await (await call(path)).json()).items }
  return { ...api, call, items }
}

test('la bandeja vacía y un filtro sin coincidencias se pueden distinguir quitando el filtro', async () => {
  assert.deepEqual(await client('empty').items(list), [])
  const { items } = client('list')
  assert.deepEqual(await items(list + '&status=CLOSED'), [])
  assert.deepEqual(await items(list + '&categoryId=8'), [])
  assert.equal((await items(list + '&categoryId=7&status=REPORTED')).length, 1)
})

test('la pérdida de red se mantiene hasta que el usuario la restablece', async () => {
  const { items, restoreNetwork } = client('network')
  await assert.rejects(items(list), TypeError)
  await assert.rejects(items(list), TypeError)
  restoreNetwork()
  assert.equal((await items(list)).length, 1)
})

test('el segundo archivo rechazado se recupera en el mismo detalle sin repetir el alta ni la primera escritura', async () => {
  const { call, items } = client('upload')
  const before = await items(list)
  const created = await call('incidents', 'POST', JSON.stringify({ title: 'Prueba', categoryId: 7 }))
  assert.equal(created.status, 201)
  const { id } = await created.json()
  const path = 'incidents/' + id + '/attachments'
  function upload(name, bytes) {
    const data = new FormData()
    data.append('file', new Blob([bytes], { type: 'image/png' }), name)
    return call(path, 'POST', data)
  }
  const first = await upload('uno.png', 'uno')
  assert.equal(first.status, 201)
  const firstId = (await first.json()).id
  assert.equal((await upload('dos.png', 'dos')).status, 503)
  assert.deepEqual((await items(path)).map(row => row.id), [firstId])
  const retry = await upload('dos.png', 'dos')
  assert.equal(retry.status, 201)
  const secondId = (await retry.json()).id
  assert.deepEqual((await items(path)).map(row => row.id), [firstId, secondId])
  assert.equal(await (await call('attachments/' + secondId + '/content')).text(), 'dos')
  assert.equal((await items(list)).length, before.length + 1)
  assert.equal((await items(list))[0].id, id)
  assert.equal((await (await call('incidents/' + id)).json()).title, 'Prueba')
})

test('la paginación y el orden reflejan los reportes creados en esta sesión', async () => {
  const { call } = client('list')
  await call('incidents', 'POST', JSON.stringify({ title: 'Segundo reporte' }))
  const first = await (await call(list + '&pageSize=1')).json()
  const next = await (await call(list + '&pageSize=1&pageToken=' + first.nextPageToken)).json()
  assert.deepEqual([first.items[0].id, next.items[0].id], [2, 1])
  assert.equal(next.nextPageToken, null)
  const asc = await (await call(list + '&sort=createdAtAsc')).json()
  assert.deepEqual(asc.items.map(row => row.id), [1, 2])
})

test('las operaciones ajenas al recorrido se rechazan y cada escenario empieza de cero', async () => {
  const { call, respond } = client('empty')
  assert.equal((await call('admin/users')).status, 501)
  assert.equal((await call('incidents/1/attachments')).status, 404)
  assert.equal((await respond(new Request('http://localhost/api/v1/users/me'))).status, 401)
  await call('incidents', 'POST', JSON.stringify({ title: 'Temporal' }))
  assert.deepEqual(await client('empty').items(list), [])
})
