import { useEffect, useState } from 'react'
import HarborPanel from '../features/harbor/HarborPanel'
import type { HarborPanelKind } from '../features/harbor/HarborPanel'
import type { Equipment } from '../features/avatar/equipment'
import { getEntryEquipment } from '../api/avatar'
import { ApiError } from '../api/http'
import PhaserGame from '../game/PhaserGame'
import '../styles/harbor.css'

interface HarborPageProps {
  status: 'authenticated' | 'logging-out' | 'logout-error'
  displayName: string
  onLogout: () => void
  onSessionExpired: () => void
}

export default function HarborPage({ status, displayName, onLogout, onSessionExpired }: HarborPageProps) {
  const [openPanel, setOpenPanel] = useState<HarborPanelKind | null>(null)
  const [equipment, setEquipment] = useState<Equipment | null>(null)
  const [equipmentStatus, setEquipmentStatus] = useState<'loading' | 'ready' | 'error'>('loading')
  const [entryAttempt, setEntryAttempt] = useState(0)

  useEffect(() => {
    const controller = new AbortController()
    let disposed = false
    const timer = window.setTimeout(() => controller.abort(), 15_000)

    void getEntryEquipment(controller.signal).then((result) => {
      if (disposed) return
      setEquipment(result)
      setEquipmentStatus('ready')
    }).catch((error: unknown) => {
      if (disposed) return
      if (error instanceof ApiError && error.status === 401) onSessionExpired()
      else setEquipmentStatus('error')
    }).finally(() => window.clearTimeout(timer))

    return () => {
      disposed = true
      controller.abort()
      window.clearTimeout(timer)
    }
  }, [entryAttempt, onSessionExpired])

  function retryEquipment() {
    setEquipmentStatus('loading')
    setEntryAttempt((previous) => previous + 1)
  }

  function handleSaved(result: Equipment) {
    setEquipment(result)
    setEquipmentStatus('ready')
    setOpenPanel(null)
  }

  return (
    <main className="harbor-page" aria-label="코디버스 항구">
      <PhaserGame
        displayName={displayName}
        equipment={equipment}
        inputEnabled={status !== 'logging-out' && openPanel === null}
        onOpenPanel={setOpenPanel}
      />

      <header className="harbor-header">
        <div className="harbor-guide">
          <h1 className="harbor-title">항구</h1>
          <p className="harbor-controls">WASD · 방향키로 이동</p>
        </div>

        <section className="harbor-account" aria-label="로그인 정보">
          <div className="harbor-account-row">
            <p className="harbor-display-name">{displayName}님, 환영해요!</p>
            <button
              className="harbor-button"
              type="button"
              disabled={status === 'logging-out'}
              onClick={onLogout}
            >
              {status === 'logging-out' ? '로그아웃 중' : '로그아웃'}
            </button>
          </div>
          {status === 'logout-error' && (
            <p className="harbor-logout-error" role="alert">
              로그아웃하지 못했어요. 다시 시도해 주세요.
            </p>
          )}
        </section>
      </header>

      {openPanel && <HarborPanel panel={openPanel} onClose={() => setOpenPanel(null)}
        equipment={equipment} equipmentStatus={equipmentStatus} onRetryEquipment={retryEquipment}
        onSaved={handleSaved} onSessionExpired={onSessionExpired} />}
    </main>
  )
}
