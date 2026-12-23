import { useEffect, useRef, useState } from 'react'
import { getAvatarItems } from '../../api/avatar'
import { ApiError } from '../../api/http'
import { getItemAsset } from '../../game/systems/avatarEquipment'
import AvatarPreview from './AvatarPreview'
import AvatarChoices from './AvatarChoices'
import { EMPTY_EQUIPMENT, EQUIPMENT_SLOTS, SLOT_LABELS, SLOT_TYPES, equipmentSlot, sameAppearance } from './equipment'
import type { Appearance, AvatarId, AvatarItem, Equipment, EquipmentSlot, SlotType } from './equipment'

const REQUEST_TIMEOUT_MS = 15_000
type ItemList = { status: 'loading' | 'error' } | { status: 'ready'; items: AvatarItem[] }

export interface EquipmentPanelProps {
  appearance: Appearance | null
  equipmentStatus: 'loading' | 'ready' | 'error'
  onRetryEquipment: () => void
  onSave: (appearance: Appearance, signal: AbortSignal) => Promise<void>
  onSaved: () => void
  onSessionExpired: () => void
}

interface Props extends EquipmentPanelProps {
  onClose: () => void
  onSavingChange: (saving: boolean) => void
}

function saveErrorMessage(error: unknown) {
  if (error instanceof ApiError) {
    if (error.code === 'INVALID_AVATAR') return '선택한 아바타를 확인하고 다시 적용해 주세요.'
    if (error.code === 'INVALID_EQUIPMENT') return '착용할 수 없는 아이템이 있어요. 아이템 목록을 다시 확인해 주세요.'
    if (error.code === 'INVALID_REQUEST') return '장착 정보를 확인하고 다시 적용해 주세요.'
    if (error.status === 403) return '저장 권한을 확인하지 못했어요. 다시 적용해 주세요.'
  }
  return '저장 결과를 확인하지 못했어요. 선택한 코디를 다시 적용해 주세요.'
}

export default function EquipmentPanel({ appearance, equipmentStatus, onRetryEquipment, onSave, onSaved, onSessionExpired, onClose, onSavingChange }: Props) {
  const [list, setList] = useState<ItemList>({ status: 'loading' })
  const [attempt, setAttempt] = useState(0)
  const [edits, setEdits] = useState<Partial<Equipment>>({})
  const [avatarEdit, setAvatarEdit] = useState<AvatarId | null>(null)
  const [direction, setDirection] = useState(0)
  const [filter, setFilter] = useState<SlotType | 'ALL'>('ALL')
  const [selectedHand, setSelectedHand] = useState<string | null>(null)
  const [saving, setSaving] = useState(false)
  const [error, setError] = useState<string | null>(null)
  const saveRequest = useRef<AbortController | null>(null)

  const draft = { ...(appearance?.equipment ?? EMPTY_EQUIPMENT), ...edits }
  const avatarId = avatarEdit ?? appearance?.avatarId ?? 'harbor-spirit'
  const draftAppearance = { avatarId, equipment: draft }
  const items = list.status === 'ready' ? list.items : []
  const visibleItems = items.filter((item) => filter === 'ALL' || item.slotType === filter)
  const canSave = appearance !== null && equipmentStatus === 'ready' && list.status === 'ready' && !saving &&
    (!sameAppearance(appearance, draftAppearance) || error !== null)

  useEffect(() => {
    const controller = new AbortController()
    let disposed = false
    const timer = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)

    void getAvatarItems(controller.signal).then((items) => {
      if (!disposed) setList({ status: 'ready', items })
    }).catch((error: unknown) => {
      if (disposed) return
      if (error instanceof ApiError && error.status === 401) onSessionExpired()
      else setList({ status: 'error' })
    }).finally(() => window.clearTimeout(timer))

    return () => {
      disposed = true
      controller.abort()
      window.clearTimeout(timer)
    }
  }, [attempt, onSessionExpired])

  useEffect(() => () => {
    const controller = saveRequest.current
    saveRequest.current = null
    controller?.abort()
  }, [])

  function reloadItems() {
    setList({ status: 'loading' })
    setSelectedHand(null)
    setAttempt((previous) => previous + 1)
  }

  function changeSlot(slot: EquipmentSlot, id: string | null) {
    if (saving) return
    setEdits((previous) => ({ ...previous, [slot]: id }))
    setError(null)
    if (slot === 'handheld') setSelectedHand(null)
  }

  function selectItem(item: AvatarItem) {
    const slot = equipmentSlot(item.slotType)
    if (slot === 'handheld') setSelectedHand(item.id)
    else changeSlot(slot, item.id)
  }

  async function apply() {
    if (!canSave || saveRequest.current) return
    const controller = new AbortController()
    saveRequest.current = controller
    const timer = window.setTimeout(() => controller.abort(), REQUEST_TIMEOUT_MS)
    setSaving(true)
    onSavingChange(true)
    setError(null)

    try {
      await onSave(draftAppearance, controller.signal)
      if (saveRequest.current === controller) onSaved()
    } catch (failure) {
      if (saveRequest.current !== controller) return
      if (failure instanceof ApiError && failure.status === 401) onSessionExpired()
      else {
        setError(saveErrorMessage(failure))
        if (!(failure instanceof ApiError) || failure.status >= 500) onRetryEquipment()
      }
    } finally {
      window.clearTimeout(timer)
      if (saveRequest.current === controller) {
        saveRequest.current = null
        setSaving(false)
        onSavingChange(false)
      }
    }
  }

  return (
    <div className="harbor-panel-body harbor-equipment-panel">
      <div className="harbor-item-layout">
        <div className="harbor-avatar-controls">
          <AvatarPreview avatarId={avatarId} equipment={draft} direction={direction} onDirectionChange={setDirection} />
          <AvatarChoices selected={avatarId} disabled={saving} onSelect={(id) => {
            setAvatarEdit(id)
            setError(null)
          }} />
          <dl className="harbor-equipment-slots">
            {EQUIPMENT_SLOTS.map((slot) => {
              const id = draft[slot]
              const asset = id ? getItemAsset(id, slot) : undefined
              const name = items.find((item) => item.id === id)?.name ?? asset?.name ?? id ?? '비어 있음'
              return (
                <div key={slot}>
                  <dt>{SLOT_LABELS[slot]}</dt>
                  <dd>
                    {asset && <img src={asset.icon} alt="" width="32" height="32" />}
                    <span>{name}</span>
                  </dd>
                  <button type="button" className="harbor-choice" disabled={!id || saving}
                    aria-label={`${SLOT_LABELS[slot]} 해제`} onClick={() => changeSlot(slot, null)}>해제</button>
                </div>
              )
            })}
          </dl>
        </div>

        <section className="harbor-item-catalog" aria-label="아이템 목록">
          <div className="harbor-item-filters" aria-label="슬롯 필터">
            <button type="button" className="harbor-choice" aria-pressed={filter === 'ALL'}
              onClick={() => setFilter('ALL')}>전체</button>
            {EQUIPMENT_SLOTS.map((slot) => (
              <button key={slot} type="button" className="harbor-choice" aria-pressed={filter === SLOT_TYPES[slot]}
                onClick={() => setFilter(SLOT_TYPES[slot])}>{SLOT_LABELS[slot]}</button>
            ))}
          </div>
          {list.status === 'loading' && <p className="harbor-panel-notice" role="status">아이템을 불러오고 있어요.</p>}
          {list.status === 'error' && (
            <div className="harbor-panel-notice" role="alert">
              <p>아이템을 불러오지 못했어요.</p>
              <button type="button" className="harbor-button" onClick={reloadItems}>다시 시도</button>
            </div>
          )}
          {list.status === 'ready' && visibleItems.length === 0 && <p className="harbor-panel-notice">표시할 아이템이 없어요.</p>}
          <div className="harbor-item-grid">
            {visibleItems.map((item) => {
              const slot = equipmentSlot(item.slotType)
              const asset = getItemAsset(item.id, slot)
              const equipped = draft[slot] === item.id
              const selected = slot === 'handheld' && selectedHand === item.id
              return (
                <button key={item.id} type="button" className="harbor-item-card" disabled={saving || !asset}
                  aria-pressed={equipped || selected} onClick={() => selectItem(item)}>
                  {asset && <img src={asset.icon} alt="" width="64" height="64" />}
                  <span>{item.name}</span>
                  {equipped && <small>장착 중</small>}
                  {selected && !equipped && <small>선택됨</small>}
                  {!asset && <small>이용 불가</small>}
                </button>
              )
            })}
          </div>
          {selectedHand && (
            <div className="harbor-hold-action">
              <span>{items.find((item) => item.id === selectedHand)?.name}</span>
              <button type="button" className="harbor-button" disabled={saving}
                onClick={() => changeSlot('handheld', selectedHand)}>들기</button>
            </div>
          )}
        </section>
      </div>

      {equipmentStatus === 'loading' && <p role="status" className="harbor-panel-notice">현재 착용 정보를 불러오고 있어요.</p>}
      {equipmentStatus === 'error' && (
        <div className="harbor-panel-notice" role="alert">
          <p>현재 착용 정보를 불러오지 못했어요. 미리보기는 이용할 수 있어요.</p>
          <button type="button" className="harbor-button" onClick={onRetryEquipment}>다시 시도</button>
        </div>
      )}
      {error && (
        <div className="harbor-panel-notice" role="alert">
          <p>{error}</p>
          <button type="button" className="harbor-choice" disabled={saving} onClick={reloadItems}>아이템 목록 다시 조회</button>
        </div>
      )}
      <footer className="harbor-equipment-actions">
        <button type="button" className="harbor-choice" disabled={saving} onClick={onClose}>취소</button>
        <button type="button" className="harbor-button" disabled={!canSave} onClick={() => void apply()}>
          {saving ? '저장 중' : '적용'}
        </button>
      </footer>
    </div>
  )
}
