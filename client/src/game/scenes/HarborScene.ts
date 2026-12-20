import * as Phaser from 'phaser'

const HARBOR_TEXTURE = 'harbor-sunset'

export class HarborScene extends Phaser.Scene {
  private readonly onReady: () => void
  private readonly onError: () => void

  constructor(onReady: () => void, onError: () => void) {
    super('HarborScene')
    this.onReady = onReady
    this.onError = onError
  }

  preload() {
    this.load.image(HARBOR_TEXTURE, '/game-assets/login/harbor-pixel-sunset.png')
  }

  create() {
    if (!this.textures.exists(HARBOR_TEXTURE)) {
      this.onError()
      return
    }

    const background = this.add.image(0, 0, HARBOR_TEXTURE).setOrigin(0.5)

    const resize = (size: Phaser.Structs.Size) => {
      const scale = Math.max(size.width / background.width, size.height / background.height)
      const imageWidth = background.width * scale
      const imageHeight = background.height * scale

      background.setScale(scale)
      // 좁은 화면에서는 왼쪽 바다 여백부터 줄여 부두와 등대를 최대한 보존한다.
      background.setPosition(
        imageWidth / 2 - (imageWidth - size.width) * 0.9,
        imageHeight / 2 - (imageHeight - size.height) * 0.5,
      )
    }

    resize(this.scale.gameSize)
    this.scale.on(Phaser.Scale.Events.RESIZE, resize)
    this.game.events.once(Phaser.Core.Events.POST_RENDER, this.onReady)

    const cleanup = () => {
      this.scale.off(Phaser.Scale.Events.RESIZE, resize)
      this.game.events.off(Phaser.Core.Events.POST_RENDER, this.onReady)
      this.events.off(Phaser.Scenes.Events.SHUTDOWN, cleanup)
      this.events.off(Phaser.Scenes.Events.DESTROY, cleanup)
    }

    this.events.once(Phaser.Scenes.Events.SHUTDOWN, cleanup)
    this.events.once(Phaser.Scenes.Events.DESTROY, cleanup)
  }
}
