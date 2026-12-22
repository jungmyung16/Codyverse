import avatar from '../assets/avatar/harbor-spirit/sprite.json'
import catalog from '../assets/items/items.json'
import { SLOT_TYPES } from '../../features/avatar/equipment'
import type { Equipment, EquipmentSlot } from '../../features/avatar/equipment'

export const PLAYER_TEXTURE = avatar.id
export const PLAYER_FRAME_SIZE = avatar.frameWidth
export const PLAYER_GROUND = avatar.ground
export const FRAMES_PER_DIRECTION = avatar.columns
export const DIRECTIONS = ['DOWN', 'LEFT', 'RIGHT', 'UP'] as const
export type Direction = (typeof DIRECTIONS)[number]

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

const avatarPath = `/game-assets/avatar/${avatar.id}/`
const itemsPath = '/game-assets/items/'
const itemAssets: Record<string, ItemAsset> = catalog.items

function bodySheet(key: string, file: string): AvatarSheet {
  return {
    key, url: avatarPath + file,
    frameWidth: avatar.frameWidth, frameHeight: avatar.frameHeight, columns: avatar.columns,
  }
}

const body = bodySheet(PLAYER_TEXTURE, avatar.body)
const bodyWithHat = bodySheet(`${PLAYER_TEXTURE}-with-hat`, avatar.bodyWithHat)
const grip = bodySheet(`${PLAYER_TEXTURE}-grip`, avatar.grip)

function itemSheet(id: string, item: ItemAsset): AvatarSheet {
  return {
    key: id, url: itemsPath + item.sheet,
    frameWidth: catalog.frameWidth, frameHeight: catalog.frameHeight, columns: catalog.directions.length,
  }
}

export const AVATAR_SHEETS = [body, bodyWithHat, grip, ...Object.entries(itemAssets).map(([id, item]) => itemSheet(id, item))]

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
const anchors: Record<string, Anchor> = avatar.anchors

// 모든 좌표는 아바타의 발 중앙을 기준으로 한다. Phaser와 미리보기가 같은 규칙을 사용한다.
export function getAvatarLayers(equipment: Equipment, frame: number): AvatarLayer[] {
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
  const back = DIRECTIONS[direction] === 'UP'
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
