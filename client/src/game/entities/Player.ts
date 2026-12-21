import type * as Phaser from 'phaser'
import { moveWithCollisions } from '../systems/harborCollision'
import type { CollisionRectangle, MapSize, Position } from '../systems/harborCollision'

export const PLAYER_TEXTURE = 'harbor-spirit'
export const PLAYER_FRAME_SIZE = 32

// 항구 정령 스프라이트 시트의 방향별 행은 DOWN, LEFT, RIGHT, UP 순서다.
const DIRECTIONS = ['DOWN', 'LEFT', 'RIGHT', 'UP'] as const
export type Direction = (typeof DIRECTIONS)[number]

const FRAMES_PER_DIRECTION = 10
const MOVEMENT_SPEED = 80

export function isDirection(value: unknown): value is Direction {
  return DIRECTIONS.some((direction) => direction === value)
}

export interface PlayerSpawn extends Position {
  direction: Direction
}

export class Player {
  readonly sprite: Phaser.GameObjects.Sprite
  private readonly nameLabel: Phaser.GameObjects.Text
  private direction: Direction
  private moving = false

  constructor(scene: Phaser.Scene, spawn: PlayerSpawn, displayName: string, nameDepth: number) {
    this.direction = spawn.direction
    this.createAnimations(scene)

    this.sprite = scene.add.sprite(spawn.x, spawn.y, PLAYER_TEXTURE)
      .setOrigin(16 / PLAYER_FRAME_SIZE, 31 / PLAYER_FRAME_SIZE)
      .setDepth(spawn.y)

    this.nameLabel = scene.add.text(spawn.x, spawn.y - 34, displayName, {
      fontFamily: 'Pretendard, sans-serif',
      fontSize: '10px',
      color: '#fff1ce',
      stroke: '#513b35',
      strokeThickness: 1,
      align: 'center',
    }).setOrigin(0.5, 1).setDepth(nameDepth)

    this.playAnimation()
  }

  private createAnimations(scene: Phaser.Scene) {
    DIRECTIONS.forEach((direction, index) => {
      const firstFrame = index * FRAMES_PER_DIRECTION
      const idle = `${PLAYER_TEXTURE}-${direction}-idle`
      const walk = `${PLAYER_TEXTURE}-${direction}-walk`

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
    })
  }

  setDisplayName(displayName: string) {
    this.nameLabel.setText(displayName)
  }

  setNameResolution(zoom: number) {
    if (this.nameLabel.style.resolution !== zoom) {
      this.nameLabel.setResolution(zoom)
    }
  }

  update(input: Position, delta: number, mapSize: MapSize, obstacles: readonly CollisionRectangle[]) {
    const length = Math.hypot(input.x, input.y)
    if (length === 0) {
      this.moving = false
      this.playAnimation()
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
      this.nameLabel.setPosition(next.x, next.y - 34)
    }

    this.playAnimation()
  }

  private playAnimation() {
    this.sprite.play(`${PLAYER_TEXTURE}-${this.direction}-${this.moving ? 'walk' : 'idle'}`, true)
  }
}
