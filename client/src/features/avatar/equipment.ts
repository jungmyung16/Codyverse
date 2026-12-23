import { isRecord } from '../../api/http'

export const EQUIPMENT_SLOTS = ['hat', 'faceAccessory', 'handheld'] as const
export type EquipmentSlot = (typeof EQUIPMENT_SLOTS)[number]

export interface Equipment {
  hat: string | null
  faceAccessory: string | null
  handheld: string | null
}

export const AVATAR_IDS = ['harbor-spirit', 'baby-seal', 'sea-otter'] as const
export type AvatarId = (typeof AVATAR_IDS)[number]

export interface Appearance {
  avatarId: AvatarId
  equipment: Equipment
}

export interface AvatarSelection {
  avatarId: AvatarId | null
  equipment: Equipment
}

export function isAvatarId(value: unknown): value is AvatarId {
  return AVATAR_IDS.some((id) => id === value)
}

export function isAvatarSelection(value: unknown): value is AvatarSelection {
  return isRecord(value) && (value.avatarId === null || isAvatarId(value.avatarId)) && isEquipment(value.equipment)
}

export function isAppearance(value: unknown): value is Appearance {
  return isAvatarSelection(value) && value.avatarId !== null
}

export function sameAppearance(first: Appearance, second: Appearance) {
  return first.avatarId === second.avatarId && sameEquipment(first.equipment, second.equipment)
}

export const EMPTY_EQUIPMENT: Equipment = { hat: null, faceAccessory: null, handheld: null }

export const SLOT_TYPES = {
  hat: 'HAT',
  faceAccessory: 'FACE_ACCESSORY',
  handheld: 'HANDHELD',
} as const

export type SlotType = (typeof SLOT_TYPES)[EquipmentSlot]

export const SLOT_LABELS: Record<EquipmentSlot, string> = {
  hat: '모자',
  faceAccessory: '얼굴 장식',
  handheld: '휴대품',
}

export interface AvatarItem {
  id: string
  name: string
  slotType: SlotType
}

export function isSlotType(value: unknown): value is SlotType {
  return Object.values(SLOT_TYPES).some((slot) => slot === value)
}

export function equipmentSlot(slotType: SlotType): EquipmentSlot {
  const slot = EQUIPMENT_SLOTS.find((key) => SLOT_TYPES[key] === slotType)
  if (!slot) throw new Error('알 수 없는 아이템 슬롯입니다.')
  return slot
}

export function isEquipment(value: unknown): value is Equipment {
  return isRecord(value) && EQUIPMENT_SLOTS.every((slot) => {
    const id = value[slot]
    return id === null || (typeof id === 'string' && id.trim() !== '')
  })
}

export function sameEquipment(first: Equipment, second: Equipment) {
  return EQUIPMENT_SLOTS.every((slot) => first[slot] === second[slot])
}
