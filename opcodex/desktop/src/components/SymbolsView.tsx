// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Symbols, imports and exports, each filterable; clicking a row opens it.
import { useEffect, useMemo, useRef, useState } from 'react';
import { useVirtualizer } from '@tanstack/react-virtual';
import { CornerDownRight, Loader2, Search } from 'lucide-react';
import { call } from '../engine/client';
import type { ExportEntry, ImportEntry, Page, SymbolEntry, Xref } from '../engine/types';
import { useSession } from '../state/session';

type Kind = 'symbols' | 'imports' | 'exports';
type Row = { key: string; address: string; name: string; detail: string; meta: string; external: boolean };

const MAX_LOADED = 50_000;
const ROW = 30;
const SYMBOL_TYPES = ['function', 'label', 'namespace', 'class', 'library', 'parameter', 'local', 'global'];
const SOURCES = ['user', 'imported', 'analysis', 'default'];
const OPS: Record<Kind, string> = { symbols: 'symbol.list', imports: 'program.imports', exports: 'program.exports' };

export function toRows(kind: Kind, items: unknown[]): Row[] {
  if (kind === 'imports') {
    return (items as ImportEntry[]).map((i) => ({
      key: `${i.library}:${i.name}:${i.address}`,
      address: i.address,
      name: i.name,
      detail: i.library,
      meta: `${i.references} ref${i.references === 1 ? '' : 's'}`,
      external: true,
    }));
  }
  if (kind === 'exports') {
    return (items as ExportEntry[]).map((e) => ({
      key: e.address + e.name,
      address: e.address,
      name: e.name,
      detail: e.function ? 'function' : 'data',
      meta: '',
      external: false,
    }));
  }
  return (items as SymbolEntry[]).map((s) => ({
    key: String(s.id),
    address: s.address,
    name: s.fullName,
    detail: s.type,
    meta: s.source,
    external: s.external,
  }));
}

export function SymbolsView() {
  const session = useSession();
  const [kind, setKind] = useState<Kind>('symbols');
  const [type, setType] = useState('');
  const [source, setSource] = useState('');
  const [filter, setFilter] = useState('');
  const [rows, setRows] = useState<Row[]>([]);
  const [loading, setLoading] = useState(true);
  const [note, setNote] = useState<string>();
  const scroller = useRef<HTMLDivElement>(null);

  useEffect(() => {
    let live = true;
    setRows([]);
    setLoading(true);
    setNote(undefined);
    const filters = kind === 'symbols' ? { ...(type ? { type } : {}), ...(source ? { source } : {}) } : {};
    (async () => {
      let cursor: string | undefined;
      const all: Row[] = [];
      do {
        const page: Page<unknown> = await call(OPS[kind], { programId: session.programId, limit: 1000, ...filters, ...(cursor ? { cursor } : {}) });
        if (!live) return;
        all.push(...toRows(kind, page.items));
        setRows([...all]);
        cursor = page.nextCursor;
      } while (cursor && all.length < MAX_LOADED);
      if (live) setLoading(false);
    })().catch((e: Error) => {
      if (live) {
        setLoading(false);
        setNote(e.message);
      }
    });
    return () => {
      live = false;
    };
  }, [kind, type, source, session.programId, session.revision]);

  const shown = useMemo(() => {
    const needle = filter.trim().toLowerCase();
    return needle ? rows.filter((r) => r.name.toLowerCase().includes(needle) || r.detail.toLowerCase().includes(needle)) : rows;
  }, [rows, filter]);
  const virtual = useVirtualizer({ count: shown.length, getScrollElement: () => scroller.current, estimateSize: () => ROW, overscan: 20 });

  async function open(row: Row) {
    setNote(undefined);
    if (!row.external) return session.openAddress(row.address);
    const refs = await call<Page<Xref>>('xrefs.to', { programId: session.programId, address: row.address, limit: 1 }).catch(() => undefined);
    const from = refs?.items[0]?.from;
    if (from) await session.openAddress(from);
    else setNote(`Nothing in the program refers to ${row.name}.`);
  }

  return (
    <div className="list-view">
      <div className="list-view-head">
        <div className="segmented" role="radiogroup" aria-label="List">
          {(['symbols', 'imports', 'exports'] as Kind[]).map((k) => (
            <button type="button" key={k} role="radio" aria-checked={kind === k} onClick={() => setKind(k)}>
              {k[0].toUpperCase() + k.slice(1)}
            </button>
          ))}
        </div>
        <div className="filter" style={{ flex: 1, maxWidth: 360 }}>
          <Search size={14} />
          <input className="input" placeholder={`Filter ${kind}`} value={filter} onChange={(e) => setFilter(e.target.value)} aria-label={`Filter ${kind}`} />
        </div>
        {kind === 'symbols' && (
          <>
            <select className="input compact-select" value={type} onChange={(e) => setType(e.target.value)} aria-label="Symbol type">
              <option value="">All types</option>
              {SYMBOL_TYPES.map((t) => (
                <option key={t}>{t}</option>
              ))}
            </select>
            <select className="input compact-select" value={source} onChange={(e) => setSource(e.target.value)} aria-label="Source">
              <option value="">Any source</option>
              {SOURCES.map((s) => (
                <option key={s}>{s}</option>
              ))}
            </select>
          </>
        )}
        <span className="muted">
          {loading ? <Loader2 size={13} className="spin" /> : null} {shown.length.toLocaleString()} of {rows.length.toLocaleString()}
        </span>
      </div>
      {note && <p className="notice" style={{ margin: '8px 16px' }}>{note}</p>}
      <div className="list-view-body" ref={scroller}>
        <div style={{ height: virtual.getTotalSize(), position: 'relative' }}>
          {virtual.getVirtualItems().map((v) => {
            const row = shown[v.index];
            return (
              <button type="button" key={row.key} className="string-line symbol-line" style={{ top: v.start, height: ROW }} onClick={() => open(row)}>
                <span className="fn-addr">{row.address}</span>
                <span className="fn-name">{row.name}</span>
                <span className="muted">{row.detail}</span>
                <span className="muted">{row.meta}</span>
                <CornerDownRight size={13} className="go" />
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
}
