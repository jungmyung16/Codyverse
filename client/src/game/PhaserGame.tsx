import { useEffect, useImperativeHandle, useRef, useState } from 'react'
import type { Ref } from 'react'
import type { Game } from 'phaser'
import type { HarborScene } from './scenes/HarborScene'
import type { HarborPanelKind } from '../features/harbor/HarborPanel'
import { HarborConnection } from '../network/harborConnection'
import type { ConnectionStatus } from '../network/harborConnection'
import type { Equipment } from '../features/avatar/equipment'
import type { ChatMessage, ChatRequest, HarborError } from '../network/harborMessages'
import { CHAT_BUBBLE_DURATION_MS } from './entities/ChatBubble'

const LOAD_TIMEOUT_MS = 15_000

export interface PhaserGameHandle {
  saveEquipment: (equipment: Equipment, signal: AbortSignal) => Promise<void>
  refreshEquipment: () => void
  sendChat: (request: ChatRequest) => boolean
}

interface PhaserGameProps {
  ref?: Ref<PhaserGameHandle>
  playerId: string
  inputEnabled: boolean
  loggingOut: boolean
  onOpenPanel: (panel: HarborPanelKind | null) => void
  onSessionExpired: () => void
  onEquipment: (equipment: Equipment) => void
  onConnectionStatus: (status: ConnectionStatus) => void
  onChatReady: (ready: boolean) => void
  onChatMessage: (message: ChatMessage) => void
  onChatError: (error: HarborError) => void
  onChatReset: () => void
}

export default function PhaserGame({
  ref, playerId, inputEnabled, loggingOut, onOpenPanel, onSessionExpired, onEquipment, onConnectionStatus,
  onChatReady, onChatMessage, onChatError, onChatReset,
}: PhaserGameProps) {
  const hostRef = useRef<HTMLDivElement>(null)
  const sceneRef = useRef<HarborScene | null>(null)
  const connectionRef = useRef<HarborConnection | null>(null)
  const sceneOptions = useRef({
    inputEnabled, loggingOut, onOpenPanel, onSessionExpired, onEquipment, onConnectionStatus,
    onChatMessage, onChatError, onChatReset,
  })
  const [status, setStatus] = useState<'loading' | 'ready' | 'error'>('loading')
  const [connectionStatus, setConnectionStatus] = useState<ConnectionStatus>('connecting')
  const [attempt, setAttempt] = useState(0)
  const [nearQuestionBoard, setNearQuestionBoard] = useState(false)
  const [requestError, setRequestError] = useState('')
  const ready = status === 'ready' && connectionStatus === 'connected'
  const canChat = ready && !loggingOut

  useEffect(() => {
    onChatReady(canChat)
  }, [canChat, onChatReady])

  useImperativeHandle(ref, () => ({
    async saveEquipment(equipment, signal) {
      const connection = connectionRef.current
      if (!connection) throw new Error('항구 연결을 확인해 주세요.')
      await connection.saveEquipment(equipment, signal)
    },
    refreshEquipment() {
      connectionRef.current?.refreshEquipment()
    },
    sendChat(request) {
      return canChat && (connectionRef.current?.sendChat(request) ?? false)
    },
  }), [canChat])

  useEffect(() => {
    sceneOptions.current = {
      inputEnabled, loggingOut, onOpenPanel, onSessionExpired, onEquipment, onConnectionStatus,
      onChatMessage, onChatError, onChatReset,
    }
    sceneRef.current?.setInputEnabled(inputEnabled)
    connectionRef.current?.setSuspended(loggingOut)
  }, [inputEnabled, loggingOut, onOpenPanel, onSessionExpired, onEquipment, onConnectionStatus, onChatMessage, onChatError, onChatReset])

  useEffect(() => {
    const host = hostRef.current
    if (!host) return

    let disposed = false
    let failed = false
    let game: Game | undefined
    let connected = false
    let sceneReady = false
    const pendingBubbles = new Map<string, { body: string; expiresAt: number }>()
    const connection = new HarborConnection({
      playerId,
      onStatus: (next) => {
        if (disposed || failed) return
        connected = next === 'connected'
        sceneRef.current?.setConnected(connected)
        setConnectionStatus(next)
        sceneOptions.current.onConnectionStatus(next)
        if (!connected) {
          pendingBubbles.clear()
          setRequestError('')
        }
        if (next === 'expired') sceneOptions.current.onSessionExpired()
      },
      onMessage: (message) => {
        if (disposed || failed) return
        try {
          if (message.type === 'ERROR') {
            if (message.payload.requestId !== undefined) sceneOptions.current.onChatError(message.payload)
            else setRequestError(message.payload.message)
            return
          }
          if (message.type === 'CHAT_MESSAGE') {
            const chatMessage = message.payload
            sceneOptions.current.onChatMessage(chatMessage)
            if (chatMessage.channel === 'BUBBLE') {
              const expiresAt = performance.now() + CHAT_BUBBLE_DURATION_MS
              if (sceneReady) {
                sceneRef.current?.showChatBubble(chatMessage.playerId, chatMessage.body, expiresAt)
              } else {
                const snapshot = connection.getSnapshot()
                if (snapshot && (chatMessage.playerId === snapshot.self.playerId ||
                  snapshot.players.some((player) => player.playerId === chatMessage.playerId))) {
                  pendingBubbles.set(chatMessage.playerId, { body: chatMessage.body, expiresAt })
                }
              }
            }
            return
          }
          if (message.type === 'PLAYER_LEFT') pendingBubbles.delete(message.payload.playerId)
          if (message.type === 'HARBOR_SNAPSHOT') {
            pendingBubbles.clear()
            sceneOptions.current.onChatReset()
          }
          sceneRef.current?.receive(message)
          if (message.type === 'HARBOR_SNAPSHOT') {
            sceneOptions.current.onEquipment(message.payload.self.equipment)
          } else if (message.type === 'EQUIPMENT_CHANGED' && message.payload.playerId === playerId) {
            sceneOptions.current.onEquipment(message.payload.equipment)
          }
        } catch (error) {
          console.error('항구 이벤트를 반영하지 못했습니다.', error)
          handleError()
        }
      },
    })
    connectionRef.current = connection

    function destroyGame() {
      pendingBubbles.clear()
      sceneReady = false
      connection.destroy()
      connectionRef.current = null
      sceneRef.current?.setConnected(false)
      sceneRef.current?.setInputEnabled(false)
      sceneRef.current = null
      game?.destroy(true)
      game = undefined
    }

    function handleReady() {
      if (disposed || failed) return
      sceneReady = true
      for (const [id, bubble] of pendingBubbles) {
        sceneRef.current?.showChatBubble(id, bubble.body, bubble.expiresAt)
      }
      pendingBubbles.clear()
      setStatus('ready')
    }

    function handleError() {
      if (disposed || failed) return
      failed = true
      window.clearTimeout(loadTimer)
      destroyGame()
      setNearQuestionBoard(false)
      setStatus('error')
      sceneOptions.current.onConnectionStatus('error')
      sceneOptions.current.onOpenPanel(null)
    }

    const loadTimer = window.setTimeout(handleError, LOAD_TIMEOUT_MS)

    async function startGame(hostElement: HTMLDivElement) {
      try {
        // 인증 이후에만 Phaser와 장면 코드를 불러온다.
        const [Phaser, { HarborScene }] = await Promise.all([
          import('phaser'),
          import('./scenes/HarborScene'),
        ])
        if (disposed || failed || !hostElement.isConnected) return

        const harborScene = new HarborScene({
          connection,
          inputEnabled: sceneOptions.current.inputEnabled,
          onReady: handleReady,
          onAssetsReady: () => window.clearTimeout(loadTimer),
          onError: handleError,
          onQuestionBoardNearby: (nearby) => {
            if (!disposed && !failed) setNearQuestionBoard(nearby)
          },
          onOpenQuestionBoard: () => {
            if (!disposed && !failed) sceneOptions.current.onOpenPanel('question')
          },
        })
        sceneRef.current = harborScene
        harborScene.setConnected(connected)

        game = new Phaser.Game({
          type: Phaser.AUTO,
          parent: hostElement,
          width: Math.max(1, hostElement.clientWidth),
          height: Math.max(1, hostElement.clientHeight),
          scale: {
            mode: Phaser.Scale.RESIZE,
            autoRound: true,
            expandParent: false,
          },
          backgroundColor: '#203c5c',
          pixelArt: true,
          roundPixels: true,
          input: false,
          autoFocus: false,
          audio: { noAudio: true },
          scene: [harborScene],
        })
        if (disposed || failed) destroyGame()
      } catch {
        handleError()
      }
    }

    // StrictMode의 초기 효과 정리가 끝난 뒤 실제 연결을 시작한다.
    queueMicrotask(() => {
      if (disposed || failed) return
      connection.setSuspended(sceneOptions.current.loggingOut)
      connection.start()
      void startGame(host)
    })

    return () => {
      disposed = true
      window.clearTimeout(loadTimer)
      destroyGame()
    }
  }, [attempt, playerId])

  function retry() {
    if (loggingOut) return
    setRequestError('')
    if (status === 'error') {
      setNearQuestionBoard(false)
      setConnectionStatus('connecting')
      setStatus('loading')
      setAttempt((previous) => previous + 1)
    } else {
      connectionRef.current?.start()
    }
  }

  const canInteract = ready && inputEnabled && !loggingOut
  const showCanvas = status === 'ready' && connectionStatus !== 'left' && connectionStatus !== 'replaced'

  function openItems() {
    if (!canInteract) return
    sceneRef.current?.setInputEnabled(false)
    onOpenPanel('items')
  }

  function leave() {
    sceneRef.current?.setInputEnabled(false)
    connectionRef.current?.leave()
  }

  const message = status === 'error' ? '항구를 불러오지 못했어요.'
    : connectionStatus === 'error' ? '항구에 연결하지 못했어요.'
    : connectionStatus === 'replaced' ? '다른 창에서 접속했어요.'
    : connectionStatus === 'left' ? '항구에서 나왔어요.'
    : connectionStatus === 'reconnecting' ? '연결이 끊겼어요. 다시 연결하고 있어요.'
    : connectionStatus === 'expired' ? '로그인 시간이 만료되었어요.'
    : '항구를 불러오고 있어요.'
  const canRetry = status === 'error' || connectionStatus === 'error' || connectionStatus === 'replaced' || connectionStatus === 'left'

  return (
    <div className="harbor-stage" data-connection={connectionStatus}>
      <div
        key={attempt}
        ref={hostRef}
        className={`harbor-canvas${showCanvas ? ' harbor-canvas--ready' : ''}`}
        aria-hidden="true"
      />

      {!ready && (
        <div className="harbor-stage-message">
          <p role={canRetry ? 'alert' : 'status'}>{message}</p>
          {canRetry && (
            <button className="harbor-button" type="button" onClick={retry} disabled={loggingOut}>
              {connectionStatus === 'replaced' || connectionStatus === 'left' ? '다시 입장' : '다시 시도'}
            </button>
          )}
        </div>
      )}

      {ready && (
        <>
          {canInteract && nearQuestionBoard && (
            <div className="harbor-interaction-hint" role="status">
              <kbd>E</kbd>
              <span>오늘의 질문</span>
            </div>
          )}
          {requestError && (
            <div className="harbor-request-error" role="alert">
              {requestError}
              <button type="button" className="harbor-button" onClick={() => setRequestError('')}>닫기</button>
            </div>
          )}
          <div className="harbor-actions">
            <button className="harbor-button" type="button" disabled={!canInteract} onClick={leave}>항구 나가기</button>
            <button className="harbor-button" type="button" disabled={!canInteract} onClick={openItems}>아이템</button>
          </div>
        </>
      )}
    </div>
  )
}
