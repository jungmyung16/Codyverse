import { FRAMES_PER_DIRECTION, getAvatarAsset, getAvatarLayers } from '../../game/systems/avatarEquipment'
import type { AvatarId, Equipment } from './equipment'

const SCALE = 3
const DIRECTIONS = ['정면', '왼쪽', '오른쪽', '뒷면']

interface AvatarPreviewProps {
  avatarId: AvatarId
  equipment: Equipment
  direction: number
  onDirectionChange: (direction: number) => void
}

export default function AvatarPreview({ avatarId, equipment, direction, onDirectionChange }: AvatarPreviewProps) {
  const layers = getAvatarLayers(avatarId, equipment, direction * FRAMES_PER_DIRECTION)
  const { name } = getAvatarAsset(avatarId)

  return (
    <div className="harbor-avatar-preview">
      <div className="harbor-avatar-sprite" role="img" aria-label={`${name} ${DIRECTIONS[direction]} 미리보기`}>
        {layers.map(({ sheet, frame, x, y }) => (
          <span key={sheet.key} className="harbor-avatar-layer" style={{
            width: sheet.frameWidth * SCALE,
            height: sheet.frameHeight * SCALE,
            left: (40 + x) * SCALE,
            top: (51 + y) * SCALE,
            backgroundImage: `url(${sheet.url})`,
            backgroundSize: `${sheet.columns * sheet.frameWidth * SCALE}px auto`,
            backgroundPosition: `${-(frame % sheet.columns) * sheet.frameWidth * SCALE}px ${-Math.floor(frame / sheet.columns) * sheet.frameHeight * SCALE}px`,
          }} />
        ))}
      </div>
      <p>{name}</p>
      <div className="harbor-preview-directions" aria-label="바라보는 방향">
        {DIRECTIONS.map((label, index) => (
          <button key={label} type="button" className="harbor-choice" aria-pressed={index === direction}
            onClick={() => onDirectionChange(index)}>{label}</button>
        ))}
      </div>
    </div>
  )
}
