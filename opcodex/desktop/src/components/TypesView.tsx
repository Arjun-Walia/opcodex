// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Data types in the program, the built-in types and bundled archives; edit, create, delete, apply.
import { useEffect, useMemo, useState } from 'react';
import { Loader2, Pencil, Plus, Search, Trash2 } from 'lucide-react';
import { EngineError } from '../engine/client';
import { edit } from '../engine/edits';
import type { Page, TypeSummary } from '../engine/types';
import { draftFromType, isEditable, newDraft, type EditableKind, type TypeDetail, type TypeDraft } from '../lib/typeDraft';
import { useEngine, useSession } from '../state/session';
import { TypeEditor } from './TypeEditor';

type Source = 'program' | 'builtin' | 'archive';

function TypeDetailPanel({ detail, editable, onEdit, onDeleted }: { detail: TypeDetail; editable: boolean; onEdit: () => void; onDeleted: () => void }) {
  const session = useSession();
  const [address, setAddress] = useState('');
  const [note, setNote] = useState<string>();

  async function run(action: () => Promise<unknown>, done: string) {
    setNote(undefined);
    try {
      await action();
      session.bump();
      setNote(done);
    } catch (e) {
      setNote(e instanceof EngineError || e instanceof Error ? e.message : 'That did not work.');
    }
  }

  const remove = () =>
    run(async () => {
      await edit(session.programId!, 'type.define', { path: detail.path });
      onDeleted();
    }, `Deleted ${detail.path}. Undo it in History.`);
  const apply = () =>
    run(() => edit(session.programId!, 'data.define', { address: address.trim(), type: detail.path, replace: true }), `Applied ${detail.name} at ${address.trim()}.`);

  return (
    <section className="type-detail" aria-label={`Type ${detail.path}`}>
      <h2 className="panel-title">
        <span className="mono">{detail.path}</span>
        {editable && (
          <span className="row-tools">
            <button type="button" className="icon-button" aria-label="Edit type" onClick={onEdit}>
              <Pencil size={14} />
            </button>
            <button type="button" className="icon-button" aria-label="Delete type" onClick={remove}>
              <Trash2 size={14} />
            </button>
          </span>
        )}
      </h2>
      <dl className="kv">
        <dt>Kind</dt>
        <dd>{detail.kind}</dd>
        <dt>Size</dt>
        <dd>{detail.length > 0 ? `${detail.length} bytes` : 'variable'}</dd>
        {detail.type && (
          <>
            <dt>Stands for</dt>
            <dd className="mono">{detail.type}</dd>
          </>
        )}
      </dl>
      {detail.fields && (
        <table className="type-members">
          <thead>
            <tr><th>Offset</th><th>Type</th><th>Name</th><th>Comment</th></tr>
          </thead>
          <tbody>
            {detail.fields.map((f) => (
              <tr key={`${f.offset}:${f.name}`}>
                <td className="mono">{f.offset.toString(16).padStart(4, '0')}</td>
                <td className="mono">{f.typeName ?? f.type}</td>
                <td className="mono">{f.name}</td>
                <td className="muted">{f.comment}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {detail.values && (
        <table className="type-members">
          <thead>
            <tr><th>Name</th><th>Value</th><th>Comment</th></tr>
          </thead>
          <tbody>
            {detail.values.map((v) => (
              <tr key={v.name}>
                <td className="mono">{v.name}</td>
                <td className="mono">{v.value}</td>
                <td className="muted">{v.comment}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      {editable && detail.length > 0 && (
        <form className="edit-row" style={{ marginTop: 14 }} onSubmit={(e) => (e.preventDefault(), address.trim() && apply())}>
          <input className="input mono" placeholder="Address" value={address} onChange={(e) => setAddress(e.target.value)} aria-label="Apply at address" />
          <button type="submit" className="button" disabled={!address.trim()}>
            Apply at address
          </button>
        </form>
      )}
      {note && <p className="notice" role="status">{note}</p>}
    </section>
  );
}

export function TypesView() {
  const session = useSession();
  const [source, setSource] = useState<Source>('program');
  const [archive, setArchive] = useState('');
  const [filter, setFilter] = useState('');
  const [selected, setSelected] = useState<string>();
  const [editing, setEditing] = useState<{ draft: TypeDraft; isNew: boolean }>();
  const archives = useEngine<string[]>(source === 'archive' ? 'type.archives' : null, {}, []);
  const ready = source !== 'archive' || !!archive;
  const where = { programId: session.programId, source, ...(source === 'archive' ? { archive } : {}) };
  const list = useEngine<Page<TypeSummary>>(ready ? 'type.list' : null, { ...where, limit: 1000, ...(filter.trim() ? { query: filter.trim() } : {}) }, [session.revision]);
  const detail = useEngine<TypeDetail>(ready && selected ? 'type.get' : null, { ...where, path: selected }, [session.revision]);

  useEffect(() => setSelected(undefined), [source, archive]);
  const types = useMemo(() => list.data?.items ?? [], [list.data]);

  function create(kind: EditableKind) {
    setEditing({ draft: newDraft(kind, `/${session.programs.find((p) => p.programId === session.programId)?.name ?? 'types'}/New${kind[0].toUpperCase()}${kind.slice(1)}`), isNew: true });
  }

  return (
    <div className="types-view">
      <div className="list-view types-list">
        <div className="list-view-head">
          <select className="input compact-select" value={source} onChange={(e) => setSource(e.target.value as Source)} aria-label="Types from">
            <option value="program">This program</option>
            <option value="builtin">Built-in</option>
            <option value="archive">Archive</option>
          </select>
          {source === 'archive' && (
            <select className="input compact-select" value={archive} onChange={(e) => setArchive(e.target.value)} aria-label="Archive">
              <option value="">Choose…</option>
              {archives.data?.map((a) => <option key={a}>{a}</option>)}
            </select>
          )}
        </div>
        <div className="list-view-head">
          <div className="filter" style={{ flex: 1 }}>
            <Search size={14} />
            <input className="input" placeholder="Filter types" value={filter} onChange={(e) => setFilter(e.target.value)} aria-label="Filter types" />
          </div>
          {list.loading && <Loader2 size={13} className="spin" />}
        </div>
        {source === 'program' && (
          <div className="type-new" role="group" aria-label="New type">
            <Plus size={13} />
            {(['struct', 'union', 'enum', 'typedef'] as EditableKind[]).map((k) => (
              <button type="button" key={k} className="button ghost" onClick={() => create(k)}>
                {k}
              </button>
            ))}
          </div>
        )}
        <div className="list-view-body" role="listbox" aria-label="Types">
          {types.map((t) => (
            <button type="button" role="option" aria-selected={selected === t.path} key={t.path} className="type-item" onClick={() => setSelected(t.path)}>
              <span className="fn-name">{t.name}</span>
              <span className="muted">{t.kind}</span>
              <span className="fn-addr">{t.category}</span>
            </button>
          ))}
          {list.data?.nextCursor && <p className="muted" style={{ padding: '6px 16px' }}>Showing the first 1,000. Filter to narrow down.</p>}
          {list.error && <p className="notice" style={{ margin: 12 }}>{list.error}</p>}
        </div>
      </div>
      <div className="types-detail">
        {detail.data ? (
          <TypeDetailPanel
            key={detail.data.path}
            detail={detail.data}
            editable={source === 'program' && isEditable(detail.data.kind)}
            onEdit={() => setEditing({ draft: draftFromType(detail.data!), isNew: false })}
            onDeleted={() => setSelected(undefined)}
          />
        ) : (
          <div className="empty-state">
            <div>
              <h4>Pick a type</h4>
              <p>See its fields, edit structures and enums, or create new ones and apply them at an address.</p>
            </div>
          </div>
        )}
      </div>
      {editing && (
        <TypeEditor
          initial={editing.draft}
          isNew={editing.isNew}
          onClose={() => setEditing(undefined)}
          onSaved={(path) => {
            setEditing(undefined);
            setSelected(path);
          }}
        />
      )}
    </div>
  );
}
