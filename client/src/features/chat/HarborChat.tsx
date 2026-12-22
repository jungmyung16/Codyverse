import { useLayoutEffect, useRef } from 'react'
import type { ChatChannel } from '../../network/harborMessages'
import type { ChatEntry } from './useHarborChat'

interface HarborChatProps {
  playerId: string
  draft: string
  channel: ChatChannel
  messages: ChatEntry[]
  sending: boolean
  rateLimited: boolean
  notice: string
  ready: boolean
  onDraftChange: (draft: string) => void
  onChannelChange: (channel: ChatChannel) => void
  onSend: () => void
}

export default function HarborChat({
  playerId, draft, channel, messages, sending, rateLimited, notice, ready,
  onDraftChange, onChannelChange, onSend,
}: HarborChatProps) {
  const composing = useRef(false)
  const listRef = useRef<HTMLDivElement>(null)
  const stickToBottom = useRef(true)
  const scrollAnchor = useRef<{ sequence: string; offset: number } | null>(null)
  const canSend = ready && !!draft.trim() && !sending && !rateLimited

  useLayoutEffect(() => {
    const list = listRef.current
    if (!list) return
    if (!messages.length) {
      stickToBottom.current = true
      scrollAnchor.current = null
    }
    if (stickToBottom.current) {
      list.scrollTop = list.scrollHeight
      return
    }

    const anchor = scrollAnchor.current
    const row = anchor && list.querySelector<HTMLElement>(`[data-chat-sequence="${anchor.sequence}"]`)
    if (row && anchor) {
      list.scrollTop += row.getBoundingClientRect().top - list.getBoundingClientRect().top - anchor.offset
    } else if (anchor) {
      list.scrollTop = 0
      const first = list.querySelector<HTMLElement>('[data-chat-sequence]')
      if (first?.dataset.chatSequence) {
        scrollAnchor.current = {
          sequence: first.dataset.chatSequence,
          offset: first.getBoundingClientRect().top - list.getBoundingClientRect().top,
        }
      }
    }
  }, [messages])

  function send() {
    if (canSend && !composing.current) onSend()
  }

  return (
    <section className="harbor-chat" aria-label="항구 채팅" data-game-input>
      <h2 className="harbor-chat-title">전체 채팅</h2>
      <div
        className="harbor-chat-log"
        ref={listRef}
        role="log"
        aria-live="polite"
        aria-label="전체 채팅 목록"
        tabIndex={0}
        onScroll={(event) => {
          const list = event.currentTarget
          stickToBottom.current = list.scrollHeight - list.scrollTop - list.clientHeight <= 12
          if (stickToBottom.current) {
            scrollAnchor.current = null
            return
          }
          const top = list.getBoundingClientRect().top
          const row = Array.from(list.querySelectorAll<HTMLElement>('[data-chat-sequence]'))
            .find((entry) => entry.getBoundingClientRect().bottom > top)
          if (row?.dataset.chatSequence) {
            scrollAnchor.current = { sequence: row.dataset.chatSequence, offset: row.getBoundingClientRect().top - top }
          }
        }}
      >
        {messages.length === 0 ? (
          <p className="harbor-chat-empty">아직 받은 메시지가 없어요.</p>
        ) : (
          <ol>
            {messages.map((message) => (
              <li key={message.sequence} data-chat-sequence={message.sequence}>
                <span className={`harbor-chat-name${message.playerId === playerId ? ' harbor-chat-name--self' : ''}`}>
                  {message.displayName}
                </span>
                <span className="harbor-chat-body">{message.body}</span>
              </li>
            ))}
          </ol>
        )}
      </div>

      <div className="harbor-chat-composer">
        <div className="harbor-chat-channels" aria-label="채팅 모드">
          <button
            type="button"
            className="harbor-choice"
            aria-pressed={channel === 'GLOBAL'}
            onClick={() => onChannelChange('GLOBAL')}
          >전체</button>
          <button
            type="button"
            className="harbor-choice"
            aria-pressed={channel === 'BUBBLE'}
            onClick={() => onChannelChange('BUBBLE')}
          >말풍선</button>
          <span className="harbor-chat-target">{channel === 'GLOBAL' ? '항구 전체' : '주변 8타일'}</span>
        </div>
        <div className="harbor-chat-input-row">
          <input
            type="text"
            aria-label="채팅 메시지"
            className="harbor-chat-input"
            placeholder={channel === 'GLOBAL' ? '전체 채팅 입력' : '말풍선 입력'}
            value={draft}
            onChange={(event) => onDraftChange(event.target.value)}
            onCompositionStart={() => { composing.current = true }}
            onCompositionEnd={() => { composing.current = false }}
            onBlur={() => { composing.current = false }}
            onKeyDown={(event) => {
              if (event.key !== 'Enter' || composing.current || event.nativeEvent.isComposing || event.nativeEvent.keyCode === 229) return
              event.preventDefault()
              if (!event.repeat) send()
            }}
          />
          <button
            className="harbor-button harbor-chat-send"
            type="button"
            aria-disabled={!canSend}
            onClick={send}
          >전송</button>
        </div>
        {notice && <p className="harbor-chat-notice" role="status">{notice}</p>}
        {!notice && (sending || !ready) && (
          <p className="harbor-chat-progress" role="status">
            {sending ? '전송 중이에요.' : '항구 연결을 기다리고 있어요.'}
          </p>
        )}
      </div>
    </section>
  )
}
