import { useRef, useState } from 'react'
import HarborPanel from '../features/harbor/HarborPanel'
import type { HarborPanelKind } from '../features/harbor/HarborPanel'
import PhaserGame from '../game/PhaserGame'
import type { PhaserGameHandle } from '../game/PhaserGame'
import type { Appearance } from '../features/avatar/equipment'
import type { ConnectionStatus } from '../network/harborConnection'
import HarborChat from '../features/chat/HarborChat'
import { useHarborChat } from '../features/chat/useHarborChat'
import '../styles/harbor.css'

interface HarborPageProps {
  status: 'authenticated' | 'logging-out' | 'logout-error'
  displayName: string
  playerId: string
  onLogout: () => void
  onSessionExpired: () => void
  onAvatarRequired: () => void
}

export default function HarborPage({ status, displayName, playerId, onLogout, onSessionExpired, onAvatarRequired }: HarborPageProps) {
  const [openPanel, setOpenPanel] = useState<HarborPanelKind | null>(null)
  const [appearance, setAppearance] = useState<Appearance | null>(null)
  const [connectionStatus, setConnectionStatus] = useState<ConnectionStatus>('connecting')
  const [chatReady, setChatReady] = useState(false)
  const gameRef = useRef<PhaserGameHandle>(null)
  const chat = useHarborChat(playerId)
  const showChat = connectionStatus !== 'left' && connectionStatus !== 'replaced' && connectionStatus !== 'expired'
  const canChat = chatReady && connectionStatus === 'connected' && status !== 'logging-out' && openPanel === null

  function handleConnectionStatus(next: ConnectionStatus) {
    setConnectionStatus(next)
    if (next === 'connected') return
    if (next === 'avatar-required') {
      onAvatarRequired()
      return
    }

    const terminal = next === 'replaced' || next === 'expired' || next === 'left'
    chat.resetConnection(terminal)
    if (terminal) {
      setAppearance(null)
      setOpenPanel(null)
    }
  }

  async function saveAppearance(draft: Appearance, signal: AbortSignal) {
    const game = gameRef.current
    if (!game) throw new Error('항구 연결을 확인해 주세요.')
    await game.saveAppearance(draft, signal)
  }

  const equipmentStatus = connectionStatus === 'connected' ? 'ready' : connectionStatus === 'error' ? 'error' : 'loading'

  return (
    <main className="harbor-page" aria-label="코디버스 항구">
      <PhaserGame
        ref={gameRef}
        playerId={playerId}
        inputEnabled={status !== 'logging-out' && openPanel === null}
        loggingOut={status === 'logging-out'}
        onOpenPanel={setOpenPanel}
        onSessionExpired={onSessionExpired}
        onConnectionStatus={handleConnectionStatus}
        onAppearance={setAppearance}
        onChatReady={setChatReady}
        onChatMessage={chat.receive}
        onChatError={chat.receiveError}
        onChatReset={() => chat.resetConnection(false)}
      />

      <header className="harbor-header">
        <div className="harbor-hud-left">
          <div className="harbor-guide">
            <h1 className="harbor-title">항구</h1>
            <p className="harbor-controls">WASD · 방향키로 이동 · F 손인사</p>
          </div>
          {showChat && (
            <HarborChat
              playerId={playerId}
              draft={chat.draft}
              channel={chat.channel}
              messages={chat.messages}
              sending={chat.sending}
              rateLimited={chat.rateLimited}
              notice={chat.notice}
              ready={canChat}
              onDraftChange={chat.changeDraft}
              onChannelChange={chat.changeChannel}
              onSend={() => chat.send((request) => gameRef.current?.sendChat(request) ?? false)}
            />
          )}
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

      {openPanel && (
        <HarborPanel
          key={openPanel}
          panel={openPanel}
          playerId={playerId}
          questionReady={connectionStatus === 'connected' && status !== 'logging-out'}
          onClose={() => setOpenPanel(null)}
          appearance={appearance}
          equipmentStatus={equipmentStatus}
          onRetryEquipment={() => gameRef.current?.refreshEquipment()}
          onSave={saveAppearance}
          onSaved={() => setOpenPanel(null)}
          onSessionExpired={onSessionExpired}
        />
      )}
    </main>
  )
}
