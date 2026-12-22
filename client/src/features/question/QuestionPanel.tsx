import { useState } from 'react'
import { useQuestionBoard } from './useQuestionBoard'

interface QuestionPanelProps {
  playerId: string
  ready: boolean
  onSessionExpired: () => void
  onSavingChange: (saving: boolean) => void
}

const answerTimeFormatter = new Intl.DateTimeFormat('ko-KR', {
  timeZone: 'Asia/Seoul',
  hour: 'numeric',
  minute: '2-digit',
})

export default function QuestionPanel({ playerId, ready, onSessionExpired, onSavingChange }: QuestionPanelProps) {
  const { board, draft, setDraft, loading, saving, readError, notice, ownAnswer, canChange, refresh, change } =
    useQuestionBoard(playerId, ready, onSessionExpired, onSavingChange)
  const [deleteConfirmation, setDeleteConfirmation] = useState<string | null>(null)
  const question = board?.question ?? null
  const activeDraft = draft && question && draft.questionId === question.id && draft.answerId === (ownAnswer?.id ?? null) ? draft : null
  const preservedDraft = draft && !activeDraft && draft.body.trim() ? draft : null
  const showComposer = question && board?.answersReady && (!ownAnswer || activeDraft) && !preservedDraft
  const confirmingDelete = ownAnswer !== null && deleteConfirmation === ownAnswer.id

  function usePreservedDraft() {
    if (!question || !preservedDraft || !canChange) return
    setDraft({ questionId: question.id, answerId: ownAnswer?.id ?? null, body: preservedDraft.body })
  }

  return (
    <div className="harbor-panel-body harbor-question-panel">
      {!ready && <p className="harbor-panel-notice" role="status">항구 연결을 확인하고 있어요. 작성한 내용은 유지돼요.</p>}
      {notice && <p className="harbor-panel-notice" role="status">{notice}</p>}
      <div className="harbor-question-toolbar">
        {question && <time dateTime={question.questionDate}>{question.questionDate.replaceAll('-', '.')} · 한국 시간</time>}
        <button type="button" className="harbor-choice" disabled={!ready || loading || saving} onClick={() => void refresh()}>
          다시 불러오기
        </button>
      </div>
      {loading && <p className="harbor-panel-notice" role="status">게시판을 불러오고 있어요.</p>}
      {readError && <p className="harbor-panel-notice" role="alert">{readError}</p>}
      {board && !question && <p className="harbor-panel-notice">오늘 등록된 질문이 없어요.</p>}

      {question && (
        <section className="harbor-question-heading" aria-labelledby="today-question-body">
          <h3 id="today-question-body">{question.body}</h3>
        </section>
      )}

      {question && board?.answersReady && (
        <section aria-labelledby="question-answer-heading" className="harbor-question-answers">
          <h3 id="question-answer-heading">답변 {board.answers.length}개</h3>
          {board.answers.length === 0 ? <p className="harbor-panel-notice">아직 등록된 답변이 없어요.</p> : (
            <ul className="harbor-answer-list">
              {board.answers.map((answer) => (
                <li key={answer.id} className={`harbor-answer${answer.authorId === playerId ? ' harbor-answer--mine' : ''}`}>
                  <div className="harbor-answer-meta">
                    <strong>{answer.displayName}{answer.authorId === playerId && <small> · 나</small>}</strong>
                    <time dateTime={answer.createdAt}>{answerTimeFormatter.format(new Date(answer.createdAt))}</time>
                  </div>
                  <p>{answer.body}</p>
                  {answer.authorId === playerId && (
                    <div className="harbor-question-actions">
                      <button type="button" className="harbor-choice" disabled={!canChange || !!activeDraft || !!preservedDraft}
                        onClick={() => {
                          setDeleteConfirmation(null)
                          setDraft({ questionId: question.id, answerId: answer.id, body: answer.body })
                        }}>수정</button>
                      <button type="button" className="harbor-choice" disabled={!canChange || !!activeDraft}
                        onClick={() => setDeleteConfirmation(answer.id)}>삭제</button>
                    </div>
                  )}
                </li>
              ))}
            </ul>
          )}
        </section>
      )}

      {confirmingDelete && ownAnswer && (
        <section className="harbor-question-preserved" aria-label="답변 삭제 확인">
          <p>등록한 답변을 삭제할까요?</p>
          <div className="harbor-question-actions">
            <button type="button" className="harbor-choice" disabled={saving} onClick={() => setDeleteConfirmation(null)}>취소</button>
            <button type="button" className="harbor-button" disabled={!canChange} onClick={() => {
              setDeleteConfirmation(null)
              void change({ kind: 'delete', answer: ownAnswer })
            }}>답변 삭제</button>
          </div>
        </section>
      )}

      {preservedDraft && (
        <section className="harbor-question-preserved" aria-labelledby="preserved-answer-title">
          <h3 id="preserved-answer-title">보존된 작성 내용</h3>
          <p>이전에 작성하던 내용이에요. 새 질문과 본인 답변을 확인한 뒤 사용할 수 있어요.</p>
          <textarea aria-label="보존된 답변" readOnly value={preservedDraft.body} rows={3} />
          <div className="harbor-question-actions">
            <button type="button" className="harbor-choice" disabled={saving} onClick={() => setDraft(null)}>작성 내용 지우기</button>
            <button type="button" className="harbor-button" disabled={!canChange} onClick={usePreservedDraft}>이 내용 사용하기</button>
          </div>
        </section>
      )}

      {showComposer && question && (
        <section className="harbor-question-composer">
          <label htmlFor="question-answer-body">{ownAnswer ? '내 답변 수정' : '내 답변 작성'}</label>
          <textarea id="question-answer-body" rows={4} value={activeDraft?.body ?? ''} disabled={saving}
            placeholder="오늘의 이야기를 남겨 보세요."
            onChange={(event) => setDraft({ questionId: question.id, answerId: ownAnswer?.id ?? null, body: event.target.value })} />
          <div className="harbor-question-actions">
            {ownAnswer && <button type="button" className="harbor-choice" disabled={saving} onClick={() => setDraft(null)}>취소</button>}
            <button type="button" className="harbor-button" disabled={!canChange || !activeDraft?.body.trim()} onClick={() => {
              if (activeDraft) void change({ kind: 'save', draft: activeDraft })
            }}>{saving ? '저장 중' : ownAnswer ? '수정 저장' : '답변 등록'}</button>
          </div>
        </section>
      )}
    </div>
  )
}
