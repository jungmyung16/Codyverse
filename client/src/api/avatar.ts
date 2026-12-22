import { getCsrfToken } from './auth'
import { isRecord, request } from './http'
import { isEquipment, isSlotType } from '../features/avatar/equipment'
import type { AvatarItem, Equipment } from '../features/avatar/equipment'

export async function getAvatarItems(signal?: AbortSignal): Promise<AvatarItem[]> {
  const response = await request('/api/avatar/items', { signal })
  const data: unknown = await response.json()
  if (!isRecord(data) || !Array.isArray(data.items)) {
    throw new Error('아이템 목록 응답 형식이 올바르지 않습니다.')
  }

  const items = new Map<string, AvatarItem>()
  for (const item of data.items as unknown[]) {
    if (!isRecord(item) || typeof item.id !== 'string' || !item.id.trim() ||
        typeof item.name !== 'string' || !item.name.trim() || !isSlotType(item.slotType) || items.has(item.id)) {
      throw new Error('아이템 목록 응답 형식이 올바르지 않습니다.')
    }
    items.set(item.id, { id: item.id, name: item.name, slotType: item.slotType })
  }
  return [...items.values()]
}

export async function saveEquipment(equipment: Equipment, signal?: AbortSignal): Promise<Equipment> {
  const { headerName, token } = await getCsrfToken(signal)
  const response = await request('/api/avatar/equipment', {
    method: 'PUT',
    headers: { [headerName]: token, 'Content-Type': 'application/json' },
    body: JSON.stringify({
      hat: equipment.hat,
      faceAccessory: equipment.faceAccessory,
      handheld: equipment.handheld,
    }),
    signal,
  })
  const data: unknown = await response.json()
  if (!isEquipment(data)) throw new Error('저장 응답의 장착 정보가 올바르지 않습니다.')
  return data
}
