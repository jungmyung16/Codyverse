import * as Phaser from 'phaser'
import harborMapUrl from '../../../../shared/maps/harbor.json?url'
import { isDirection, Player } from '../entities/Player'
import { AVATAR_SHEETS } from '../systems/avatarEquipment'
import { EMPTY_EQUIPMENT } from '../../features/avatar/equipment'
import type { Equipment } from '../../features/avatar/equipment'
import { canStandAt } from '../systems/harborCollision'
import type { CollisionRectangle, MapSize } from '../systems/harborCollision'
import { MovementInput } from '../systems/MovementInput'

const MAP_KEY = 'harbor-map'
const TILESETS = [
  { name: 'harbor', file: 'spritesheet.png', frameWidth: 16, frameHeight: 16 },
  { name: 'copper_spire', file: 'copper_spire.png', frameWidth: 66, frameHeight: 151 },
  { name: 'oar_dory', file: 'oar_dory.png', frameWidth: 74, frameHeight: 42 },
]

interface HarborSceneOptions {
  displayName: string
  inputEnabled: boolean
  equipment: Equipment
  onReady: () => void
  onError: () => void
  onQuestionBoardNearby: (nearby: boolean) => void
  onOpenQuestionBoard: () => void
}

export class HarborScene extends Phaser.Scene {
  private readonly onReady: () => void
  private readonly onError: () => void
  private readonly onQuestionBoardNearby: (nearby: boolean) => void
  private readonly onOpenQuestionBoard: () => void
  private displayName: string
  private inputEnabled: boolean
  private equipment: Equipment
  private player?: Player
  private movementInput?: MovementInput
  private mapSize?: MapSize
  private obstacles: CollisionRectangle[] = []
  private questionBoardArea?: Phaser.Geom.Rectangle
  private nearQuestionBoard = false

  constructor(options: HarborSceneOptions) {
    super('HarborScene')
    this.onReady = options.onReady
    this.onError = options.onError
    this.onQuestionBoardNearby = options.onQuestionBoardNearby
    this.onOpenQuestionBoard = options.onOpenQuestionBoard
    this.displayName = options.displayName
    this.inputEnabled = options.inputEnabled
    this.equipment = options.equipment
  }

  preload() {
    this.load.tilemapTiledJSON(MAP_KEY, harborMapUrl)

    for (const tileset of TILESETS) {
      this.load.spritesheet(tileset.name, `/game-assets/harbor/${tileset.file}`, {
        frameWidth: tileset.frameWidth,
        frameHeight: tileset.frameHeight,
      })
    }

    for (const sheet of AVATAR_SHEETS) {
      this.load.spritesheet(sheet.key, sheet.url, {
        frameWidth: sheet.frameWidth,
        frameHeight: sheet.frameHeight,
      })
    }
  }

  create() {
    this.events.once(Phaser.Scenes.Events.SHUTDOWN, this.cleanup, this)
    this.events.once(Phaser.Scenes.Events.DESTROY, this.cleanup, this)

    try {
      if (!this.cache.tilemap.exists(MAP_KEY) || AVATAR_SHEETS.some((sheet) => !this.textures.exists(sheet.key))) {
        throw new Error('공용 맵 또는 아바타 리소스가 없습니다.')
      }

      const map = this.make.tilemap({ key: MAP_KEY })
      this.mapSize = { width: map.widthInPixels, height: map.heightInPixels }

      for (const tileset of TILESETS) {
        if (!map.addTilesetImage(tileset.name, tileset.name)) {
          throw new Error(`타일셋 로딩 실패: ${tileset.name}`)
        }
      }

      const ground = map.createLayer('ground', 'harbor')
      const decorations = map.createLayer('decorations', 'harbor')
      const foreground = map.createLayer('foreground', 'harbor')
      if (!ground || !decorations || !foreground) throw new Error('필수 타일 레이어가 없습니다.')

      ground.setDepth(-2)
      decorations.setDepth(-1)
      foreground.setDepth(map.heightInPixels + 1)
      this.createObjectLayer(map, 'objects')
      this.createObjectLayer(map, 'canopies', map.heightInPixels + 2)

      const collisionLayer = map.getObjectLayer('collision')
      if (!collisionLayer?.objects.length) throw new Error('충돌 영역이 없습니다.')

      this.obstacles = collisionLayer.objects.map((object) => {
        const { x, y, width, height } = object
        if (
          !object.rectangle || x === undefined || y === undefined ||
          width === undefined || height === undefined || width <= 0 || height <= 0
        ) throw new Error(`잘못된 충돌 영역: ${object.name}`)
        return { x, y, width, height }
      })

      const board = map.getObjectLayer('interactions')?.objects.find((object) => object.name === 'question-board')
      if (
        !board?.rectangle || board.x === undefined || board.y === undefined ||
        board.width === undefined || board.height === undefined || board.width <= 0 || board.height <= 0
      ) throw new Error('게시판 접근 영역이 올바르지 않습니다.')
      this.questionBoardArea = new Phaser.Geom.Rectangle(board.x, board.y, board.width, board.height)

      const spawn = map.getObjectLayer('spawns')?.objects.find((object) => object.name === 'default')
      const direction: unknown = Array.isArray(spawn?.properties)
        ? spawn.properties.find((property) => property.name === 'direction')?.value
        : undefined

      if (
        !spawn?.point || spawn.x === undefined || spawn.y === undefined || !isDirection(direction) ||
        !canStandAt({ x: spawn.x, y: spawn.y }, this.mapSize, this.obstacles)
      ) throw new Error('대표 시작점이 올바르지 않습니다.')

      this.player = new Player(this, { x: spawn.x, y: spawn.y, direction }, this.displayName, map.heightInPixels + 3)
      this.player.setEquipment(this.equipment)

      const camera = this.cameras.main
      camera.setBounds(0, 0, map.widthInPixels, map.heightInPixels)
      camera.startFollow(this.player.sprite, true)
      this.resizeCamera(this.scale.gameSize)
      this.scale.on(Phaser.Scale.Events.RESIZE, this.resizeCamera, this)

      this.game.events.once(Phaser.Core.Events.POST_RENDER, this.handleFirstRender, this)
    } catch (error) {
      console.error('항구 장면을 만들지 못했습니다.', error)
      this.onError()
    }
  }

  private createObjectLayer(map: Phaser.Tilemaps.Tilemap, layerName: string, depth?: number) {
    const layer = map.getObjectLayer(layerName)
    if (!layer) throw new Error(`오브젝트 레이어가 없습니다: ${layerName}`)

    const images = map.createFromObjects(layerName, {
      classType: Phaser.GameObjects.Image,
      sortByY: true,
    })

    for (const image of images) {
      if (!(image instanceof Phaser.GameObjects.Image) || !TILESETS.some((tileset) => tileset.name === image.texture.key)) {
        throw new Error(`오브젝트 그래픽 로딩 실패: ${image.name}`)
      }
      // Tiled 타일 오브젝트의 바닥 기준점으로 아바타와 렌더링 순서를 맞춘다.
      image.setDepth(depth ?? image.y + image.displayHeight * (1 - image.originY))
    }
  }

  private resizeCamera(size: Phaser.Structs.Size) {
    if (!this.mapSize || !this.player) return

    const zoom = Math.max(
      2,
      Math.ceil(size.width / this.mapSize.width),
      Math.ceil(size.height / this.mapSize.height),
      Math.round(size.height / 360),
    )
    this.cameras.main
      .setSize(size.width, size.height)
      .setZoom(zoom)
      .centerOn(this.player.sprite.x, this.player.sprite.y)
    this.player.setNameResolution(zoom)
  }

  private handleFirstRender() {
    this.movementInput = new MovementInput(this.openQuestionBoard)
    this.movementInput.setEnabled(this.inputEnabled)
    this.updateQuestionBoardNearby()
    this.onReady()
  }

  private isNearQuestionBoard() {
    return !!(this.player && this.questionBoardArea?.contains(this.player.sprite.x, this.player.sprite.y))
  }

  private updateQuestionBoardNearby() {
    const nearby = this.isNearQuestionBoard()
    if (this.nearQuestionBoard === nearby) return
    this.nearQuestionBoard = nearby
    this.onQuestionBoardNearby(nearby)
  }

  private openQuestionBoard = () => {
    if (!this.inputEnabled || !this.isNearQuestionBoard()) return false

    // React가 패널을 표시하기 전에 현재 위치에서 이동을 먼저 잠근다.
    this.setInputEnabled(false)
    this.onOpenQuestionBoard()
    return true
  }

  setDisplayName(displayName: string) {
    this.displayName = displayName
    this.player?.setDisplayName(displayName)
  }

  setEquipment(equipment: Equipment | null) {
    this.equipment = equipment ?? EMPTY_EQUIPMENT
    this.player?.setEquipment(this.equipment)
  }

  setInputEnabled(enabled: boolean) {
    this.inputEnabled = enabled
    this.movementInput?.setEnabled(enabled)
  }

  update(_time: number, delta: number) {
    if (!this.player || !this.mapSize || !this.movementInput) return
    this.player.update(this.movementInput.getDirection(), delta, this.mapSize, this.obstacles)
    this.updateQuestionBoardNearby()
  }

  private cleanup() {
    this.movementInput?.destroy()
    this.movementInput = undefined
    this.player = undefined
    this.mapSize = undefined
    this.obstacles = []
    this.questionBoardArea = undefined
    this.nearQuestionBoard = false
    this.scale.off(Phaser.Scale.Events.RESIZE, this.resizeCamera, this)
    this.game.events.off(Phaser.Core.Events.POST_RENDER, this.handleFirstRender, this)
    this.events.off(Phaser.Scenes.Events.SHUTDOWN, this.cleanup, this)
    this.events.off(Phaser.Scenes.Events.DESTROY, this.cleanup, this)
  }
}
