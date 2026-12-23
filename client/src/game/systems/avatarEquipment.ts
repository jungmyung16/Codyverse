import harborSpirit from '../assets/avatar/harbor-spirit/sprite.json'
import babySeal from '../assets/avatar/baby-seal/sprite.json'
import seaOtter from '../assets/avatar/sea-otter/sprite.json'
import catalog from '../assets/items/items.json'
import { SLOT_TYPES } from '../../features/avatar/equipment'
import type { AvatarId, Equipment, EquipmentSlot } from '../../features/avatar/equipment'

const avatars = { 'harbor-spirit': harborSpirit, 'baby-seal': babySeal, 'sea-otter': seaOtter }

export const PLAYER_TEXTURE = harborSpirit.id
export const PLAYER_FRAME_SIZE = harborSpirit.frameWidth
export const PLAYER_GROUND = harborSpirit.ground
export const FRAMES_PER_DIRECTION = harborSpirit.columns

interface AvatarSheet {
  key: string
  url: string
  frameWidth: number
  frameHeight: number
  columns: number
}

interface ItemAsset {
  name: string
  slot: string
  sheet: string
  icon: string
}

const itemsPath = '/game-assets/items/'
const itemAssets: Record<string, ItemAsset> = catalog.items

function avatarSheets(avatarId: AvatarId) {
  const avatar = avatars[avatarId]
  function bodySheet(key: string, file: string): AvatarSheet {
    return {
      key, url: `/game-assets/avatar/${avatarId}/${file}`,
      frameWidth: avatar.frameWidth, frameHeight: avatar.frameHeight, columns: avatar.columns,
    }
  }
  const body = bodySheet(avatarId, avatar.body)
  return {
    body,
    bodyWithHat: avatar.bodyWithHat === avatar.body ? body : bodySheet(`${avatarId}-with-hat`, avatar.bodyWithHat),
    grip: bodySheet(`${avatarId}-grip`, avatar.grip),
  }
}

const sheets = {
  'harbor-spirit': avatarSheets('harbor-spirit'),
  'baby-seal': avatarSheets('baby-seal'),
  'sea-otter': avatarSheets('sea-otter'),
}

export function getAvatarAsset(avatarId: AvatarId) {
  return { name: avatars[avatarId].name, body: sheets[avatarId].body }
}

function itemSheet(id: string, item: ItemAsset): AvatarSheet {
  return {
    key: id, url: itemsPath + item.sheet,
    frameWidth: catalog.frameWidth, frameHeight: catalog.frameHeight, columns: catalog.directions.length,
  }
}

export const AVATAR_SHEETS = [
  ...Object.values(sheets).flatMap(({ body, bodyWithHat, grip }) => body === bodyWithHat ? [body, grip] : [body, bodyWithHat, grip]),
  ...Object.entries(itemAssets).map(([id, item]) => itemSheet(id, item)),
]

export function getItemAsset(id: string, slot: EquipmentSlot) {
  const item = Object.hasOwn(itemAssets, id) ? itemAssets[id] : undefined
  if (item?.slot !== SLOT_TYPES[slot]) return undefined
  return { name: item.name, icon: itemsPath + item.icon, sheet: itemSheet(id, item) }
}

export interface AvatarLayer {
  sheet: AvatarSheet
  frame: number
  x: number
  y: number
}

type Anchor = { hat: number[]; face: number[]; hand: number[] }

// 모든 좌표는 아바타의 발 중앙을 기준으로 한다. Phaser와 미리보기가 같은 규칙을 사용한다.
export function getAvatarLayers(avatarId: AvatarId, equipment: Equipment, frame: number): AvatarLayer[] {
  const avatar = avatars[avatarId]
  const { body, bodyWithHat, grip } = sheets[avatarId]
  const anchors: Record<string, Anchor> = avatar.anchors
  const anchor = anchors[String(frame)]
  if (!anchor) return []
  const direction = Math.floor(frame / FRAMES_PER_DIRECTION)
  const hat = equipment.hat && getItemAsset(equipment.hat, 'hat')
  const face = equipment.faceAccessory && getItemAsset(equipment.faceAccessory, 'faceAccessory')
  const hand = equipment.handheld && getItemAsset(equipment.handheld, 'handheld')
  const bodyX = -PLAYER_GROUND[0]
  const bodyY = -PLAYER_GROUND[1]

  function itemLayer(sheet: AvatarSheet, position: number[]): AvatarLayer {
    return {
      sheet, frame: direction,
      x: bodyX + position[0] - catalog.origin[0],
      y: bodyY + position[1] - catalog.origin[1],
    }
  }

  const layers: AvatarLayer[] = []
  const back = avatar.directions[direction] === 'up'
  if (back && hand) layers.push(itemLayer(hand.sheet, anchor.hand))
  layers.push({ sheet: hat ? bodyWithHat : body, frame, x: bodyX, y: bodyY })
  if (hat) layers.push(itemLayer(hat.sheet, anchor.hat))
  if (!back && face) layers.push(itemLayer(face.sheet, anchor.face))
  if (!back && hand) {
    layers.push(itemLayer(hand.sheet, anchor.hand))
    layers.push({ sheet: grip, frame, x: bodyX, y: bodyY })
  }
  return layers
}
