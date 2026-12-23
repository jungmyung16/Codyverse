import { useEffect, useRef, useState } from 'react'
import EquipmentPanel from '../avatar/EquipmentPanel'
import type { EquipmentPanelProps } from '../avatar/EquipmentPanel'
import QuestionPanel from '../question/QuestionPanel'

export type HarborPanelKind = 'question' | 'items'

interface HarborPanelProps extends EquipmentPanelProps {
  panel: HarborPanelKind
  onClose: () => void
  playerId: string
  questionReady: boolean
}

export default function HarborPanel({ panel, onClose, playerId, questionReady, ...equipmentProps }: HarborPanelProps) {
  const dialogRef = useRef<HTMLDialogElement>(null)
  const [saving, setSaving] = useState(false)

  useEffect(() => {
    const dialog = dialogRef.current
    if (!dialog) return

    dialog.showModal()
    return () => {
      if (dialog.open) dialog.close()
    }
  }, [])

  function close() {
    if (saving) return
    dialogRef.current?.close()
    onClose()
  }

  return (
    <dialog
      ref={dialogRef}
      className={`harbor-panel harbor-panel--${panel}`}
      aria-labelledby="harbor-panel-title"
      onCancel={(event) => {
        event.preventDefault()
        close()
      }}
    >
      <header className="harbor-panel-header">
        <h2 id="harbor-panel-title">{panel === 'question' ? '오늘의 질문' : '아이템'}</h2>
        <button type="button" className="harbor-button" disabled={saving} onClick={close}>닫기</button>
      </header>

      {panel === 'question' ? (
        <QuestionPanel playerId={playerId} ready={questionReady} onSessionExpired={equipmentProps.onSessionExpired} onSavingChange={setSaving} />
      ) : (
        <EquipmentPanel {...equipmentProps} onClose={close} onSavingChange={setSaving} />
      )}
    </dialog>
  )
}
