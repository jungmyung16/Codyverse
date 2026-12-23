import type * as Phaser from 'phaser'
import { DIRECTIONS } from '../../network/harborMessages'
import type { Direction, MovementState } from '../../network/harborMessages'
import { moveWithCollisions } from '../systems/harborCollision'
import type { CollisionRectangle, MapSize, Position } from '../systems/harborCollision'
import { FRAMES_PER_DIRECTION, PLAYER_FRAME_SIZE, PLAYER_GROUND, PLAYER_TEXTURE } from '../systems/avatarEquipment'
import { AvatarAppearance } from './AvatarAppearance'
import { ChatBubble } from './ChatBubble'
import type { Appearance } from '../../features/avatar/equipment'

export { PLAYER_TEXTURE, PLAYER_FRAME_SIZE }
export type { Direction }

const MOVEMENT_SPEED = 80
const NAME_OFFSET = 43

export interface PlayerSpawn extends Position {
  direction: Direction
}

export class Player {
  readonly sprite: Phaser.GameObjects.Sprite
  private readonly nameLabel: Phaser.GameObjects.Text
  private readonly appearance: AvatarAppearance
  private chatBubble?: ChatBubble
  private direction: Direction
  private moving = false
  private waving = false

  constructor(scene: Phaser.Scene, spawn: PlayerSpawn, displayName: string, nameDepth: number) {
    this.direction = spawn.direction
    this.createAnimations(scene)

    this.sprite = scene.add.sprite(spawn.x, spawn.y, PLAYER_TEXTURE)
      .setOrigin(PLAYER_GROUND[0] / PLAYER_FRAME_SIZE, PLAYER_GROUND[1] / PLAYER_FRAME_SIZE)
      .setDepth(spawn.y)
      .setVisible(false)

    this.appearance = new AvatarAppearance(scene, spawn.x, spawn.y)
    this.sprite.on('animationstart', this.syncAppearance)
    this.sprite.on('animationupdate', this.syncAppearance)
    this.sprite.once('destroy', () => this.appearance.destroy())

    this.nameLabel = scene.add.text(spawn.x, spawn.y - NAME_OFFSET, displayName, {
      fontFamily: 'Pretendard, sans-serif',
      fontSize: '10px',
      color: '#fff1ce',
      stroke: '#513b35',
      strokeThickness: 1,
      align: 'center',
    }).setOrigin(0.5, 1).setDepth(nameDepth)

    this.sprite.on('animationcomplete', this.finishWave)
    this.playAnimation()
  }

  private createAnimations(scene: Phaser.Scene) {
    DIRECTIONS.forEach((direction, index) => {
      const firstFrame = index * FRAMES_PER_DIRECTION
      const idle = `${PLAYER_TEXTURE}-${direction}-idle`
      const walk = `${PLAYER_TEXTURE}-${direction}-walk`
      const wave = `${PLAYER_TEXTURE}-${direction}-wave`

      if (!scene.anims.exists(idle)) {
        scene.anims.create({
          key: idle,
          frames: scene.anims.generateFrameNumbers(PLAYER_TEXTURE, { start: firstFrame, end: firstFrame + 1 }),
          frameRate: 2,
          repeat: -1,
        })
      }

      if (!scene.anims.exists(walk)) {
        scene.anims.create({
          key: walk,
          frames: scene.anims.generateFrameNumbers(PLAYER_TEXTURE, { start: firstFrame + 2, end: firstFrame + 5 }),
          frameRate: 8,
          repeat: -1,
        })
      }

      if (!scene.anims.exists(wave)) {
        scene.anims.create({
          key: wave,
          frames: scene.anims.generateFrameNumbers(PLAYER_TEXTURE, { start: firstFrame + 6, end: firstFrame + 9 }),
          frameRate: 6,
          repeat: 0,
        })
      }
    })
  }

  setDisplayName(displayName: string) {
    this.nameLabel.setText(displayName)
    this.positionChatBubble()
  }

  setAppearance(appearance: Appearance) {
    this.appearance.setAppearance(appearance, Number(this.sprite.frame.name))
  }

  private syncAppearance = () => {
    this.appearance.setFrame(Number(this.sprite.frame.name))
  }

  setNameResolution(zoom: number) {
    if (this.nameLabel.style.resolution !== zoom) {
      this.nameLabel.setResolution(zoom)
    }
    this.chatBubble?.setResolution(zoom)
    this.positionChatBubble()
  }

  showChatBubble(body: string, expiresAt: number) {
    if (expiresAt <= performance.now()) return
    this.chatBubble ??= new ChatBubble(this.sprite.scene, this.nameLabel.depth + 1, this.nameLabel.style.resolution)
    this.chatBubble.show(body, expiresAt)
    this.positionChatBubble()
  }

  clearChatBubble() {
    this.chatBubble?.clear()
  }

  updateChatBubble(now: number) {
    this.chatBubble?.update(now)
  }

  private positionChatBubble() {
    this.chatBubble?.setPosition(this.nameLabel.x, this.nameLabel.y - this.nameLabel.height - 3)
  }

  getState(): MovementState {
    return { x: this.sprite.x, y: this.sprite.y, direction: this.direction, moving: this.moving }
  }

  applyState(state: MovementState) {
    this.direction = state.direction
    this.moving = state.moving
    this.sprite.setPosition(state.x, state.y).setDepth(state.y)
    this.appearance.setPosition(state.x, state.y)
    this.nameLabel.setPosition(state.x, state.y - NAME_OFFSET)
    this.positionChatBubble()
    this.playAnimation()
  }

  stop() {
    this.moving = false
    this.playAnimation()
  }

  wave() {
    if (this.waving) return
    this.waving = true
    this.sprite.play(`${PLAYER_TEXTURE}-${this.direction}-wave`)
    this.syncAppearance()
  }

  private finishWave = () => {
    this.waving = false
    this.playAnimation()
  }

  update(input: Position, delta: number, mapSize: MapSize, obstacles: readonly CollisionRectangle[]) {
    const length = Math.hypot(input.x, input.y)
    if (length === 0) {
      this.stop()
      return
    }

    if (input.x !== 0) {
      this.direction = input.x < 0 ? 'LEFT' : 'RIGHT'
    } else {
      this.direction = input.y < 0 ? 'UP' : 'DOWN'
    }

    // 프레임 시간에 맞춰 이동하되 탭 전환 등의 긴 프레임에서 좌표가 크게 뛰지 않게 한다.
    const distance = MOVEMENT_SPEED * Math.min(delta, 100) / 1000
    const previous = { x: this.sprite.x, y: this.sprite.y }
    const next = moveWithCollisions(previous, {
      x: input.x / length * distance,
      y: input.y / length * distance,
    }, mapSize, obstacles)

    this.moving = previous.x !== next.x || previous.y !== next.y
    if (this.moving) {
      this.sprite.setPosition(next.x, next.y).setDepth(next.y)
      this.appearance.setPosition(next.x, next.y)
      this.nameLabel.setPosition(next.x, next.y - NAME_OFFSET)
      this.positionChatBubble()
    }

    this.playAnimation()
  }

  private playAnimation() {
    if (this.waving) return
    this.sprite.play(`${PLAYER_TEXTURE}-${this.direction}-${this.moving ? 'walk' : 'idle'}`, true)
    this.syncAppearance()
  }

  destroy() {
    this.sprite.off('animationcomplete', this.finishWave)
    this.sprite.destroy()
    this.chatBubble?.destroy()
    this.chatBubble = undefined
    this.nameLabel.destroy()
  }
}
