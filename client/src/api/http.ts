const apiBaseUrl = (import.meta.env.VITE_API_BASE_URL ?? '').trim().replace(/\/+$/, '')

export function apiUrl(path: `/${string}`) {
  return `${apiBaseUrl}${path}`
}

export class ApiError extends Error {
  readonly status: number
  readonly code?: string

  constructor(status: number, code?: string, message?: string) {
    super(message ?? `API 요청에 실패했습니다. (HTTP ${status})`)
    this.name = 'ApiError'
    this.status = status
    this.code = code
  }
}

export function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === 'object' && value !== null && !Array.isArray(value)
}

export async function request(path: `/${string}`, options: RequestInit = {}): Promise<Response> {
  const headers = new Headers(options.headers)
  headers.set('Accept', 'application/json')

  const response = await fetch(apiUrl(path), {
    ...options,
    headers,
    credentials: 'include',
    cache: 'no-store',
    redirect: 'error',
  })

  if (!response.ok) {
    let body: unknown

    try {
      body = await response.json()
    } catch (error) {
      if (options.signal?.aborted) {
        throw error
      }
      // JSON 오류 응답이 없어도 HTTP 상태는 유지한다.
    }

    const code = isRecord(body) && typeof body.code === 'string' ? body.code : undefined
    const message = isRecord(body) && typeof body.message === 'string' ? body.message : undefined
    throw new ApiError(response.status, code, message)
  }

  return response
}
