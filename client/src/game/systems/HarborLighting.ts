import * as Phaser from 'phaser'
import { getHarborTimeOfDay } from '../../utils/koreanTime'
import type { HarborTimeOfDay } from '../../utils/koreanTime'

const NIGHT_TEXTURE = 'harbor-night-lighting'
const UNLIT_LANTERN = 'harbor-lantern-unlit'
const UNLIT_LIGHTHOUSE = 'harbor-lighthouse-unlit'
const TRANSITION_MS = 1200

interface Lamp {
  image: Phaser.GameObjects.Image
  texture: string
  frame: string | number
  unlitTexture: string
  x: number
  y: number
  radius: number
}

function createUnlitFrame(scene: Phaser.Scene, lamp: Lamp, lighthouse: boolean) {
  const source = scene.textures.get(lamp.texture)
  const frame = source.get(lamp.frame)
  const image = source.getSourceImage()
  if (!(image instanceof HTMLImageElement || image instanceof HTMLCanvasElement)) {
    throw new Error('조명 원본 텍스처를 읽을 수 없습니다.')
  }
  const canvas = scene.textures.createCanvas(lamp.unlitTexture, frame.cutWidth, frame.cutHeight)
  if (!canvas) throw new Error('소등 텍스처를 만들지 못했습니다.')
  const context = canvas.getContext()
  context.drawImage(image, frame.cutX, frame.cutY, frame.cutWidth, frame.cutHeight, 0, 0, frame.cutWidth, frame.cutHeight)
  // 등실 또는 랜턴의 밝은 유리 픽셀만 차분한 색으로 바꾼다.
  const area = lighthouse ? { x: 17, y: 20, width: 34, height: 13 } : { x: 4, y: 5, width: 8, height: 6 }
  const pixels = context.getImageData(area.x, area.y, area.width, area.height)
  for (let index = 0; index < pixels.data.length; index += 4) {
    const [red, green, blue, alpha] = pixels.data.subarray(index, index + 4)
    if (!alpha || red < 150 || green < 85 || red < blue * 1.2) continue
    pixels.data[index] = Math.round(red * 0.52)
    pixels.data[index + 1] = Math.round(green * 0.58)
    pixels.data[index + 2] = Math.max(58, Math.round(blue * 0.8))
  }
  context.putImageData(pixels, area.x, area.y)
  canvas.refresh()
  canvas.setFilter(Phaser.Textures.FilterMode.NEAREST)
}

export class HarborLighting {
  private readonly scene: Phaser.Scene
  private readonly lamps: Lamp[] = []
  private sunset?: Phaser.GameObjects.Rectangle
  private night?: Phaser.GameObjects.Image
  private phase?: HarborTimeOfDay
  private twilightAlpha = 0
  private nightAlpha = 0
  private nextCheck = 0
  private lighthouseFrame = -1
  private readonly textureKeys = new Set<string>()

  constructor(scene: Phaser.Scene) {
    this.scene = scene
  }

  create(width: number, height: number, objects: Phaser.GameObjects.Image[]) {
    for (const image of objects) {
      const lighthouse = image.name === 'lighthouse'
      if (!lighthouse && image.name !== 'lantern_post') continue
      const left = image.x - image.displayWidth * image.originX
      const top = image.y - image.displayHeight * image.originY
      const lamp: Lamp = {
        image,
        texture: image.texture.key,
        frame: image.frame.name,
        unlitTexture: lighthouse ? UNLIT_LIGHTHOUSE : UNLIT_LANTERN,
        x: left + image.displayWidth / 2,
        y: top + image.displayHeight * (lighthouse ? 25 / 151 : 7 / 16),
        radius: lighthouse ? 64 : 31,
      }
      this.lamps.push(lamp)
      if (!this.textureKeys.has(lamp.unlitTexture)) {
        this.textureKeys.add(lamp.unlitTexture)
        createUnlitFrame(this.scene, lamp, lighthouse)
      }
    }

    const canvas = this.scene.textures.createCanvas(NIGHT_TEXTURE, width, height)
    if (!canvas) throw new Error('야간 조명 텍스처를 만들지 못했습니다.')
    this.textureKeys.add(NIGHT_TEXTURE)
    const context = canvas.getContext()
    context.fillStyle = 'rgba(15, 28, 67, 0.58)'
    context.fillRect(0, 0, width, height)

    // 미리 그린 월드 텍스처로 각 등불 부근의 어둠을 걷어낸다.
    context.globalCompositeOperation = 'destination-out'
    for (const { x, y, radius } of this.lamps) {
      const gradient = context.createRadialGradient(x, y, 2, x, y, radius)
      gradient.addColorStop(0, 'rgba(0, 0, 0, 0.98)')
      gradient.addColorStop(0.45, 'rgba(0, 0, 0, 0.5)')
      gradient.addColorStop(1, 'rgba(0, 0, 0, 0)')
      context.fillStyle = gradient
      context.fillRect(x - radius, y - radius, radius * 2, radius * 2)
    }
    context.globalCompositeOperation = 'source-over'
    for (const { x, y, radius } of this.lamps) {
      const gradient = context.createRadialGradient(x, y, 1, x, y, radius)
      gradient.addColorStop(0, 'rgba(255, 224, 128, 0.46)')
      gradient.addColorStop(0.35, 'rgba(255, 182, 76, 0.19)')
      gradient.addColorStop(1, 'rgba(255, 182, 76, 0)')
      context.fillStyle = gradient
      context.fillRect(x - radius, y - radius, radius * 2, radius * 2)
    }
    canvas.refresh()
    canvas.setFilter(Phaser.Textures.FilterMode.NEAREST)

    this.sunset = this.scene.add.rectangle(0, 0, width, height, 0xe88f4b)
      .setOrigin(0).setDepth(height + 2.1)
    this.night = this.scene.add.image(0, 0, NIGHT_TEXTURE).setOrigin(0).setDepth(height + 2.2)
    this.refresh(true)
    document.addEventListener('visibilitychange', this.handleVisibility)
  }

  private handleVisibility = () => {
    if (!document.hidden) this.refresh(true)
  }

  private refresh(immediate = false) {
    const phase = getHarborTimeOfDay()
    if (phase !== this.phase) {
      this.phase = phase
      this.lighthouseFrame = -1
      for (const lamp of this.lamps) {
        lamp.image.setTexture(phase === 'night' ? lamp.texture : lamp.unlitTexture,
          phase === 'night' ? lamp.frame : undefined)
      }
    }
    if (immediate) {
      this.twilightAlpha = phase === 'sunset' ? 0.27 : 0
      this.nightAlpha = phase === 'night' ? 1 : 0
      this.sunset?.setAlpha(this.twilightAlpha)
      this.night?.setAlpha(this.nightAlpha)
    }
    this.nextCheck = performance.now() + 1000
  }

  update(now: number, delta: number) {
    if (now >= this.nextCheck) this.refresh()
    const amount = Math.min(1, delta / TRANSITION_MS)
    const approach = (value: number, target: number) =>
      value + Math.sign(target - value) * Math.min(Math.abs(target - value), amount)
    this.twilightAlpha = approach(this.twilightAlpha, this.phase === 'sunset' ? 0.27 : 0)
    this.nightAlpha = approach(this.nightAlpha, this.phase === 'night' ? 1 : 0)
    this.sunset?.setAlpha(this.twilightAlpha)
    this.night?.setAlpha(this.nightAlpha)
    if (this.phase === 'night') {
      const frame = Math.floor(now * 6 / 1000) % 8
      if (frame !== this.lighthouseFrame) {
        this.lighthouseFrame = frame
        for (const lamp of this.lamps) {
          if (lamp.image.name === 'lighthouse') lamp.image.setFrame(frame)
        }
      }
    }
  }

  destroy() {
    document.removeEventListener('visibilitychange', this.handleVisibility)
    for (const lamp of this.lamps) {
      if (lamp.image.scene) lamp.image.setTexture(lamp.texture, lamp.frame)
    }
    this.lamps.length = 0
    this.sunset?.destroy()
    this.night?.destroy()
    for (const key of this.textureKeys) this.scene.textures.remove(key)
    this.textureKeys.clear()
  }
}
