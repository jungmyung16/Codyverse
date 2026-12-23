import * as Phaser from 'phaser'
import harborMapUrl from '../../../../shared/maps/harbor.json?url'
import { Player } from '../entities/Player'
import { RemotePlayer } from '../entities/RemotePlayer'
import { AVATAR_SHEETS } from '../systems/avatarEquipment'
import type { HarborConnection } from '../../network/harborConnection'
import type { HarborMessage, HarborSnapshot, MovementState, PlayerState } from '../../network/harborMessages'
import { canStandAt } from '../systems/harborCollision'
import type { CollisionRectangle, MapSize } from '../systems/harborCollision'
import { MovementInput } from '../systems/MovementInput'
import { HarborLighting } from '../systems/HarborLighting'

const MAP_KEY = 'harbor-map'
const MOVE_INTERVAL_MS = 100
const TILESETS = [
  { name: 'harbor', file: 'spritesheet.png', frameWidth: 16, frameHeight: 16 },
  { name: 'copper_spire', file: 'copper_spire.png', frameWidth: 66, frameHeight: 151 },
  { name: 'oar_dory', file: 'oar_dory.png', frameWidth: 74, frameHeight: 42 },
]

interface HarborSceneOptions {
  connection: HarborConnection
  inputEnabled: boolean
  onReady: () => void
  onAssetsReady: () => void
  onError: () => void
  onQuestionBoardNearby: (nearby: boolean) => void
  onOpenQuestionBoard: () => void
}

export class HarborScene extends Phaser.Scene {
  private readonly onReady: () => void
  private readonly onAssetsReady: () => void
  private readonly onError: () => void
  private readonly onQuestionBoardNearby: (nearby: boolean) => void
  private readonly onOpenQuestionBoard: () => void
  private readonly connection: HarborConnection
  private inputEnabled: boolean
  private connected = false
  private mapReady = false
  private renderReady = false
  private player?: Player
  private selfId?: string
  private readonly remotePlayers = new Map<string, RemotePlayer>()
  private lastSent?: MovementState
  private lastSentAt = 0
  private movementInput?: MovementInput
  private lighting?: HarborLighting
  private mapSize?: MapSize
  private obstacles: CollisionRectangle[] = []
  private questionBoardArea?: Phaser.Geom.Rectangle
  private nearQuestionBoard = false

  constructor(options: HarborSceneOptions) {
    super('HarborScene')
    this.onReady = options.onReady
    this.onAssetsReady = options.onAssetsReady
    this.onError = options.onError
    this.onQuestionBoardNearby = options.onQuestionBoardNearby
    this.onOpenQuestionBoard = options.onOpenQuestionBoard
    this.connection = options.connection
    this.inputEnabled = options.inputEnabled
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
      const objects = this.createObjectLayer(map, 'objects')
      this.createObjectLayer(map, 'canopies', map.heightInPixels + 2)
      this.lighting = new HarborLighting(this)
      this.lighting.create(map.widthInPixels, map.heightInPixels, objects)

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

      const camera = this.cameras.main
      camera.setBounds(0, 0, map.widthInPixels, map.heightInPixels)
      this.scale.on(Phaser.Scale.Events.RESIZE, this.resizeCamera, this)
      this.mapReady = true
      this.onAssetsReady()
      const snapshot = this.connection.getSnapshot()
      if (snapshot) this.applySnapshot(snapshot)
    } catch (error) {
      console.error('항구 장면을 만들지 못했습니다.', error)
      this.onError()
    }
  }

  receive(message: HarborMessage) {
    if (!this.mapReady) return
    switch (message.type) {
      case 'HARBOR_SNAPSHOT':
        this.applySnapshot(message.payload)
        break
      case 'PLAYER_JOINED':
        this.placeRemote(message.payload.player)
        break
      case 'PLAYER_MOVED':
        this.remotePlayers.get(message.payload.playerId)?.setTarget(message.payload)
        break
      case 'PLAYER_LEFT':
        this.remotePlayers.get(message.payload.playerId)?.destroy()
        this.remotePlayers.delete(message.payload.playerId)
        break
      case 'POSITION_CORRECTED':
        this.player?.applyState(message.payload)
        this.lastSent = this.player?.getState()
        this.lastSentAt = performance.now()
        this.updateQuestionBoardNearby()
        break
      case 'WAVE':
        (message.payload.playerId === this.selfId ? this.player : this.remotePlayers.get(message.payload.playerId))?.wave()
        break
      case 'EQUIPMENT_CHANGED':
        (message.payload.playerId === this.selfId ? this.player : this.remotePlayers.get(message.payload.playerId))?.setEquipment(message.payload.equipment)
        break
    }
  }

  showChatBubble(playerId: string, body: string, expiresAt: number) {
    const player = playerId === this.selfId ? this.player : this.remotePlayers.get(playerId)
    player?.showChatBubble(body, expiresAt)
  }

  private clearChatBubbles() {
    this.player?.clearChatBubble()
    for (const player of this.remotePlayers.values()) player.clearChatBubble()
  }

  private applySnapshot(snapshot: HarborSnapshot) {
    if (!this.mapSize || !canStandAt(snapshot.self, this.mapSize, this.obstacles)) {
      this.onError()
      return
    }
    const { self } = snapshot
    this.selfId = self.playerId
    this.clearChatBubbles()
    this.movementInput?.setEnabled(false)
    if (!this.player) {
      this.player = new Player(this, self, self.displayName, this.mapSize.height + 3)
      this.cameras.main.startFollow(this.player.sprite, true)
      this.game.events.once(Phaser.Core.Events.POST_RENDER, this.handleFirstRender, this)
    }
    this.player.setDisplayName(self.displayName)
    this.player.applyState(self)
    this.player.setEquipment(self.equipment)
    this.lastSent = this.player.getState()
    this.lastSentAt = performance.now()

    const present = new Set(snapshot.players.map((player) => player.playerId))
    for (const [id, player] of this.remotePlayers) {
      if (!present.has(id)) {
        player.destroy()
        this.remotePlayers.delete(id)
      }
    }
    for (const player of snapshot.players) this.placeRemote(player)
    this.resizeCamera(this.scale.gameSize)
    this.updateQuestionBoardNearby()
  }

  private placeRemote(state: PlayerState) {
    if (state.playerId === this.selfId || !this.mapSize) return
    let player = this.remotePlayers.get(state.playerId)
    if (!player) {
      player = new RemotePlayer(this, state, state.displayName, this.mapSize.height + 3)
      this.remotePlayers.set(state.playerId, player)
    }
    player.setDisplayName(state.displayName)
    player.snap(state)
    player.setEquipment(state.equipment)
    player.setNameResolution(this.cameras.main.zoom)
  }

  private createObjectLayer(map: Phaser.Tilemaps.Tilemap, layerName: string, depth?: number) {
    const layer = map.getObjectLayer(layerName)
    if (!layer) throw new Error(`오브젝트 레이어가 없습니다: ${layerName}`)

    const images = map.createFromObjects(layerName, {
      classType: Phaser.GameObjects.Image,
      sortByY: true,
    })

    const result: Phaser.GameObjects.Image[] = []
    for (const image of images) {
      if (!(image instanceof Phaser.GameObjects.Image) || !TILESETS.some((tileset) => tileset.name === image.texture.key)) {
        throw new Error(`오브젝트 그래픽 로딩 실패: ${image.name}`)
      }
      // Tiled 타일 오브젝트의 바닥 기준점으로 아바타와 렌더링 순서를 맞춘다.
      image.setDepth(depth ?? image.y + image.displayHeight * (1 - image.originY))
      result.push(image)
    }
    return result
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
    for (const player of this.remotePlayers.values()) player.setNameResolution(zoom)
  }

  private handleFirstRender() {
    this.renderReady = true
    this.movementInput = new MovementInput(this.openQuestionBoard, () => this.connection.wave(), this.stopLocal)
    this.refreshInput()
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
    if (!this.inputEnabled || !this.connected || !this.isNearQuestionBoard()) return false

    // React가 패널을 표시하기 전에 현재 위치에서 이동을 먼저 잠근다.
    this.setInputEnabled(false)
    this.onOpenQuestionBoard()
    return true
  }

  setConnected(connected: boolean) {
    this.connected = connected
    if (!connected) this.clearChatBubbles()
    this.refreshInput()
  }

  setInputEnabled(enabled: boolean) {
    this.inputEnabled = enabled
    this.refreshInput()
  }

  private refreshInput() {
    const enabled = this.inputEnabled && this.connected && this.renderReady
    this.movementInput?.setEnabled(enabled)
    if (!enabled) this.stopLocal()
  }

  private stopLocal = () => {
    this.player?.stop()
    this.sendMovement()
  }

  private sendMovement() {
    if (!this.connected || !this.player || !this.lastSent || !this.renderReady) return
    const state = this.player.getState()
    const previous = this.lastSent
    const now = performance.now()
    if (state.moving && now - this.lastSentAt < MOVE_INTERVAL_MS) return
    if (!state.moving && !previous.moving && state.x === previous.x && state.y === previous.y && state.direction === previous.direction) return
    if (this.connection.sendMove(state)) {
      this.lastSent = state
      this.lastSentAt = now
    }
  }

  update(_time: number, delta: number) {
    const now = performance.now()
    this.lighting?.update(now, delta)
    for (const player of this.remotePlayers.values()) {
      player.updateRemote(delta)
      player.updateChatBubble(now)
    }
    this.player?.updateChatBubble(now)
    if (!this.player || !this.mapSize || !this.movementInput || !this.connected) return
    this.player.update(this.movementInput.getDirection(), delta, this.mapSize, this.obstacles)
    this.sendMovement()
    this.updateQuestionBoardNearby()
  }

  private cleanup() {
    this.connected = false
    this.mapReady = false
    this.renderReady = false
    this.movementInput?.destroy()
    this.movementInput = undefined
    this.lighting?.destroy()
    this.lighting = undefined
    this.player?.destroy()
    this.player = undefined
    for (const player of this.remotePlayers.values()) player.destroy()
    this.remotePlayers.clear()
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
