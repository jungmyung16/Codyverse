import { useEffect, useRef } from 'react'

export type HarborPanelKind = 'question' | 'items'

interface HarborPanelProps {
  panel: HarborPanelKind
  onClose: () => void
}

export default function HarborPanel({ panel, onClose }: HarborPanelProps) {
  const dialogRef = useRef<HTMLDialogElement>(null)

  useEffect(() => {
    const dialog = dialogRef.current
    if (!dialog) return

    dialog.showModal()
    return () => {
      if (dialog.open) dialog.close()
    }
  }, [])

  function close() {
    dialogRef.current?.close()
    onClose()
  }

  return (
    <dialog
      ref={dialogRef}
      className="harbor-panel"
      aria-labelledby="harbor-panel-title"
      onCancel={(event) => {
        event.preventDefault()
        close()
      }}
    >
      <header className="harbor-panel-header">
        <h2 id="harbor-panel-title">{panel === 'question' ? '오늘의 질문' : '아이템'}</h2>
        <button type="button" className="harbor-button" onClick={close}>닫기</button>
      </header>

      {panel === 'question' ? (
        <div className="harbor-panel-body">
          <p className="harbor-panel-notice">오늘의 질문 게시판을 준비 중이에요.</p>
        </div>
      ) : (
        <div className="harbor-panel-body">
          <div className="harbor-item-layout">
            <div className="harbor-avatar-preview">
              <div className="harbor-avatar-sprite" aria-hidden="true" />
              <p>항구 정령</p>
            </div>
            <dl className="harbor-equipment-slots">
              <div><dt>모자</dt><dd>비어 있음</dd></div>
              <div><dt>얼굴 장식</dt><dd>비어 있음</dd></div>
              <div><dt>휴대품</dt><dd>비어 있음</dd></div>
            </dl>
          </div>
          <p className="harbor-panel-notice">아이템을 준비 중이에요.</p>
        </div>
      )}
    </dialog>
  )
}
