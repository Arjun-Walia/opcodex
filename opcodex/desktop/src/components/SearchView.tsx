// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Search names, strings, comments, memory text, byte patterns and instructions; results open on click.
import { useEffect, useRef, useState, type FormEvent } from 'react';
import { useVirtualizer } from '@tanstack/react-virtual';
import { CornerDownRight, Loader2, Search, Square } from 'lucide-react';
import { call, EngineError } from '../engine/client';
import { runSearch, SEARCH_MODES, searchRequest, type SearchHit, type SearchMode, type SearchPage } from '../lib/search';
import { useSession } from '../state/session';

const ROW = 30;

type Status = { state: 'idle' } | { state: 'running' } | { state: 'done'; complete: boolean } | { state: 'error'; message: string };

/** The last finished search per program, so results are still there after opening one. */
const last = new Map<string, { mode: SearchMode; query: string; hits: SearchHit[]; status: Status }>();

export function SearchView() {
  const session = useSession();
  const kept = last.get(session.programId ?? '');
  const [mode, setMode] = useState<SearchMode>(kept?.mode ?? 'names');
  const [query, setQuery] = useState(kept?.query ?? '');
  const [caseSensitive, setCaseSensitive] = useState(false);
  const [utf16, setUtf16] = useState(false);
  const [hits, setHits] = useState<SearchHit[]>(kept?.hits ?? []);
  const [status, setStatus] = useState<Status>(kept?.status ?? { state: 'idle' });
  /** The running search; starting another or leaving the view stops it. */
  const current = useRef<{ stopped: boolean } | null>(null);
  const scroller = useRef<HTMLDivElement>(null);
  const virtual = useVirtualizer({ count: hits.length, getScrollElement: () => scroller.current, estimateSize: () => ROW, overscan: 20 });

  async function start(m: SearchMode = mode, q: string = query) {
    const request = searchRequest(m, q, { caseSensitive, utf16 });
    if ('error' in request) return setStatus({ state: 'error', message: request.error });
    if (current.current) current.current.stopped = true;
    const me = { stopped: false };
    current.current = me;
    setHits([]);
    setStatus({ state: 'running' });
    try {
      const run = await runSearch(
        (cursor) => call<SearchPage>(request.method, { ...request.params, programId: session.programId, limit: 500, ...(cursor ? { cursor } : {}) }),
        (found) => current.current === me && setHits(found),
        () => me.stopped,
      );
      if (current.current !== me) return;
      const done: Status = { state: 'done', complete: run.complete };
      setStatus(done);
      last.set(session.programId ?? '', { mode: m, query: q, hits: run.hits, status: done });
    } catch (e) {
      if (current.current !== me) return;
      setStatus({ state: 'error', message: e instanceof EngineError || e instanceof Error ? e.message : 'Search failed.' });
    }
  }

  // A search asked for from the command palette.
  const requestId = session.searchRequest?.id;
  const handled = useRef(kept ? requestId : undefined);
  useEffect(() => {
    const r = session.searchRequest;
    if (!r || handled.current === r.id) return;
    handled.current = r.id;
    setMode(r.mode);
    setQuery(r.query);
    void start(r.mode, r.query);
    // Runs once per palette request.
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [requestId]);

  const stopSearch = () => void (current.current && (current.current.stopped = true));
  useEffect(() => stopSearch, []);

  function submit(event: FormEvent) {
    event.preventDefault();
    void start();
  }

  const hint = SEARCH_MODES.find((m) => m.id === mode)?.hint;
  return (
    <div className="list-view">
      <form className="list-view-head search-head" onSubmit={submit} role="search">
        <select className="input compact-select" value={mode} onChange={(e) => setMode(e.target.value as SearchMode)} aria-label="Search in">
          {SEARCH_MODES.map((m) => (
            <option key={m.id} value={m.id}>
              {m.label}
            </option>
          ))}
        </select>
        <div className="filter" style={{ flex: 1 }}>
          <Search size={14} />
          <input className="input mono" autoFocus placeholder={hint} value={query} onChange={(e) => setQuery(e.target.value)} aria-label="Search for" />
        </div>
        {mode !== 'bytes' && mode !== 'instructions' && (
          <label className="edit-check">
            <input type="checkbox" checked={caseSensitive} onChange={(e) => setCaseSensitive(e.target.checked)} /> Match case
          </label>
        )}
        {mode === 'memory' && (
          <label className="edit-check">
            <input type="checkbox" checked={utf16} onChange={(e) => setUtf16(e.target.checked)} /> UTF-16
          </label>
        )}
        {status.state === 'running' ? (
          <button type="button" className="button" onClick={stopSearch}>
            <Square size={13} /> Stop
          </button>
        ) : (
          <button type="submit" className="button primary">
            Search
          </button>
        )}
      </form>
      <div className="search-status muted" role="status" aria-live="polite">
        {status.state === 'running' && (
          <>
            <Loader2 size={13} className="spin" /> Searching… {hits.length.toLocaleString()} found
          </>
        )}
        {status.state === 'done' &&
          `${hits.length.toLocaleString()} found${status.complete ? '' : ' (stopped before the end)'}`}
        {status.state === 'error' && <span className="edit-error">{status.message}</span>}
      </div>
      <div className="list-view-body" ref={scroller}>
        <div style={{ height: virtual.getTotalSize(), position: 'relative' }}>
          {virtual.getVirtualItems().map((v) => {
            const hit = hits[v.index];
            return (
              <button type="button" key={`${hit.address}:${v.index}`} className="string-line search-line" style={{ top: v.start, height: ROW }} onClick={() => session.openAddress(hit.address)}>
                <span className="fn-addr">{hit.address}</span>
                <span className="string-value">{hit.text ?? hit.bytes?.replace(/(..)(?!$)/g, '$1 ')}</span>
                <span className="muted">{hit.function ?? hit.block ?? hit.kind ?? ''}</span>
                <CornerDownRight size={13} className="go" />
              </button>
            );
          })}
        </div>
      </div>
    </div>
  );
}
