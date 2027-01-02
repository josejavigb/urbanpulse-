import { http, HttpResponse } from 'msw'
import { expect, it } from 'vitest'
import { server, startApiServer } from '../../../test/server'
import { mergeDuplicate } from './inboxApi'

startApiServer()

it('criterio 18: mergeDuplicate envía la superviviente y la Idempotency-Key', async () => {
  let sent: { body: unknown; key: string | null } | undefined
  server.use(http.post('*/api/v1/search/duplicates/candidate-1\\:merge', async ({ request }) => {
    sent = { body: await request.json(), key: request.headers.get('Idempotency-Key') }
    return HttpResponse.json({ survivorIncidentId: 7, absorbedIncidentId: 42, reportCount: 2 })
  }))

  await expect(mergeDuplicate('candidate-1', 7, 'key-1')).resolves.toMatchObject({ survivorIncidentId: 7, reportCount: 2 })
  expect(sent).toEqual({ body: { survivorIncidentId: 7 }, key: 'key-1' })
})
