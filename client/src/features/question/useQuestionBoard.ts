import { useCallback, useEffect, useRef, useState } from 'react'
import { createAnswer, deleteAnswer, getQuestionAnswers, getTodayQuestion, updateAnswer } from '../../api/question'
import type { Answer, Question } from '../../api/question'
import { ApiError } from '../../api/http'
import { getKoreanTime } from '../../utils/koreanTime'

const REQUEST_TIMEOUT_MS = 15_000
const QUESTION_CHANGED = '오늘의 질문이 바뀌었어요. 새 질문을 확인해 주세요.'

interface Board {
  question: Question | null
  answers: Answer[]
  answersReady: boolean
}

export interface AnswerDraft {
  questionId: string
  answerId: string | null
  body: string
}

type Change = { kind: 'save'; draft: AnswerDraft } | { kind: 'delete'; answer: Answer }

function sameQuestion(first: Question | null, second: Question | null) {
  return first?.id === second?.id && first?.questionDate === second?.questionDate
}

function changeErrorMessage(error: unknown) {
  if (error instanceof ApiError) {
    switch (error.code) {
      case 'QUESTION_CHANGED': return QUESTION_CHANGED
      case 'ANSWER_ALREADY_EXISTS': return '이미 답변을 등록했어요. 본인 답변을 확인해 주세요.'
      case 'INVALID_REQUEST': return '답변 내용을 확인하고 다시 시도해 주세요.'
      case 'FORBIDDEN': return '답변을 변경할 권한이 없어요. 최신 목록을 확인해 주세요.'
      case 'CSRF_INVALID': return '요청 인증에 실패했어요. 다시 시도해 주세요.'
      case 'NOT_FOUND': return '질문 또는 답변을 찾을 수 없어요. 최신 목록을 확인해 주세요.'
    }
  }
  return '저장 결과를 확인하지 못했어요. 최신 답변을 확인한 뒤 다시 시도해 주세요.'
}

export function useQuestionBoard(playerId: string, ready: boolean, onSessionExpired: () => void, onSavingChange: (saving: boolean) => void) {
  const [board, setBoard] = useState<Board | null>(null)
  const [draft, setDraft] = useState<AnswerDraft | null>(null)
  const [loading, setLoading] = useState(true)
  const [saving, setSaving] = useState(false)
  const [readError, setReadError] = useState<string | null>(null)
  const [notice, setNotice] = useState<string | null>(null)
  const boardRef = useRef<Board | null>(null)
  const readRequest = useRef<AbortController | null>(null)
  const changeRequest = useRef<AbortController | null>(null)
  const checkedDate = useRef(getKoreanTime().date)

  const replaceBoard = useCallback((next: Board) => {
    boardRef.current = next
    setBoard(next)
  }, [])

  const refresh = useCallback(async () => {
    if (changeRequest.current) return
    readRequest.current?.abort()
    const controller = new AbortController()
    readRequest.current = controller
    const timer = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
    checkedDate.current = getKoreanTime().date
    setLoading(true)
    setReadError(null)
    let readingAnswers = false
    try {
      const question = await getTodayQuestion(controller.signal)
      if (readRequest.current !== controller) return
      const previous = boardRef.current
      const unchanged = previous !== null && sameQuestion(previous.question, question)
      if (previous && !unchanged) setNotice(QUESTION_CHANGED)
      replaceBoard({
        question,
        answers: unchanged ? previous.answers : [],
        answersReady: question === null || (unchanged && previous.answersReady),
      })
      if (!question) return
      readingAnswers = true
      const answers = await getQuestionAnswers(question.id, controller.signal)
      if (readRequest.current === controller) replaceBoard({ question, answers, answersReady: true })
    } catch (error) {
      if (readRequest.current !== controller) return
      if (error instanceof ApiError && error.status === 401) {
        onSessionExpired()
      } else if (error instanceof ApiError && error.code === 'QUESTION_CHANGED') {
        setNotice(QUESTION_CHANGED)
        setReadError('오늘 질문을 다시 불러와 주세요.')
      } else {
        setReadError(readingAnswers ? '답변 목록을 불러오지 못했어요.' : '오늘의 질문을 불러오지 못했어요.')
      }
    } finally {
      window.clearTimeout(timer)
      if (readRequest.current === controller) {
        readRequest.current = null
        setLoading(false)
      }
    }
  }, [onSessionExpired, replaceBoard])

  useEffect(() => () => {
    const reading = readRequest.current
    const changing = changeRequest.current
    readRequest.current = null
    changeRequest.current = null
    reading?.abort()
    changing?.abort()
  }, [])

  useEffect(() => {
    if (!ready) return
    let active = true
    queueMicrotask(() => {
      if (active) void refresh()
    })
    function checkDate() {
      if (getKoreanTime().date !== checkedDate.current && !changeRequest.current) void refresh()
    }
    function handleVisibility() {
      if (!document.hidden) void refresh()
    }
    const timer = window.setInterval(checkDate, 1000)
    document.addEventListener('visibilitychange', handleVisibility)
    return () => {
      active = false
      window.clearInterval(timer)
      document.removeEventListener('visibilitychange', handleVisibility)
    }
  }, [ready, refresh])

  const ownAnswer = board?.answers.find((answer) => answer.authorId === playerId) ?? null
  const canChange = ready && !loading && !saving && !readError && !!board?.question && board.answersReady

  async function change(operation: Change) {
    if (!canChange || readRequest.current || changeRequest.current) return
    if (getKoreanTime().date !== checkedDate.current) {
      void refresh()
      return
    }
    const current = boardRef.current
    const question = current?.question
    if (!question) return
    const own = current.answers.find((answer) => answer.authorId === playerId)
    if (operation.kind === 'save') {
      if (operation.draft.questionId !== question.id || operation.draft.answerId !== (own?.id ?? null) || !operation.draft.body.trim()) return
    } else if (operation.answer.id !== own?.id || operation.answer.questionId !== question.id) {
      return
    }

    const controller = new AbortController()
    changeRequest.current = controller
    const timer = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
    setSaving(true)
    onSavingChange(true)
    setNotice(null)
    let sessionExpired = false

    try {
      if (operation.kind === 'delete') {
        await deleteAnswer(operation.answer.id, controller.signal)
        if (changeRequest.current !== controller) return
        replaceBoard({ ...current, answers: current.answers.filter((answer) => answer.id !== operation.answer.id) })
        setDraft((previous) => previous?.answerId === operation.answer.id ? null : previous)
        setNotice('답변을 삭제했어요.')
      } else {
        const { answerId, body } = operation.draft
        const answer = answerId === null
          ? await createAnswer(question.id, body, controller.signal)
          : await updateAnswer(answerId, body, controller.signal)
        if (changeRequest.current !== controller) return
        if (answer.authorId !== playerId || answer.questionId !== question.id) throw new Error('저장된 답변 정보가 일치하지 않습니다.')
        const answers = own
          ? current.answers.map((previous) => previous.id === own.id ? answer : previous)
          : [...current.answers, answer]
        replaceBoard({ ...current, answers })
        setDraft((previous) => previous?.questionId === operation.draft.questionId &&
          previous.answerId === operation.draft.answerId && previous.body === operation.draft.body ? null : previous)
        setNotice(answerId === null ? '답변을 등록했어요.' : '답변을 수정했어요.')
      }
    } catch (error) {
      if (changeRequest.current !== controller) return
      if (error instanceof ApiError && error.status === 401) {
        sessionExpired = true
        onSessionExpired()
      } else {
        setNotice(changeErrorMessage(error))
      }
    } finally {
      window.clearTimeout(timer)
      if (changeRequest.current === controller) {
        changeRequest.current = null
        setSaving(false)
        onSavingChange(false)
        // 서버에서 실제로 반영된 결과와 현재 날짜를 다시 확인한다.
        if (!sessionExpired) void refresh()
      }
    }
  }

  return { board, draft, setDraft, loading, saving, readError, notice, ownAnswer, canChange, refresh, change }
}
