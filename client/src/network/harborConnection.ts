import { getSession } from '../api/auth'
import { ApiError, apiUrl } from '../api/http'
import { readHarborMessage } from './harborMessages'
import type { HarborMessage, HarborSnapshot, MovementState, PlayerState } from './harborMessages'

export type ConnectionStatus = 'connecting' | 'connected' | 'reconnecting' | 'error' | 'replaced' | 'expired' | 'left'

interface ConnectionOptions {
  playerId: string
  onStatus: (status: ConnectionStatus) => void
  onMessage: (message: HarborMessage) => void
}

const RETRY_DELAYS = [0, 500, 1000, 2000, 5000, 5000]
const CONNECT_TIMEOUT_MS = 10_000

function harborUrl() {
  const url = new URL(apiUrl('/ws/harbor'), window.location.origin)
  url.protocol = url.protocol === 'https:' ? 'wss:' : 'ws:'
  return url.href
}

export class HarborConnection {
  private readonly options: ConnectionOptions
  private socket?: WebSocket
  private timer?: number
  private sessionRequest?: AbortController
  private status: ConnectionStatus = 'connecting'
  private attempts = 0
  private joined = false
  private suspended = false
  private disposed = false
  private seq = 0
  private correctedSeq = -1
  private snapshot?: HarborSnapshot
  private readonly players = new Map<string, PlayerState>()

  constructor(options: ConnectionOptions) {
    this.options = options
  }

  getSnapshot(): HarborSnapshot | undefined {
    if (this.snapshot) return { ...this.snapshot, players: [...this.players.values()] }
  }

  private show(status: ConnectionStatus) {
    this.status = status
    this.options.onStatus(status)
  }

  start() {
    if (this.disposed || this.suspended || this.socket || this.timer !== undefined) return
    this.attempts = 0
    this.connect()
  }

  private connect() {
    if (this.disposed || this.suspended) return
    this.snapshot = undefined
    this.players.clear()
    this.seq = 0
    this.correctedSeq = -1
    this.show(this.joined ? 'reconnecting' : 'connecting')
    let socket: WebSocket
    try {
      socket = new WebSocket(harborUrl())
    } catch {
      this.failedConnection()
      return
    }
    this.socket = socket
    this.timer = window.setTimeout(() => {
      if (this.socket === socket) this.failSocket()
    }, CONNECT_TIMEOUT_MS)
    socket.addEventListener('message', (event) => {
      if (this.socket !== socket || this.disposed) return
      const message = readHarborMessage(event.data)
      if (message) this.receive(message)
    })
    socket.addEventListener('close', () => {
      if (this.socket === socket) this.failSocket()
    })
    socket.addEventListener('error', () => {
      if (this.socket === socket) this.failSocket()
    })
  }

  private receive(message: HarborMessage) {
    if (message.type === 'SESSION_EXPIRED' || message.type === 'SESSION_REPLACED') {
      this.stop(message.type === 'SESSION_EXPIRED' ? 'expired' : 'replaced')
      return
    }
    if (message.type === 'HARBOR_SNAPSHOT') {
      const { payload } = message
      if (payload.mapId !== 'harbor' || payload.self.playerId !== this.options.playerId) {
        this.stop('error')
        return
      }
      this.snapshot = payload
      this.players.clear()
      for (const player of payload.players) {
        if (player.playerId !== payload.self.playerId) this.players.set(player.playerId, player)
      }
      window.clearTimeout(this.timer)
      this.timer = undefined
      this.cancelSessionCheck()
      this.joined = true
      this.attempts = 0
      this.options.onMessage(message)
      if (this.socket) this.show('connected')
      return
    }
    if (!this.snapshot) {
      if (message.type === 'ERROR') this.options.onMessage(message)
      return
    }
    switch (message.type) {
      case 'PLAYER_JOINED': {
        const { player } = message.payload
        if (player.playerId !== this.options.playerId) this.players.set(player.playerId, player)
        break
      }
      case 'PLAYER_MOVED': {
        const player = this.players.get(message.payload.playerId)
        if (player) this.players.set(player.playerId, { ...player, ...message.payload })
        break
      }
      case 'PLAYER_LEFT':
        this.players.delete(message.payload.playerId)
        break
      case 'POSITION_CORRECTED': {
        if (message.payload.seq <= this.correctedSeq) return
        const { seq, ...movement } = message.payload
        this.correctedSeq = seq
        this.snapshot.self = { ...this.snapshot.self, ...movement }
        break
      }
    }
    this.options.onMessage(message)
  }

  private closeSocket() {
    window.clearTimeout(this.timer)
    this.timer = undefined
    const socket = this.socket
    this.socket = undefined
    this.snapshot = undefined
    this.players.clear()
    socket?.close()
  }

  private failSocket() {
    this.closeSocket()
    this.failedConnection()
  }

  private failedConnection() {
    if (this.suspended || this.disposed) return
    this.show(this.joined ? 'reconnecting' : 'connecting')
    // 재접속을 세션 조회 완료까지 지연하지 않는다. 401은 별도로 처리한다.
    if (!this.sessionRequest) {
      const request = new AbortController()
      this.sessionRequest = request
      const timeout = window.setTimeout(() => request.abort(), CONNECT_TIMEOUT_MS)
      void getSession(request.signal).then((session) => {
        if (this.sessionRequest === request && session.playerId !== this.options.playerId) this.stop('expired')
      }).catch((error: unknown) => {
        if (this.sessionRequest === request && error instanceof ApiError && error.status === 401) this.stop('expired')
      }).finally(() => {
        window.clearTimeout(timeout)
        if (this.sessionRequest === request) this.sessionRequest = undefined
      })
    }
    if (!this.joined || this.attempts >= RETRY_DELAYS.length) {
      this.show('error')
      return
    }
    this.timer = window.setTimeout(() => {
      this.timer = undefined
      this.connect()
    }, RETRY_DELAYS[this.attempts++])
  }

  private cancelSessionCheck() {
    this.sessionRequest?.abort()
    this.sessionRequest = undefined
  }

  setSuspended(suspended: boolean) {
    if (this.suspended === suspended) return
    this.suspended = suspended
    if (suspended) {
      this.cancelSessionCheck()
      if (!this.socket) {
        window.clearTimeout(this.timer)
        this.timer = undefined
      }
    } else if (!this.socket && this.status !== 'replaced' && this.status !== 'left' && this.status !== 'expired') {
      this.start()
    }
  }

  sendMove(state: MovementState) {
    if (!this.canSend()) return false
    this.socket?.send(JSON.stringify({ type: 'MOVE', payload: { ...state, seq: ++this.seq } }))
    return true
  }

  wave() {
    if (this.canSend()) this.socket?.send(JSON.stringify({ type: 'WAVE', payload: {} }))
  }

  private canSend() {
    return this.status === 'connected' && this.socket?.readyState === WebSocket.OPEN
  }

  leave() {
    if (this.canSend()) this.socket?.send(JSON.stringify({ type: 'LEAVE', payload: {} }))
    this.stop('left')
    this.joined = false
  }

  stop(status: 'error' | 'replaced' | 'expired' | 'left') {
    this.cancelSessionCheck()
    this.closeSocket()
    this.show(status)
  }

  destroy() {
    this.disposed = true
    this.cancelSessionCheck()
    this.closeSocket()
  }
}
