import { useEffect, useRef, useState } from 'react'
import type { ChatChannel, ChatMessage, ChatRequest, HarborError } from '../../network/harborMessages'

const CHAT_HISTORY_LIMIT = 50
const RESPONSE_TIMEOUT_MS = 10_000
const MAX_CHAT_BODY_LENGTH = 200

export interface ChatEntry extends ChatMessage {
  sequence: number
}

interface PendingChat {
  request: ChatRequest
  revision: number
}

export function useHarborChat(playerId: string) {
  const [draft, setDraft] = useState('')
  const [channel, setChannel] = useState<ChatChannel>('GLOBAL')
  const [messages, setMessages] = useState<ChatEntry[]>([])
  const [sending, setSending] = useState(false)
  const [rateLimited, setRateLimited] = useState(false)
  const [notice, setNotice] = useState('')
  const revision = useRef(0)
  const sequence = useRef(0)
  const pending = useRef<PendingChat | null>(null)
  const responseTimer = useRef<number | undefined>(undefined)
  const rateTimer = useRef<number | undefined>(undefined)
  const retryAt = useRef(0)

  useEffect(() => () => {
    window.clearTimeout(responseTimer.current)
    window.clearTimeout(rateTimer.current)
  }, [])

  function changeDraft(value: string) {
    revision.current++
    setDraft(value)
  }

  function changeChannel(value: ChatChannel) {
    if (value === channel) return
    revision.current++
    setChannel(value)
  }

  function finishPending() {
    window.clearTimeout(responseTimer.current)
    responseTimer.current = undefined
    const completed = pending.current
    pending.current = null
    setSending(false)
    return completed
  }

  function resetConnection(terminal: boolean) {
    const interrupted = finishPending()
    setMessages([])
    if (terminal) {
      revision.current++
      setDraft('')
      setChannel('GLOBAL')
      setNotice('')
      window.clearTimeout(rateTimer.current)
      rateTimer.current = undefined
      retryAt.current = 0
      setRateLimited(false)
    } else if (interrupted) {
      setNotice('연결이 바뀌어 전송 결과를 확인하지 못했어요. 내용을 확인해 다시 보내 주세요.')
    }
  }

  function receive(message: ChatMessage) {
    if (message.channel === 'GLOBAL') {
      const entry = { ...message, sequence: ++sequence.current }
      setMessages((previous) => [...previous, entry].slice(-CHAT_HISTORY_LIMIT))
    }

    const request = pending.current
    if (!request || message.playerId !== playerId || message.requestId !== request.request.requestId ||
      message.channel !== request.request.channel) return

    finishPending()
    if (revision.current === request.revision) {
      revision.current++
      setDraft('')
    }
    setNotice('')
  }

  function receiveError(error: HarborError) {
    if (!pending.current || error.requestId !== pending.current.request.requestId) return

    finishPending()
    if (error.code === 'CHAT_RATE_LIMITED') {
      const delay = error.retryAfterMs ?? 0
      setNotice(delay > 0
        ? `채팅이 너무 빨라요. ${Math.ceil(delay / 1000)}초 뒤 다시 보내 주세요.`
        : '채팅이 너무 빨라요. 잠시 뒤 다시 보내 주세요.')
      if (delay > 0) {
        window.clearTimeout(rateTimer.current)
        retryAt.current = performance.now() + delay
        setRateLimited(true)
        rateTimer.current = window.setTimeout(() => {
          retryAt.current = 0
          rateTimer.current = undefined
          setRateLimited(false)
          setNotice((previous) => previous.startsWith('채팅이 너무 빨라요.') ? '' : previous)
        }, delay)
      }
      return
    }
    setNotice(error.message || '채팅을 보내지 못했어요. 다시 시도해 주세요.')
  }

  function send(sendRequest: (request: ChatRequest) => boolean) {
    const body = draft.trim()
    if (!body || pending.current || performance.now() < retryAt.current) return
    if (Array.from(body).length > MAX_CHAT_BODY_LENGTH) {
      setNotice('채팅은 200자 이하로 작성해 주세요.')
      return
    }

    const requestId = crypto.randomUUID?.() ?? Array.from(crypto.getRandomValues(new Uint32Array(4))).join('-')
    const request: ChatRequest = { channel, body, requestId }
    const revisionAtSend = revision.current
    pending.current = { request, revision: revisionAtSend }
    if (!sendRequest(request)) {
      pending.current = null
      setNotice('항구 연결을 확인한 뒤 다시 보내 주세요.')
      return
    }
    setSending(true)
    setNotice('')
    responseTimer.current = window.setTimeout(() => {
      if (pending.current?.request.requestId !== request.requestId) return
      finishPending()
      setNotice('전송 결과를 확인하지 못했어요. 메시지를 확인한 뒤 다시 보내 주세요.')
    }, RESPONSE_TIMEOUT_MS)
  }

  return { draft, channel, messages, sending, rateLimited, notice, changeDraft, changeChannel, send, receive, receiveError, resetConnection }
}
