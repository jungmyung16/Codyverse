import { AVATAR_IDS } from './equipment'
import type { AvatarId } from './equipment'
import { getAvatarAsset } from '../../game/systems/avatarEquipment'
import '../../styles/avatar.css'

interface AvatarChoicesProps {
  selected: AvatarId | null
  disabled?: boolean
  onSelect: (avatarId: AvatarId) => void
}

export default function AvatarChoices({ selected, disabled, onSelect }: AvatarChoicesProps) {
  return (
    <div className="avatar-choices" role="group" aria-label="기본 아바타 선택">
      {AVATAR_IDS.map((id) => {
        const { name, body } = getAvatarAsset(id)
        return (
          <button key={id} type="button" className="avatar-choice" aria-pressed={selected === id}
            disabled={disabled} onClick={() => onSelect(id)}>
            <span className="avatar-choice-sprite" aria-hidden="true" style={{
              backgroundImage: `url(${body.url})`,
              backgroundSize: `${body.columns * 64}px auto`,
            }} />
            <span>{name}</span>
          </button>
        )
      })}
    </div>
  )
}
