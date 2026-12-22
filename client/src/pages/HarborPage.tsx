import { useState } from 'react'
import HarborPanel from '../features/harbor/HarborPanel'
import type { HarborPanelKind } from '../features/harbor/HarborPanel'
import PhaserGame from '../game/PhaserGame'
import '../styles/harbor.css'

interface HarborPageProps {
  status: 'authenticated' | 'logging-out' | 'logout-error'
  displayName: string
  playerId: string
  onLogout: () => void
  onSessionExpired: () => void
}

export default function HarborPage({ status, displayName, playerId, onLogout, onSessionExpired }: HarborPageProps) {
  const [openPanel, setOpenPanel] = useState<HarborPanelKind | null>(null)

  return (
    <main className="harbor-page" aria-label="코디버스 항구">
      <PhaserGame
        playerId={playerId}
        inputEnabled={status !== 'logging-out' && openPanel === null}
        loggingOut={status === 'logging-out'}
        onOpenPanel={setOpenPanel}
        onSessionExpired={onSessionExpired}
      />

      <header className="harbor-header">
        <div className="harbor-guide">
          <h1 className="harbor-title">항구</h1>
          <p className="harbor-controls">WASD · 방향키로 이동 · F 손인사</p>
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

      {openPanel && <HarborPanel panel={openPanel} onClose={() => setOpenPanel(null)} />}
    </main>
  )
}
