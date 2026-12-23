export interface Position {
  x: number
  y: number
}

export interface MapSize {
  width: number
  height: number
}

export type CollisionRectangle = Position & MapSize

// 월드 좌표는 발 중앙이다. 몸체 전체 대신 발 주변 12×8px를 충돌 검사에 사용한다.
const HALF_WIDTH = 6
const HALF_HEIGHT = 4

export function canStandAt(
  position: Position,
  mapSize: MapSize,
  obstacles: readonly CollisionRectangle[],
) {
  const { x, y } = position
  if (
    x - HALF_WIDTH < 0 || x + HALF_WIDTH > mapSize.width ||
    y - HALF_HEIGHT < 0 || y + HALF_HEIGHT > mapSize.height
  ) return false

  return !obstacles.some((rect) =>
    x - HALF_WIDTH < rect.x + rect.width && x + HALF_WIDTH > rect.x &&
    y - HALF_HEIGHT < rect.y + rect.height && y + HALF_HEIGHT > rect.y,
  )
}

export function moveWithCollisions(
  position: Position,
  displacement: Position,
  mapSize: MapSize,
  obstacles: readonly CollisionRectangle[],
): Position {
  let x = Math.max(HALF_WIDTH, Math.min(mapSize.width - HALF_WIDTH, position.x + displacement.x))

  // 지나가는 구간을 검사해서 장애물의 경계까지 이동할 수 있도록 한다.
  for (const rect of obstacles) {
    if (position.y + HALF_HEIGHT <= rect.y || position.y - HALF_HEIGHT >= rect.y + rect.height) continue

    if (displacement.x > 0 && position.x + HALF_WIDTH <= rect.x) {
      x = Math.min(x, rect.x - HALF_WIDTH)
    } else if (displacement.x < 0 && position.x - HALF_WIDTH >= rect.x + rect.width) {
      x = Math.max(x, rect.x + rect.width + HALF_WIDTH)
    }
  }

  let y = Math.max(HALF_HEIGHT, Math.min(mapSize.height - HALF_HEIGHT, position.y + displacement.y))

  // 수평 이동을 반영한 위치에서 수직 축을 검사하면 벽을 따라 움직일 수 있다.
  for (const rect of obstacles) {
    if (x + HALF_WIDTH <= rect.x || x - HALF_WIDTH >= rect.x + rect.width) continue

    if (displacement.y > 0 && position.y + HALF_HEIGHT <= rect.y) {
      y = Math.min(y, rect.y - HALF_HEIGHT)
    } else if (displacement.y < 0 && position.y - HALF_HEIGHT >= rect.y + rect.height) {
      y = Math.max(y, rect.y + rect.height + HALF_HEIGHT)
    }
  }

  return { x, y }
}
