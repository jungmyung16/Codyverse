import { apiUrl, isRecord, request } from './http'

export interface Session {
  playerId: string
  displayName: string
  expiresAt: string
}

export interface CsrfToken {
  headerName: string
  token: string
}

export function getLoginUrl() {
  return apiUrl('/oauth2/authorization/discord')
}

async function getJson(path: `/api/${string}`, signal?: AbortSignal): Promise<unknown> {
  return readOkJson(await request(path, { signal }))
}

async function readOkJson(response: Response): Promise<unknown> {
  if (response.status !== 200) {
    throw new Error(`예상과 다른 API 응답입니다. (HTTP ${response.status})`)
  }

  return response.json()
}

function isIsoDateTime(value: unknown): value is string {
  if (
    typeof value !== 'string' ||
    !/^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) ||
    !Number.isFinite(Date.parse(value))
  ) {
    return false
  }

  const date = value.slice(0, 10)
  return new Date(`${date}T00:00:00Z`).toISOString().slice(0, 10) === date
}

export async function getSession(signal?: AbortSignal): Promise<Session> {
  const data = await getJson('/api/session', signal)

  if (
    !isRecord(data) ||
    typeof data.playerId !== 'string' ||
    data.playerId.trim() === '' ||
    typeof data.displayName !== 'string' ||
    data.displayName.trim() === '' ||
    !isIsoDateTime(data.expiresAt)
  ) {
    throw new Error('세션 응답 형식이 올바르지 않습니다.')
  }

  return {
    playerId: data.playerId,
    displayName: data.displayName,
    expiresAt: data.expiresAt,
  }
}

export async function getCsrfToken(signal?: AbortSignal): Promise<CsrfToken> {
  const data = await getJson('/api/csrf', signal)

  if (
    !isRecord(data) ||
    typeof data.headerName !== 'string' ||
    !/^[!#$%&'*+.^_`|~0-9A-Za-z-]+$/.test(data.headerName) ||
    typeof data.token !== 'string' ||
    data.token.trim() === ''
  ) {
    throw new Error('CSRF 응답 형식이 올바르지 않습니다.')
  }

  return { headerName: data.headerName, token: data.token }
}

async function postWithCsrf(path: '/logout' | '/api/session/activity', signal?: AbortSignal) {
  const { headerName, token } = await getCsrfToken(signal)
  return request(path, {
    method: 'POST',
    headers: { [headerName]: token },
    signal,
  })
}

export async function recordActivity(signal?: AbortSignal): Promise<string> {
  const data = await readOkJson(await postWithCsrf('/api/session/activity', signal))

  if (!isRecord(data) || !isIsoDateTime(data.expiresAt)) {
    throw new Error('활동 갱신 응답 형식이 올바르지 않습니다.')
  }

  return data.expiresAt
}

export async function logout(signal?: AbortSignal): Promise<void> {
  const response = await postWithCsrf('/logout', signal)

  if (response.status !== 204) {
    throw new Error(`예상과 다른 로그아웃 응답입니다. (HTTP ${response.status})`)
  }
}
