import { useEffect, useRef, useState } from 'react'
import { getAppearance, saveAppearance } from '../api/avatar'
import { ApiError } from '../api/http'
import AvatarChoices from '../features/avatar/AvatarChoices'
import { sameAppearance } from '../features/avatar/equipment'
import type { Appearance, AvatarId, AvatarSelection } from '../features/avatar/equipment'
import HarborPage from './HarborPage'
import '../styles/entry.css'

interface Props {
  status: 'authenticated' | 'logout-error' | 'logging-out'
  playerId: string
  displayName: string
  onLogout: () => void
  onSessionExpired: () => void
}

type EntryState = { status: 'loading' | 'error' | 'ready' } | { status: 'choosing'; stored: AvatarSelection }
const REQUEST_TIMEOUT_MS = 15_000

export default function AuthenticatedEntry(props: Props) {
  const { status, onLogout, onSessionExpired } = props
  const [entry, setEntry] = useState<EntryState>({ status: 'loading' })
  const [attempt, setAttempt] = useState(0)
  const [selected, setSelected] = useState<AvatarId | null>(null)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState('')
  const saveRequest = useRef<AbortController | null>(null)
  const busy = saving || status === 'logging-out'

  useEffect(() => {
    const controller = new AbortController()
    let disposed = false
    const timer = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
    void getAppearance(controller.signal).then((stored) => {
      if (disposed) return
      setEntry(stored.avatarId === null ? { status: 'choosing', stored } : { status: 'ready' })
    }).catch((failure: unknown) => {
      if (disposed) return
      if (failure instanceof ApiError && failure.status === 401) onSessionExpired()
      else setEntry({ status: 'error' })
    }).finally(() => window.clearTimeout(timer))
    return () => {
      disposed = true
      controller.abort()
      window.clearTimeout(timer)
    }
  }, [attempt, onSessionExpired])

  useEffect(() => () => {
    const controller = saveRequest.current
    saveRequest.current = null
    controller?.abort()
  }, [])

  function reloadAppearance() {
    setEntry({ status: 'loading' })
    setSelected(null)
    setError('')
    setAttempt((previous) => previous + 1)
  }

  async function confirm() {
    if (entry.status !== 'choosing' || selected === null || busy || saveRequest.current) return
    const requested: Appearance = { avatarId: selected, equipment: entry.stored.equipment }
    let controller = new AbortController()
    saveRequest.current = controller
    let timer = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
    setSaving(true)
    setError('')
    try {
      const saved = await saveAppearance(requested, controller.signal)
      if (saveRequest.current !== controller) return
      if (!sameAppearance(saved, requested)) throw new Error('저장 결과가 선택과 다릅니다.')
      setEntry({ status: 'ready' })
    } catch (failure) {
      if (saveRequest.current !== controller) return
      if (failure instanceof ApiError && failure.status === 401) {
        onSessionExpired()
      } else if (failure instanceof ApiError && failure.status < 500) {
        setError(failure.message)
      } else {
        // 저장 결과를 받지 못한 경우 실제 DB 상태를 확인한다.
        window.clearTimeout(timer)
        controller = new AbortController()
        saveRequest.current = controller
        timer = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
        try {
          const stored = await getAppearance(controller.signal)
          if (saveRequest.current !== controller) return
          if (stored.avatarId !== null && sameAppearance({ avatarId: stored.avatarId, equipment: stored.equipment }, requested)) {
            setEntry({ status: 'ready' })
          } else {
            setEntry({ status: 'choosing', stored })
            setError(stored.avatarId === null ? '저장이 확인되지 않았어요. 다시 적용해 주세요.' : '다른 저장 상태가 확인되었어요. 아바타를 다시 선택하거나 저장된 모습으로 입장해 주세요.')
          }
        } catch (checkError) {
          if (saveRequest.current !== controller) return
          if (checkError instanceof ApiError && checkError.status === 401) onSessionExpired()
          else setError('저장 결과를 확인하지 못했어요. 다시 적용해 주세요.')
        }
      }
    } finally {
      window.clearTimeout(timer)
      if (saveRequest.current === controller) {
        saveRequest.current = null
        setSaving(false)
      }
    }
  }

  if (entry.status === 'ready') return <HarborPage {...props} onAvatarRequired={reloadAppearance} />

  return (
    <main className="entry-page">
      <div className="entry-content entry-content--avatar">
        <h1 className="entry-brand">
          <img src="/game-assets/branding/codyverse-logo-v2.png" alt="코디버스" width={1536} height={512} />
        </h1>
        <section className="entry-panel" aria-labelledby="avatar-entry-title">
          <div className="entry-message entry-message--avatar">
            <h2 id="avatar-entry-title">{entry.status === 'choosing' ? '기본 아바타를 선택해 주세요' : entry.status === 'error' ? '아바타 확인 실패' : '아바타 확인 중'}</h2>
            <p>{entry.status === 'choosing' ? '나중에 아이템 창에서 바꿀 수 있어요.'
              : entry.status === 'error' ? '아바타 정보를 불러오지 못했어요.' : '저장된 아바타를 확인하고 있어요.'}</p>
          </div>
          {entry.status === 'loading' && <div className="entry-loading" role="status" aria-label="불러오는 중"><span /><span /><span /></div>}
          {entry.status === 'error' && <button type="button" className="entry-button" disabled={busy} onClick={reloadAppearance}>다시 시도</button>}
          {entry.status === 'choosing' && (
            <>
              <AvatarChoices selected={selected} disabled={busy} onSelect={(id) => { setSelected(id); setError('') }} />
              {error && <p role="alert">{error}</p>}
              <button type="button" className="entry-button" disabled={busy || selected === null} onClick={() => void confirm()}>
                {saving ? '저장 중' : '이 아바타로 입장'}
              </button>
              {entry.stored.avatarId !== null && <button type="button" className="entry-secondary" disabled={busy} onClick={() => setEntry({ status: 'ready' })}>저장된 아바타로 입장</button>}
            </>
          )}
          {status === 'logout-error' && <p role="alert">로그아웃하지 못했어요. 다시 시도해 주세요.</p>}
          <button type="button" className="entry-secondary" disabled={busy} onClick={onLogout}>{status === 'logging-out' ? '로그아웃 중' : '로그아웃'}</button>
        </section>
      </div>
    </main>
  )
}
