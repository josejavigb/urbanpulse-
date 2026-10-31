// Cliente HTTP de la API para el script de la demo (spec identity/010). Los errores llevan el code de su ProblemDetail
// (ADR-0008); sin ProblemDetail, REQUEST_FAILED, y si ni siquiera hay respuesta, NETWORK_ERROR.
export class ApiError extends Error {
  constructor(status, code) {
    super(code)
    this.status = status
    this.code = code
  }
}

export function createApi(baseUrl, fetchImpl = fetch) {
  async function request(method, path, { token, body, form } = {}) {
    const headers = { Accept: 'application/json' }
    if (token) headers.Authorization = `Bearer ${token}`
    let payload
    if (form) {
      payload = form
    } else if (body !== undefined) {
      headers['Content-Type'] = 'application/json'
      payload = JSON.stringify(body)
    }
    let response
    try {
      response = await fetchImpl(`${baseUrl}${path}`, { method, headers, body: payload })
    } catch {
      throw new ApiError(0, 'NETWORK_ERROR')
    }
    const text = await response.text()
    const json = text ? safeJson(text) : null
    if (!response.ok) {
      throw new ApiError(response.status, json && typeof json.code === 'string' ? json.code : 'REQUEST_FAILED')
    }
    return json
  }

  async function login(email, password) {
    const token = await request('POST', '/api/v1/auth/login', { body: { email, password } })
    return token.accessToken
  }

  return {
    request,
    login,
    /** Registra al ciudadano y entra; si ya existía (409 EMAIL_ALREADY_REGISTERED), solo entra (criterio 6). */
    async registerOrLogin({ fullName, email, password }) {
      try {
        await request('POST', '/api/v1/auth/register', { body: { fullName, email, password } })
      } catch (error) {
        if (!(error instanceof ApiError && error.code === 'EMAIL_ALREADY_REGISTERED')) throw error
      }
      return login(email, password)
    },
    /** Las categorías activas: sirve también para comprobar que el backend responde. */
    async activeCategories() {
      const categories = await request('GET', '/api/v1/categories')
      return categories.filter(category => category.active !== false)
    },
    /** Sube una foto a una incidencia, en multipart con el campo file (spec incidents/005). */
    upload(token, incidentId, png) {
      const form = new FormData()
      form.append('file', new Blob([png], { type: 'image/png' }), 'foto.png')
      return request('POST', `/api/v1/incidents/${incidentId}/attachments`, { token, form })
    },
  }
}

function safeJson(text) {
  try {
    return JSON.parse(text)
  } catch {
    return null
  }
}
