import type * as Phaser from 'phaser'
import { EMPTY_EQUIPMENT, sameAppearance } from '../../features/avatar/equipment'
import type { Appearance } from '../../features/avatar/equipment'
import { getAvatarLayers, PLAYER_TEXTURE } from '../systems/avatarEquipment'

// 애니메이션은 기존 Player가 진행하고, 모든 장착 레이어는 하나의 깊이로 정렬한다.
export class AvatarAppearance {
  private readonly container: Phaser.GameObjects.Container
  private readonly images: Phaser.GameObjects.Image[]
  private appearance: Appearance = { avatarId: 'harbor-spirit', equipment: EMPTY_EQUIPMENT }
  private frame = -1

  constructor(scene: Phaser.Scene, x: number, y: number) {
    this.container = scene.add.container(x, y).setDepth(y)
    this.images = Array.from({ length: 5 }, () => scene.add.image(0, 0, PLAYER_TEXTURE).setOrigin(0).setVisible(false))
    this.container.add(this.images)
  }

  setPosition(x: number, y: number) {
    this.container.setPosition(x, y).setDepth(y)
  }

  setAppearance(appearance: Appearance, frame: number) {
    if (sameAppearance(this.appearance, appearance) && this.frame === frame) return
    this.appearance = appearance
    this.frame = -1
    this.setFrame(frame)
  }

  setFrame(frame: number) {
    if (frame === this.frame) return
    this.frame = frame
    const layers = getAvatarLayers(this.appearance.avatarId, this.appearance.equipment, frame)

    this.images.forEach((image, index) => {
      const layer = layers[index]
      if (!layer) {
        image.setVisible(false)
        return
      }
      image.setTexture(layer.sheet.key, layer.frame)
        .setPosition(layer.x, layer.y)
        .setVisible(true)
    })
  }

  destroy() {
    this.container.destroy()
  }
}
