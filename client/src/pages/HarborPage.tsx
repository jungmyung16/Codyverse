import PhaserGame from '../game/PhaserGame'
import '../styles/harbor.css'

interface HarborPageProps {
  status: 'authenticated' | 'logging-out' | 'logout-error'
  displayName: string
  onLogout: () => void
}

export default function HarborPage({ status, displayName, onLogout }: HarborPageProps) {
  return (
    <main className="harbor-page" aria-label="코디버스 항구">
      <PhaserGame />

      <header className="harbor-header">
        <h1 className="harbor-preview-title">항구 미리보기</h1>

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
    </main>
  )
}
