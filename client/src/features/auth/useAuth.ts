import { useCallback, useEffect, useRef, useState } from 'react'
import { getLoginUrl, getSession, logout, recordActivity } from '../../api/auth'
import type { Session } from '../../api/auth'
import { ApiError } from '../../api/http'

type EntryStatus =
  | 'checking'
  | 'redirecting'
  | 'signed-out'
  | 'not-member'
  | 'auth-failed'
  | 'session-error'
  | 'expired'

type ActiveSession = {
  status: 'authenticated' | 'logout-error'
  session: Session
}

type AuthState =
  | { status: EntryStatus }
  | ActiveSession
  | { status: 'logging-out'; session: Session }

type AuthCallback = 'ok' | 'not-member' | 'failed' | null

interface AuthActions {
  login: () => void
  retry: () => void
  logout: () => void
  expire: () => void
}

const ACTIVITY_INTERVAL_MS = 30_000
const REQUEST_TIMEOUT_MS = 15_000
const EXPIRY_RECHECK_MS = 30_000

function readCallback(): AuthCallback {
  const result = new URLSearchParams(window.location.search).get('auth')
  return result === 'ok' || result === 'not-member' || result === 'failed' ? result : null
}

function removeCallback() {
  const url = new URL(window.location.href)
  if (url.searchParams.has('auth')) {
    url.searchParams.delete('auth')
    window.history.replaceState(window.history.state, '', url)
  }
}

function hasActiveSession(state: AuthState): state is ActiveSession {
  return state.status === 'authenticated' || state.status === 'logout-error'
}

function isSessionRequired(error: unknown) {
  return error instanceof ApiError && error.status === 401
}

export function useAuth() {
  const [initialCallback] = useState(readCallback)
  const [state, setState] = useState<AuthState>({ status: 'checking' })
  const actions = useRef<AuthActions | null>(null)

  useEffect(() => {
    let callback = initialCallback
    let currentState: AuthState = { status: 'checking' }
    let hadSession = false
    let activeRequest: AbortController | null = null
    let requestTimer: number | undefined
    let expiryTimer: number | undefined
    let activityTimer: number | undefined
    let pendingActivity = false
    let lastActivityRequestAt = -Infinity
    let activityRetryAt = 0

    // 이벤트와 비동기 응답은 같은 상태를 참조하고 React 화면을 함께 갱신한다.
    function show(next: AuthState) {
      currentState = next
      setState(next)
    }

    function clearSessionTimers() {
      window.clearTimeout(expiryTimer)
      window.clearTimeout(activityTimer)
      expiryTimer = undefined
      activityTimer = undefined
    }

    function cancelRequest() {
      const controller = activeRequest
      activeRequest = null
      window.clearTimeout(requestTimer)
      controller?.abort()
    }

    function beginRequest() {
      clearSessionTimers()
      const controller = new AbortController()
      activeRequest = controller
      requestTimer = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
      return controller
    }

    function finishRequest(controller: AbortController) {
      if (activeRequest !== controller) return
      window.clearTimeout(requestTimer)
      activeRequest = null
      scheduleSessionTimers()
    }

    function endSession(status: 'signed-out' | 'expired' | 'not-member' | 'auth-failed') {
      callback = null
      hadSession = false
      pendingActivity = false
      lastActivityRequestAt = -Infinity
      activityRetryAt = 0
      show({ status })
    }

    function showSessionError() {
      pendingActivity = false
      show({ status: 'session-error' })
    }

    function callbackFailure(): 'not-member' | 'auth-failed' | null {
      if (callback === 'not-member') return 'not-member'
      if (callback === 'failed') return 'auth-failed'
      return null
    }

    async function checkSession() {
      if (activeRequest || currentState.status === 'logging-out') return

      const previousStatus = currentState.status
      const controller = beginRequest()

      try {
        const session = await getSession(controller.signal)
        if (activeRequest !== controller) return

        const failure = callbackFailure()
        if (failure) {
          endSession(failure)
          return
        }

        callback = null
        hadSession = true
        show({
          status: previousStatus === 'logout-error' ? 'logout-error' : 'authenticated',
          session,
        })
      } catch (error) {
        if (activeRequest !== controller) return

        const failure = callbackFailure()
        if (failure) {
          endSession(failure)
        } else if (isSessionRequired(error)) {
          endSession(callback === 'ok' ? 'auth-failed' : hadSession ? 'expired' : 'signed-out')
        } else if (!hasActiveSession(currentState)) {
          showSessionError()
        }
      } finally {
        finishRequest(controller)
      }
    }

    function refreshSession() {
      if (activeRequest || currentState.status === 'logging-out') return
      if (!hasActiveSession(currentState) && currentState.status !== 'checking') {
        show({ status: 'checking' })
      }
      void checkSession()
    }

    async function sendActivity() {
      if (activeRequest || !pendingActivity || !hasActiveSession(currentState)) return

      const previous = currentState
      pendingActivity = false
      lastActivityRequestAt = Date.now()
      const controller = beginRequest()

      try {
        const expiresAt = await recordActivity(controller.signal)
        if (activeRequest !== controller) return
        activityRetryAt = 0
        show({
          status: previous.status,
          session: { ...previous.session, expiresAt },
        })
      } catch (error) {
        if (activeRequest !== controller) return

        if (isSessionRequired(error)) {
          endSession('expired')
        } else {
          // 일시적인 HTTP 장애 중에도 항구 연결의 복구를 이어 간다.
          pendingActivity = true
          activityRetryAt = Date.now() + 5000
        }
      } finally {
        finishRequest(controller)
      }
    }

    function scheduleActivity() {
      if (
        !pendingActivity ||
        activeRequest ||
        activityTimer !== undefined ||
        !hasActiveSession(currentState)
      ) {
        return
      }

      const now = Date.now()
      const remaining = Date.parse(currentState.session.expiresAt) - now
      // 실제 입력이 대기 중이면 만료 시각보다 일찍 전송한다.
      const beforeExpiry = remaining > 0 ? Math.max(0, remaining - 1000) : Infinity
      const nextActivity = Math.max(0, lastActivityRequestAt + ACTIVITY_INTERVAL_MS - now)
      activityTimer = window.setTimeout(() => {
        activityTimer = undefined
        void sendActivity()
      }, Math.max(activityRetryAt - now, Math.min(nextActivity, beforeExpiry)))
    }

    function scheduleSessionTimers() {
      if (!hasActiveSession(currentState)) return

      const remaining = Date.parse(currentState.session.expiresAt) - Date.now()
      // PC 시계가 서버보다 앞서 있어도 재조회가 계속 반복되지 않게 한다.
      expiryTimer = window.setTimeout(() => {
        expiryTimer = undefined
        void checkSession()
      }, remaining > 0 ? remaining : EXPIRY_RECHECK_MS)
      scheduleActivity()
    }

    function handleActivity(event: Event) {
      if (!event.isTrusted || document.hidden || !hasActiveSession(currentState)) return
      pendingActivity = true
      scheduleActivity()
    }

    function handleFocus() {
      if (hasActiveSession(currentState) || currentState.status === 'signed-out') {
        refreshSession()
      }
    }

    function handleVisibilityChange() {
      if (document.hidden) {
        // 탭을 떠나기 전 대기 중인 실제 입력을 가능한 한 전송한다.
        void sendActivity()
      } else {
        handleFocus()
      }
    }

    function handlePageShow(event: PageTransitionEvent) {
      if (!event.persisted) return
      if (currentState.status === 'redirecting') {
        refreshSession()
      } else {
        handleFocus()
      }
    }

    function handleLogin() {
      switch (currentState.status) {
        case 'signed-out':
        case 'not-member':
        case 'auth-failed':
        case 'expired':
          show({ status: 'redirecting' })
          try {
            window.location.assign(getLoginUrl())
          } catch {
            endSession('auth-failed')
          }
          break
      }
    }

    async function handleLogout() {
      if (!hasActiveSession(currentState)) return

      const session = currentState.session
      pendingActivity = false
      cancelRequest()
      let controller = beginRequest()
      show({ status: 'logging-out', session })

      try {
        await logout(controller.signal)
        if (activeRequest === controller) {
          endSession('signed-out')
        }
      } catch (error) {
        if (activeRequest !== controller) return

        if (isSessionRequired(error)) {
          endSession('expired')
          return
        }

        // 응답을 받지 못했더라도 서버에서 로그아웃이 완료됐을 수 있다.
        finishRequest(controller)
        controller = beginRequest()

        try {
          const verified = await getSession(controller.signal)
          if (activeRequest === controller) {
            show({ status: 'logout-error', session: verified })
          }
        } catch (verificationError) {
          if (activeRequest !== controller) return

          if (isSessionRequired(verificationError)) {
            endSession('signed-out')
          } else {
            show({ status: 'logout-error', session })
          }
        }
      } finally {
        finishRequest(controller)
      }
    }

    actions.current = {
      login: handleLogin,
      retry: () => {
        if (currentState.status === 'session-error') refreshSession()
      },
      logout: () => void handleLogout(),
      expire: () => {
        cancelRequest()
        clearSessionTimers()
        endSession('expired')
      },
    }

    window.addEventListener('focus', handleFocus)
    window.addEventListener('pageshow', handlePageShow)
    document.addEventListener('visibilitychange', handleVisibilityChange)
    document.addEventListener('keydown', handleActivity)
    document.addEventListener('pointerdown', handleActivity)
    document.addEventListener('input', handleActivity)

    removeCallback()
    void checkSession()

    return () => {
      actions.current = null
      cancelRequest()
      clearSessionTimers()
      window.removeEventListener('focus', handleFocus)
      window.removeEventListener('pageshow', handlePageShow)
      document.removeEventListener('visibilitychange', handleVisibilityChange)
      document.removeEventListener('keydown', handleActivity)
      document.removeEventListener('pointerdown', handleActivity)
      document.removeEventListener('input', handleActivity)
    }
  }, [initialCallback])

  const expire = useCallback(() => actions.current?.expire(), [])

  return {
    state,
    login: () => actions.current?.login(),
    retry: () => actions.current?.retry(),
    logout: () => actions.current?.logout(),
    expire,
  }
}
