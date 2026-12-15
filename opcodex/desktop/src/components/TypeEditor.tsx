// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// The structure, union, enum and typedef editor.
import { useState } from 'react';
import { ArrowDown, ArrowUp, Plus, Trash2 } from 'lucide-react';
import { EngineError } from '../engine/client';
import { edit } from '../engine/edits';
import { draftErrors, toDefinition, type FieldDraft, type TypeDraft, type ValueDraft } from '../lib/typeDraft';
import { useSession } from '../state/session';
import { Dialog, Field } from './Dialog';

function move<T>(list: T[], from: number, to: number): T[] {
  if (to < 0 || to >= list.length) return list;
  const next = [...list];
  const [item] = next.splice(from, 1);
  next.splice(to, 0, item);
  return next;
}

function RowTools({ index, count, onMove, onRemove }: { index: number; count: number; onMove: (to: number) => void; onRemove: () => void }) {
  return (
    <span className="row-tools">
      <button type="button" className="icon-button" aria-label="Move up" disabled={index === 0} onClick={() => onMove(index - 1)}>
        <ArrowUp size={13} />
      </button>
      <button type="button" className="icon-button" aria-label="Move down" disabled={index === count - 1} onClick={() => onMove(index + 1)}>
        <ArrowDown size={13} />
      </button>
      <button type="button" className="icon-button" aria-label="Remove" onClick={onRemove}>
        <Trash2 size={13} />
      </button>
    </span>
  );
}

function FieldsTable({ draft, setDraft }: { draft: TypeDraft; setDraft: (d: TypeDraft) => void }) {
  const offsets = draft.kind === 'struct' && !draft.packed;
  const update = (i: number, patch: Partial<FieldDraft>) =>
    setDraft({ ...draft, fields: draft.fields.map((f, j) => (j === i ? { ...f, ...patch } : f)) });
  return (
    <div className="type-table" role="table" aria-label="Fields">
      {draft.fields.map((f, i) => (
        <div className={`type-row ${offsets ? 'with-offset' : ''}`} role="row" key={i}>
          {offsets && <input className="input mono" placeholder="next" value={f.offset} onChange={(e) => update(i, { offset: e.target.value })} aria-label={`Offset of field ${i + 1}`} />}
          <input className="input mono" value={f.type} onChange={(e) => update(i, { type: e.target.value })} aria-label={`Type of field ${i + 1}`} />
          <input className="input mono" value={f.name} onChange={(e) => update(i, { name: e.target.value })} aria-label={`Name of field ${i + 1}`} />
          <input className="input" placeholder="Comment" value={f.comment} onChange={(e) => update(i, { comment: e.target.value })} aria-label={`Comment of field ${i + 1}`} />
          <RowTools index={i} count={draft.fields.length} onMove={(to) => setDraft({ ...draft, fields: move(draft.fields, i, to) })} onRemove={() => setDraft({ ...draft, fields: draft.fields.filter((_, j) => j !== i) })} />
        </div>
      ))}
      <button type="button" className="button ghost" onClick={() => setDraft({ ...draft, fields: [...draft.fields, { name: `field_${draft.fields.length}`, type: 'int', offset: '', comment: '' }] })}>
        <Plus size={13} /> Add field
      </button>
    </div>
  );
}

function ValuesTable({ draft, setDraft }: { draft: TypeDraft; setDraft: (d: TypeDraft) => void }) {
  const update = (i: number, patch: Partial<ValueDraft>) =>
    setDraft({ ...draft, values: draft.values.map((v, j) => (j === i ? { ...v, ...patch } : v)) });
  return (
    <div className="type-table" role="table" aria-label="Values">
      {draft.values.map((v, i) => (
        <div className="type-row" role="row" key={i}>
          <input className="input mono" value={v.name} onChange={(e) => update(i, { name: e.target.value })} aria-label={`Name of value ${i + 1}`} />
          <input className="input mono" value={v.value} onChange={(e) => update(i, { value: e.target.value })} aria-label={`Value ${i + 1}`} />
          <input className="input" placeholder="Comment" value={v.comment} onChange={(e) => update(i, { comment: e.target.value })} aria-label={`Comment of value ${i + 1}`} />
          <RowTools index={i} count={draft.values.length} onMove={(to) => setDraft({ ...draft, values: move(draft.values, i, to) })} onRemove={() => setDraft({ ...draft, values: draft.values.filter((_, j) => j !== i) })} />
        </div>
      ))}
      <button type="button" className="button ghost" onClick={() => setDraft({ ...draft, values: [...draft.values, { name: `VALUE_${draft.values.length}`, value: String(draft.values.length), comment: '' }] })}>
        <Plus size={13} /> Add value
      </button>
    </div>
  );
}

export function TypeEditor({ initial, isNew, onClose, onSaved }: { initial: TypeDraft; isNew: boolean; onClose: () => void; onSaved: (path: string) => void }) {
  const session = useSession();
  const [draft, setDraft] = useState(initial);
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);
  const problems = draftErrors(draft);

  async function save() {
    setBusy(true);
    setError(undefined);
    try {
      await edit(session.programId!, 'type.define', { path: draft.path.trim(), definition: toDefinition(draft) });
      session.bump();
      onSaved(draft.path.trim());
    } catch (e) {
      setError(e instanceof EngineError || e instanceof Error ? e.message : 'The type could not be saved.');
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog
      title={isNew ? `New ${draft.kind}` : `Edit ${draft.path}`}
      onClose={onClose}
      onSubmit={save}
      submitLabel="Save"
      busy={busy}
      disabled={problems.length > 0}
      error={error ?? problems[0]}
    >
      <Field label="Path" hint="Category and name, e.g. /net/Header.">
        <input className="input mono" value={draft.path} readOnly={!isNew} onChange={(e) => setDraft({ ...draft, path: e.target.value })} aria-label="Path" />
      </Field>
      {draft.kind === 'struct' && (
        <label className="edit-check">
          <input type="checkbox" checked={draft.packed} onChange={(e) => setDraft({ ...draft, packed: e.target.checked })} /> Lay out fields by alignment (packed)
        </label>
      )}
      {draft.kind === 'enum' && (
        <Field label="Size in bytes">
          <select className="input compact-select" value={draft.size} onChange={(e) => setDraft({ ...draft, size: Number(e.target.value) })} aria-label="Size in bytes">
            {[1, 2, 4, 8].map((n) => (
              <option key={n} value={n}>
                {n}
              </option>
            ))}
          </select>
        </Field>
      )}
      {draft.kind === 'typedef' && (
        <Field label="Stands for">
          <input className="input mono" value={draft.base} onChange={(e) => setDraft({ ...draft, base: e.target.value })} aria-label="Stands for" />
        </Field>
      )}
      {(draft.kind === 'struct' || draft.kind === 'union') && <FieldsTable draft={draft} setDraft={setDraft} />}
      {draft.kind === 'enum' && <ValuesTable draft={draft} setDraft={setDraft} />}
    </Dialog>
  );
}
