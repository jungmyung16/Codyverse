import EntryPage from './pages/EntryPage'

function App() {
  function handleLogin() {
    window.location.assign('/oauth2/authorization/discord')
  }

  return <EntryPage status="signed-out" onLogin={handleLogin} />
}

export default App
