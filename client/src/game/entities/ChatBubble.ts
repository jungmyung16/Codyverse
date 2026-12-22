import type * as Phaser from 'phaser'

const PADDING = 4
const TAIL_HEIGHT = 5
const BACKGROUND = 0xfff1ce
const BORDER = 0x513b35

export const CHAT_BUBBLE_DURATION_MS = 5000

export class ChatBubble {
  private readonly container: Phaser.GameObjects.Container
  private readonly background: Phaser.GameObjects.Graphics
  private readonly label: Phaser.GameObjects.Text
  private expiresAt = 0

  constructor(scene: Phaser.Scene, depth: number, resolution: number) {
    this.container = scene.add.container(0, 0).setDepth(depth).setVisible(false)
    this.background = scene.add.graphics()
    this.label = scene.add.text(0, 0, '', {
      fontFamily: 'Pretendard, sans-serif',
      fontSize: '10px',
      color: '#513b35',
      align: 'center',
      wordWrap: { width: 120, useAdvancedWrap: true },
      resolution,
    }).setOrigin(0.5, 1)
    this.container.add([this.background, this.label])
  }

  show(body: string, expiresAt: number) {
    if (performance.now() >= expiresAt) return
    this.expiresAt = expiresAt
    this.label.setText(body)
    this.drawBackground()
    this.container.setVisible(true)
  }

  private drawBackground() {
    const width = Math.max(18, Math.ceil(this.label.width) + PADDING * 2)
    const height = Math.ceil(this.label.height) + PADDING * 2
    const left = -width / 2
    const top = -TAIL_HEIGHT - height

    this.label.setPosition(0, -TAIL_HEIGHT - PADDING)
    this.background.clear()
      .fillStyle(BORDER)
      .fillTriangle(-4, -TAIL_HEIGHT - 1, 4, -TAIL_HEIGHT - 1, 0, 0)
      .fillStyle(BACKGROUND)
      .fillRoundedRect(left, top, width, height, 2)
      .lineStyle(1, BORDER)
      .strokeRoundedRect(left, top, width, height, 2)
      .fillStyle(BACKGROUND)
      .fillTriangle(-3, -TAIL_HEIGHT - 1, 3, -TAIL_HEIGHT - 1, 0, -1)
  }

  setPosition(x: number, y: number) {
    this.container.setPosition(x, y)
  }

  setResolution(zoom: number) {
    if (this.label.style.resolution === zoom) return
    this.label.setResolution(zoom)
    if (this.expiresAt) this.drawBackground()
  }

  update(now: number) {
    if (this.expiresAt && now >= this.expiresAt) this.clear()
  }

  clear() {
    this.expiresAt = 0
    this.container.setVisible(false)
    this.label.setText('')
    this.background.clear()
  }

  destroy() {
    this.container.destroy()
  }
}
