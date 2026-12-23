import { isRecord } from '../api/http'
import { isEquipment } from '../features/avatar/equipment'
import type { Equipment } from '../features/avatar/equipment'

export const DIRECTIONS = ['DOWN', 'LEFT', 'RIGHT', 'UP'] as const
export type Direction = (typeof DIRECTIONS)[number]

export interface MovementState {
  x: number
  y: number
  direction: Direction
  moving: boolean
}

export type { Equipment } from '../features/avatar/equipment'

export interface PlayerState extends MovementState {
  playerId: string
  displayName: string
  equipment: Equipment
}

export interface HarborSnapshot {
  mapId: string
  self: PlayerState
  players: PlayerState[]
}

export type ChatChannel = 'GLOBAL' | 'BUBBLE'

export interface ChatRequest {
  channel: ChatChannel
  body: string
  requestId: string
}

export interface ChatMessage {
  playerId: string
  displayName: string
  channel: ChatChannel
  body: string
  sentAt: string
  requestId?: string
}

export interface HarborError {
  code: string
  message: string
  requestId?: string
  retryAfterMs?: number
}

export type HarborMessage =
  | { type: 'HARBOR_SNAPSHOT'; payload: HarborSnapshot }
  | { type: 'PLAYER_JOINED'; payload: { player: PlayerState } }
  | { type: 'PLAYER_MOVED'; payload: MovementState & { playerId: string } }
  | { type: 'POSITION_CORRECTED'; payload: MovementState & { seq: number } }
  | { type: 'PLAYER_LEFT' | 'WAVE'; payload: { playerId: string } }
  | { type: 'EQUIPMENT_CHANGED'; payload: { playerId: string; equipment: Equipment } }
  | { type: 'CHAT_MESSAGE'; payload: ChatMessage }
  | { type: 'SESSION_EXPIRED' | 'SESSION_REPLACED'; payload: Record<string, unknown> }
  | { type: 'ERROR'; payload: HarborError }

export function isDirection(value: unknown): value is Direction {
  return DIRECTIONS.some((direction) => direction === value)
}

function isId(value: unknown): value is string {
  return typeof value === 'string' && value.trim().length > 0
}

function isMovement(value: unknown): value is MovementState {
  return isRecord(value) && typeof value.x === 'number' && Number.isFinite(value.x) &&
    typeof value.y === 'number' && Number.isFinite(value.y) &&
    isDirection(value.direction) && typeof value.moving === 'boolean'
}

function isPlayer(value: unknown): value is PlayerState {
  return isRecord(value) && isId(value.playerId) && isId(value.displayName) &&
    isEquipment(value.equipment) && isMovement(value)
}

export function readHarborMessage(raw: unknown): HarborMessage | undefined {
  if (typeof raw !== 'string') return
  let message: unknown
  try {
    message = JSON.parse(raw)
  } catch {
    return
  }
  if (!isRecord(message) || !isRecord(message.payload)) return
  const { type, payload } = message
  switch (type) {
    case 'HARBOR_SNAPSHOT':
      if (isId(payload.mapId) && isPlayer(payload.self) &&
        Array.isArray(payload.players) && payload.players.every(isPlayer)) {
        return { type, payload: { mapId: payload.mapId, self: payload.self, players: payload.players } }
      }
      break
    case 'PLAYER_JOINED':
      if (isPlayer(payload.player)) return { type, payload: { player: payload.player } }
      break
    case 'PLAYER_MOVED':
      if (isId(payload.playerId) && isMovement(payload)) {
        const { playerId, x, y, direction, moving } = payload
        return { type, payload: { playerId, x, y, direction, moving } }
      }
      break
    case 'POSITION_CORRECTED':
      if (typeof payload.seq === 'number' && Number.isSafeInteger(payload.seq) && payload.seq >= 0 && isMovement(payload)) {
        const { seq, x, y, direction, moving } = payload
        return { type, payload: { seq, x, y, direction, moving } }
      }
      break
    case 'PLAYER_LEFT':
    case 'WAVE':
      if (isId(payload.playerId)) return { type, payload: { playerId: payload.playerId } }
      break
    case 'EQUIPMENT_CHANGED':
      if (isId(payload.playerId) && isEquipment(payload.equipment)) {
        return { type, payload: { playerId: payload.playerId, equipment: payload.equipment } }
      }
      break
    case 'CHAT_MESSAGE':
      if (isId(payload.playerId) && isId(payload.displayName) &&
        (payload.channel === 'GLOBAL' || payload.channel === 'BUBBLE') &&
        isId(payload.body) && typeof payload.sentAt === 'string' && Number.isFinite(Date.parse(payload.sentAt)) &&
        (payload.requestId === undefined || payload.requestId === null || isId(payload.requestId))) {
        const message: ChatMessage = {
          playerId: payload.playerId,
          displayName: payload.displayName,
          channel: payload.channel,
          body: payload.body,
          sentAt: payload.sentAt,
        }
        if (isId(payload.requestId)) message.requestId = payload.requestId
        return { type, payload: message }
      }
      break
    case 'SESSION_EXPIRED':
    case 'SESSION_REPLACED':
      return { type, payload }
    case 'ERROR':
      if (typeof payload.code === 'string' && typeof payload.message === 'string') {
        const error: HarborError = { code: payload.code, message: payload.message }
        if (isId(payload.requestId)) error.requestId = payload.requestId
        if (typeof payload.retryAfterMs === 'number' && Number.isSafeInteger(payload.retryAfterMs) && payload.retryAfterMs >= 0) {
          error.retryAfterMs = payload.retryAfterMs
        }
        return { type, payload: error }
      }
      break
  }
}
