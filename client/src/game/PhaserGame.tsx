import { useEffect, useRef, useState } from 'react'
import type { Game } from 'phaser'
import type { HarborScene } from './scenes/HarborScene'
import type { HarborPanelKind } from '../features/harbor/HarborPanel'
import { EMPTY_EQUIPMENT } from '../features/avatar/equipment'
import type { Equipment } from '../features/avatar/equipment'

const LOAD_TIMEOUT_MS = 15_000

interface PhaserGameProps {
  displayName: string
  inputEnabled: boolean
  equipment: Equipment | null
  onOpenPanel: (panel: HarborPanelKind) => void
}

export default function PhaserGame({ displayName, inputEnabled, equipment, onOpenPanel }: PhaserGameProps) {
  const hostRef = useRef<HTMLDivElement>(null)
  const sceneRef = useRef<HarborScene | null>(null)
  const sceneOptions = useRef({ displayName, inputEnabled, equipment, onOpenPanel })
  const [status, setStatus] = useState<'loading' | 'ready' | 'error'>('loading')
  const [attempt, setAttempt] = useState(0)
  const [nearQuestionBoard, setNearQuestionBoard] = useState(false)

  useEffect(() => {
    sceneOptions.current = { displayName, inputEnabled, equipment, onOpenPanel }
    sceneRef.current?.setDisplayName(displayName)
    sceneRef.current?.setInputEnabled(inputEnabled)
    sceneRef.current?.setEquipment(equipment)
  }, [displayName, inputEnabled, equipment, onOpenPanel])

  useEffect(() => {
    const host = hostRef.current
    if (!host) return

    let disposed = false
    let failed = false
    let game: Game | undefined

    function destroyGame() {
      sceneRef.current?.setInputEnabled(false)
      sceneRef.current = null
      game?.destroy(true)
      game = undefined
    }

    function handleReady() {
      if (disposed || failed) return
      window.clearTimeout(loadTimer)
      setStatus('ready')
    }

    function handleError() {
      if (disposed || failed) return
      failed = true
      window.clearTimeout(loadTimer)
      destroyGame()
      setNearQuestionBoard(false)
      setStatus('error')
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
          displayName: sceneOptions.current.displayName,
          inputEnabled: sceneOptions.current.inputEnabled,
          equipment: sceneOptions.current.equipment ?? EMPTY_EQUIPMENT,
          onReady: handleReady,
          onError: handleError,
          onQuestionBoardNearby: (nearby) => {
            if (!disposed && !failed) setNearQuestionBoard(nearby)
          },
          onOpenQuestionBoard: () => {
            if (!disposed && !failed) sceneOptions.current.onOpenPanel('question')
          },
        })
        sceneRef.current = harborScene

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

    void startGame(host)

    return () => {
      disposed = true
      window.clearTimeout(loadTimer)
      destroyGame()
    }
  }, [attempt])

  function retry() {
    setNearQuestionBoard(false)
    setStatus('loading')
    setAttempt((previous) => previous + 1)
  }

  function openItems() {
    if (status !== 'ready' || !inputEnabled) return
    sceneRef.current?.setInputEnabled(false)
    onOpenPanel('items')
  }

  return (
    <div className="harbor-stage">
      <div
        key={attempt}
        ref={hostRef}
        className={`harbor-canvas${status === 'ready' ? ' harbor-canvas--ready' : ''}`}
        aria-hidden="true"
      />

      {status === 'loading' && (
        <div className="harbor-stage-message" role="status">
          항구를 불러오고 있어요.
        </div>
      )}

      {status === 'error' && (
        <div className="harbor-stage-message">
          <p role="alert">항구를 불러오지 못했어요.</p>
          <button className="harbor-button" type="button" onClick={retry}>
            다시 시도
          </button>
        </div>
      )}

      {status === 'ready' && (
        <>
          {inputEnabled && nearQuestionBoard && (
            <div className="harbor-interaction-hint" role="status">
              <kbd>E</kbd>
              <span>오늘의 질문</span>
            </div>
          )}
          <button className="harbor-button harbor-items-button" type="button" disabled={!inputEnabled} onClick={openItems}>
            아이템
          </button>
        </>
      )}
    </div>
  )
}
