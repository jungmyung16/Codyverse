import { useEffect, useRef, useState } from 'react'
import type { Game } from 'phaser'

const LOAD_TIMEOUT_MS = 15_000

export default function PhaserGame() {
  const hostRef = useRef<HTMLDivElement>(null)
  const [status, setStatus] = useState<'loading' | 'ready' | 'error'>('loading')
  const [attempt, setAttempt] = useState(0)

  useEffect(() => {
    const host = hostRef.current
    if (!host) return

    let disposed = false
    let failed = false
    let game: Game | undefined

    function destroyGame() {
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
      setStatus('error')
    }

    const loadTimer = window.setTimeout(handleError, LOAD_TIMEOUT_MS)

    async function startGame() {
      try {
        // 인증 이후에만 Phaser와 장면 코드를 불러온다.
        const [Phaser, { HarborScene }] = await Promise.all([
          import('phaser'),
          import('./scenes/HarborScene'),
        ])
        if (disposed || failed || !host.isConnected) return

        game = new Phaser.Game({
          type: Phaser.AUTO,
          parent: host,
          width: Math.max(1, host.clientWidth),
          height: Math.max(1, host.clientHeight),
          scale: {
            mode: Phaser.Scale.RESIZE,
            autoRound: true,
            expandParent: false,
          },
          backgroundColor: '#203c5c',
          pixelArt: true,
          input: false,
          autoFocus: false,
          audio: { noAudio: true },
          scene: [new HarborScene(handleReady, handleError)],
        })
        if (disposed || failed) destroyGame()
      } catch {
        handleError()
      }
    }

    void startGame()

    return () => {
      disposed = true
      window.clearTimeout(loadTimer)
      destroyGame()
    }
  }, [attempt])

  function retry() {
    setStatus('loading')
    setAttempt((previous) => previous + 1)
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
    </div>
  )
}
