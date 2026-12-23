import type { MovementState } from '../../network/harborMessages'
import { Player } from './Player'

const INTERPOLATION_MS = 100

export class RemotePlayer extends Player {
  private target?: MovementState
  private origin?: MovementState
  private elapsed = 0
  private idleAfter = 0

  setTarget(state: MovementState) {
    this.origin = this.getState()
    this.target = state
    this.elapsed = 0
    this.idleAfter = 0
  }

  snap(state: MovementState) {
    this.target = undefined
    this.origin = undefined
    this.applyState(state)
    this.idleAfter = state.moving ? INTERPOLATION_MS : 0
  }

  updateRemote(delta: number) {
    if (!this.origin || !this.target) {
      if (this.idleAfter > 0) {
        this.idleAfter -= delta
        if (this.idleAfter <= 0) this.stop()
      }
      return
    }
    this.elapsed += delta
    const progress = Math.min(this.elapsed / INTERPOLATION_MS, 1)
    const { target, origin } = this
    this.applyState({
      x: origin.x + (target.x - origin.x) * progress,
      y: origin.y + (target.y - origin.y) * progress,
      direction: target.direction,
      moving: target.moving || (progress < 1 && (origin.x !== target.x || origin.y !== target.y)),
    })
    if (progress === 1) {
      this.target = undefined
      this.origin = undefined
      this.idleAfter = target.moving ? INTERPOLATION_MS : 0
    }
  }
}
