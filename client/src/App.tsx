import { useAuth } from './features/auth/useAuth'
import EntryPage from './pages/EntryPage'
import AuthenticatedEntry from './pages/AuthenticatedEntry'

function isMobileDevice() {
  const { userAgent, maxTouchPoints } = window.navigator
  const isMobile = /Android|iPhone|iPad|iPod|Mobile|Tablet|Kindle|Silk|PlayBook/i.test(userAgent)
  const isDesktopModeIPad = /Macintosh/i.test(userAgent) && maxTouchPoints > 1

  return isMobile || isDesktopModeIPad
}

function PcEntry() {
  const { state, login, retry, logout, expire } = useAuth()

  switch (state.status) {
    case 'authenticated':
    case 'logout-error':
    case 'logging-out':
      return (
        <AuthenticatedEntry
          key={state.session.playerId}
          status={state.status}
          displayName={state.session.displayName}
          playerId={state.session.playerId}
          onLogout={logout}
          onSessionExpired={expire}
        />
      )
    case 'session-error':
      return <EntryPage status="session-error" onRetry={retry} />
    case 'checking':
    case 'redirecting':
      return <EntryPage status={state.status} />
    default:
      return <EntryPage status={state.status} onLogin={login} />
  }
}

function App() {
  return isMobileDevice() ? <EntryPage status="mobile" /> : <PcEntry />
}

export default App
