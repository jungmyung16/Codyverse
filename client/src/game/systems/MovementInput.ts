const MOVEMENT_KEYS = new Set([
  'KeyW', 'KeyA', 'KeyS', 'KeyD',
  'ArrowUp', 'ArrowLeft', 'ArrowDown', 'ArrowRight',
])

function isEditable(target: EventTarget | null) {
  return target instanceof HTMLElement && (
    target.isContentEditable || target.matches('input, textarea, select') || target.closest('[data-game-input]') !== null
  )
}

export class MovementInput {
  private readonly pressed = new Set<string>()
  private readonly onInteract: () => boolean
  private readonly onWave: () => void
  private readonly onStop: () => void
  private enabled = true

  constructor(onInteract: () => boolean, onWave: () => void, onStop: () => void) {
    this.onInteract = onInteract
    this.onWave = onWave
    this.onStop = onStop
    window.addEventListener('keydown', this.handleKeyDown)
    window.addEventListener('keyup', this.handleKeyUp, true)
    window.addEventListener('blur', this.reset)
    document.addEventListener('visibilitychange', this.reset)
    document.addEventListener('focusin', this.handleFocus)
  }

  setEnabled(enabled: boolean) {
    if (this.enabled === enabled) return
    this.enabled = enabled
    this.reset()
  }

  getDirection() {
    if (!this.enabled || document.hidden || isEditable(document.activeElement)) {
      this.reset()
      return { x: 0, y: 0 }
    }

    const left = Number(this.pressed.has('KeyA') || this.pressed.has('ArrowLeft'))
    const right = Number(this.pressed.has('KeyD') || this.pressed.has('ArrowRight'))
    const up = Number(this.pressed.has('KeyW') || this.pressed.has('ArrowUp'))
    const down = Number(this.pressed.has('KeyS') || this.pressed.has('ArrowDown'))
    return { x: right - left, y: down - up }
  }

  private handleKeyDown = (event: KeyboardEvent) => {
    if (!MOVEMENT_KEYS.has(event.code) && event.code !== 'KeyE' && event.code !== 'KeyF') return
    if (
      !this.enabled || document.hidden || event.defaultPrevented || event.isComposing ||
      event.ctrlKey || event.altKey || event.metaKey ||
      isEditable(event.target) || isEditable(document.activeElement)
    ) return

    if (event.code === 'KeyE') {
      if (!event.repeat && this.onInteract()) event.preventDefault()
      return
    }

    if (event.code === 'KeyF') {
      event.preventDefault()
      if (!event.repeat) this.onWave()
      return
    }

    event.preventDefault()
    // 포커스나 패널 상태 변경으로 지워진 키는 새로 눌렀을 때만 다시 활성화한다.
    if (!event.repeat) this.pressed.add(event.code)
  }

  private handleKeyUp = (event: KeyboardEvent) => {
    if (this.pressed.delete(event.code)) {
      const { x, y } = this.getDirection()
      if (!x && !y) this.onStop()
    }
  }

  private handleFocus = (event: FocusEvent) => {
    if (isEditable(event.target)) this.reset()
  }

  private reset = () => {
    const wasPressed = this.pressed.size > 0
    this.pressed.clear()
    if (wasPressed) this.onStop()
  }

  destroy() {
    this.reset()
    window.removeEventListener('keydown', this.handleKeyDown)
    window.removeEventListener('keyup', this.handleKeyUp, true)
    window.removeEventListener('blur', this.reset)
    document.removeEventListener('visibilitychange', this.reset)
    document.removeEventListener('focusin', this.handleFocus)
  }
}
