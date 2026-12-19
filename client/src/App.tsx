import { getLoginUrl } from './api/auth'
import EntryPage from './pages/EntryPage'

function isMobileDevice() {
  const { userAgent, maxTouchPoints } = window.navigator
  const isMobile = /Android|iPhone|iPad|iPod|Mobile|Tablet|Kindle|Silk|PlayBook/i.test(userAgent)
  const isDesktopModeIPad = /Macintosh/i.test(userAgent) && maxTouchPoints > 1

  return isMobile || isDesktopModeIPad
}

function App() {
  if (isMobileDevice()) {
    return <EntryPage status="mobile" />
  }

  function handleLogin() {
    window.location.assign(getLoginUrl())
  }

  return <EntryPage status="signed-out" onLogin={handleLogin} />
}

export default App
