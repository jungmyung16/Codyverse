import '../styles/entry.css'

type EntryPageProps =
  | { status: 'checking' | 'redirecting' | 'mobile' | 'logging-out' }
  | {
      status: 'signed-out' | 'not-member' | 'auth-failed' | 'expired'
      onLogin: () => void
    }
  | { status: 'session-error'; onRetry: () => void }
  | {
      status: 'authenticated' | 'logout-error'
      displayName: string
      onLogout: () => void
    }

const entryMessages: Record<EntryPageProps['status'], { title: string; description: string }> = {
  'signed-out': {
    title: '코디버스 월드에 오신 걸 환영합니다.',
    description: '코디세이 디스코드 서버 멤버만 입장할 수 있어요.',
  },
  checking: {
    title: '로그인 확인 중',
    description: '로그인 상태를 확인하고 있어요.',
  },
  redirecting: {
    title: '디스코드로 이동 중',
    description: '잠시만 기다려 주세요.',
  },
  authenticated: {
    title: '환영해요!',
    description: '항구 입장을 준비하고 있어요.',
  },
  'logging-out': {
    title: '로그아웃 중',
    description: '로그아웃하고 있어요.',
  },
  'logout-error': {
    title: '로그아웃 실패',
    description: '로그아웃하지 못했어요. 다시 시도해 주세요.',
  },
  'not-member': {
    title: '입장이 제한되었어요',
    description: '코디세이 디스코드 서버 멤버만 입장할 수 있어요.',
  },
  'auth-failed': {
    title: '로그인 확인 실패',
    description: '로그인을 확인하지 못했어요. 다시 로그인해 주세요.',
  },
  'session-error': {
    title: '로그인 확인 실패',
    description: '로그인 상태를 확인하지 못했어요. 다시 시도해 주세요.',
  },
  expired: {
    title: '로그인 시간 만료',
    description: '로그인 시간이 만료되었어요. 다시 로그인해 주세요.',
  },
  mobile: {
    title: 'PC에서 만나요!',
    description: '코디버스는 현재 PC 브라우저에서 이용할 수 있어요. PC에서 다시 접속해 주세요.',
  },
}

export default function EntryPage(props: EntryPageProps) {
  const { title, description } = entryMessages[props.status]
  const isWaiting =
    props.status === 'checking' || props.status === 'redirecting' || props.status === 'logging-out'

  return (
    <main className={props.status === 'mobile' ? 'entry-page entry-page--mobile' : 'entry-page'}>
      <div className="entry-content">
        <h1 className="entry-brand">
          <img
            src="/game-assets/branding/codyverse-logo-v2.png"
            alt="코디버스"
            width={1536}
            height={512}
          />
        </h1>

        <section className="entry-panel" aria-labelledby="entry-title">
          <div className="entry-message" aria-live="polite" aria-atomic="true">
            <h2 id="entry-title" className={props.status === 'authenticated' ? 'entry-user' : undefined}>
              {props.status === 'authenticated' ? `${props.displayName}님, ${title}` : title}
            </h2>
            <p>{description}</p>
          </div>

          {'onLogin' in props && (
            <button className="entry-button" type="button" onClick={props.onLogin}>
              {props.status === 'signed-out' || props.status === 'expired'
                ? '디스코드로 로그인'
                : '디스코드 로그인 다시 시도'}
            </button>
          )}

          {'onRetry' in props && (
            <button className="entry-button" type="button" onClick={props.onRetry}>
              다시 시도
            </button>
          )}

          {'onLogout' in props && (
            <button className="entry-button" type="button" onClick={props.onLogout}>
              {props.status === 'logout-error' ? '로그아웃 다시 시도' : '로그아웃'}
            </button>
          )}

          {isWaiting && (
            <div className="entry-loading" aria-hidden="true">
              <span />
              <span />
              <span />
            </div>
          )}
        </section>
      </div>
    </main>
  )
}
