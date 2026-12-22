import { getCsrfToken } from './auth'
import { isRecord, request } from './http'

export interface Question {
  id: string
  questionDate: string
  body: string
}

export interface Answer {
  id: string
  questionId: string
  authorId: string
  displayName: string
  body: string
  createdAt: string
}

function isNonEmptyString(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0
}

function isDate(value: unknown): value is string {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/.test(value)) return false
  const date = new Date(`${value}T00:00:00Z`)
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value
}

function isDateTime(value: unknown): value is string {
  return typeof value === 'string' && /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(?::\d{2}(?:\.\d+)?)?(?:Z|[+-]\d{2}:\d{2})$/.test(value) &&
    isDate(value.slice(0, 10)) && Number.isFinite(Date.parse(value))
}

function isQuestion(value: unknown): value is Question {
  return isRecord(value) && isNonEmptyString(value.id) && isDate(value.questionDate) && isNonEmptyString(value.body)
}

function isAnswer(value: unknown): value is Answer {
  return isRecord(value) && isNonEmptyString(value.id) && isNonEmptyString(value.questionId) &&
    isNonEmptyString(value.authorId) && isNonEmptyString(value.displayName) && isNonEmptyString(value.body) &&
    isDateTime(value.createdAt)
}

async function readJson(response: Response, expectedStatus: number): Promise<unknown> {
  if (response.status !== expectedStatus) throw new Error(`예상과 다른 게시판 응답입니다. (HTTP ${response.status})`)
  return response.json()
}

export async function getTodayQuestion(signal?: AbortSignal): Promise<Question | null> {
  const data = await readJson(await request('/api/questions/today', { signal }), 200)
  if (!isRecord(data)) throw new Error('오늘의 질문 응답 형식이 올바르지 않습니다.')
  if (data.question === null) return null
  if (!isQuestion(data.question)) throw new Error('오늘의 질문 응답 형식이 올바르지 않습니다.')
  return data.question
}

export async function getQuestionAnswers(questionId: string, signal?: AbortSignal): Promise<Answer[]> {
  const data = await readJson(await request(`/api/questions/${encodeURIComponent(questionId)}/answers`, { signal }), 200)
  if (!isRecord(data) || !Array.isArray(data.answers)) throw new Error('답변 목록 응답 형식이 올바르지 않습니다.')
  const answers: Answer[] = []
  const ids = new Set<string>()
  const authors = new Set<string>()
  for (const answer of data.answers as unknown[]) {
    if (!isAnswer(answer) || answer.questionId !== questionId || ids.has(answer.id) || authors.has(answer.authorId)) {
      throw new Error('답변 목록 응답 형식이 올바르지 않습니다.')
    }
    ids.add(answer.id)
    authors.add(answer.authorId)
    answers.push(answer)
  }
  return answers
}

async function changeAnswer(path: `/${string}`, method: 'POST' | 'PATCH' | 'DELETE', body: string | undefined, signal?: AbortSignal) {
  const { headerName, token } = await getCsrfToken(signal)
  const headers = new Headers({ [headerName]: token })
  if (body !== undefined) headers.set('Content-Type', 'application/json')
  return request(path, {
    method,
    headers,
    body: body === undefined ? undefined : JSON.stringify({ body }),
    signal,
  })
}

export async function createAnswer(questionId: string, body: string, signal?: AbortSignal): Promise<Answer> {
  const response = await changeAnswer(`/api/questions/${encodeURIComponent(questionId)}/answers`, 'POST', body, signal)
  const data = await readJson(response, 201)
  if (!isAnswer(data) || data.questionId !== questionId) throw new Error('등록 응답 형식이 올바르지 않습니다.')
  return data
}

export async function updateAnswer(answerId: string, body: string, signal?: AbortSignal): Promise<Answer> {
  const data = await readJson(await changeAnswer(`/api/answers/${encodeURIComponent(answerId)}`, 'PATCH', body, signal), 200)
  if (!isAnswer(data) || data.id !== answerId) throw new Error('수정 응답 형식이 올바르지 않습니다.')
  return data
}

export async function deleteAnswer(answerId: string, signal?: AbortSignal): Promise<void> {
  const response = await changeAnswer(`/api/answers/${encodeURIComponent(answerId)}`, 'DELETE', undefined, signal)
  if (response.status !== 204) throw new Error(`예상과 다른 삭제 응답입니다. (HTTP ${response.status})`)
}
