// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { useEffect, useMemo, useRef, useState } from 'react';
import { CornerDownRight, Download, FileText, Loader2, Play, Search } from 'lucide-react';
import { call, EngineError } from '../engine/client';
import type { Job, ReportFile, ScanFinding, ScanPage } from '../engine/types';
import {
  countBySeverity, downloadText, exportName, filterFindings, findingTarget, SEVERITIES, type SeverityFilter,
} from '../lib/findings';
import { useSession } from '../state/session';

const PAGE = 1000;
const POLL_MS = 500;

function message(e: unknown, fallback: string): string {
  return e instanceof EngineError || e instanceof Error ? e.message : fallback;
}

async function loadAll(programId: string): Promise<{ page: ScanPage; items: ScanFinding[] } | null> {
  const items: ScanFinding[] = [];
  let cursor: string | undefined;
  let first: ScanPage | undefined;
  try {
    do {
      const page = await call<ScanPage>('scan.results', { programId, limit: PAGE, ...(cursor ? { cursor } : {}) });
      first ??= page;
      items.push(...page.items);
      cursor = page.nextCursor;
    } while (cursor);
  } catch (e) {
    if (e instanceof EngineError && e.code === 'NOT_FOUND') return null;
    throw e;
  }
  return first ? { page: first, items } : null;
}

/** Polls a job until it ends, or returns undefined once `wanted()` turns false (view closed or program changed). */
async function waitFor(jobId: string, onProgress: (job: Job) => void, wanted: () => boolean): Promise<Job | undefined> {
  for (;;) {
    if (!wanted()) return undefined;
    const job = await call<Job>('job.get', { jobId });
    if (job.state !== 'running') return job;
    onProgress(job);
    await new Promise((r) => setTimeout(r, POLL_MS));
  }
}

function useScan(programId: string | undefined, revision: number) {
  const [scan, setScan] = useState<{ page: ScanPage; items: ScanFinding[] } | null>(null);
  const [state, setState] = useState<'loading' | 'idle' | 'running'>('loading');
  const [progress, setProgress] = useState<string>();
  const [error, setError] = useState<string>();
  /** The program on screen; work started for another one is ignored when it ends. */
  const shown = useRef(programId);

  useEffect(() => {
    shown.current = programId;
    setScan(null);
    setError(undefined);
    return () => {
      shown.current = undefined;
    };
  }, [programId]);

  useEffect(() => {
    let live = true;
    setState('loading');
    if (programId) {
      loadAll(programId)
        .then((s) => live && setScan(s))
        .catch((e) => live && setError(message(e, 'Could not load findings.')))
        .finally(() => live && setState('idle'));
    }
    return () => {
      live = false;
    };
  }, [programId, revision]);

  async function run() {
    if (!programId) return;
    const stillShown = () => shown.current === programId;
    setState('running');
    setError(undefined);
    try {
      const started = await call<{ jobId: string }>('scan.run', { programId, background: true });
      const job = await waitFor(started.jobId, (j) => stillShown() && setProgress(j.message), stillShown);
      if (!job || !stillShown()) return;
      if (job.state === 'failed') throw new Error(job.message || 'The scan failed.');
      const loaded = await loadAll(programId);
      if (stillShown()) setScan(loaded);
    } catch (e) {
      if (stillShown()) setError(message(e, 'The scan failed.'));
    } finally {
      if (stillShown()) {
        setProgress(undefined);
        setState('idle');
      }
    }
  }

  return { scan, state, progress, error, setError, run };
}

export function FindingsView() {
  const session = useSession();
  const { scan, state, progress, error, setError, run } = useScan(session.programId, session.revision);
  const [severity, setSeverity] = useState<SeverityFilter>('all');
  const [text, setText] = useState('');
  const items = useMemo(() => scan?.items ?? [], [scan]);
  const shown = useMemo(() => filterFindings(items, severity, text), [items, severity, text]);
  const counts = useMemo(() => countBySeverity(items), [items]);
  const programName = session.programs.find((p) => p.programId === session.programId)?.name ?? 'program';

  function open(finding: ScanFinding) {
    const target = findingTarget(finding);
    session.goTo(target.entry);
    session.setTab(target.tab);
  }

  async function exportSarif() {
    try {
      const log = await call<unknown>('scan.sarif', { programId: session.programId, scanId: scan?.page.scanId });
      downloadText(exportName(programName, 'sarif'), JSON.stringify(log, null, 2), 'application/sarif+json');
    } catch (e) {
      setError(message(e, 'Could not export SARIF.'));
    }
  }

  async function exportReport(format: 'html' | 'markdown') {
    try {
      const report = await call<ReportFile>('report.generate', { programId: session.programId, format, scanId: scan?.page.scanId });
      downloadText(report.fileName, report.content, report.mediaType);
    } catch (e) {
      setError(message(e, 'Could not write the report.'));
    }
  }

  return (
    <div className="list-view findings-view">
      <div className="list-view-head">
        <div className="segmented" role="radiogroup" aria-label="Severity">
          {(['all', ...SEVERITIES] as SeverityFilter[]).map((s) => (
            <button type="button" key={s} role="radio" aria-checked={severity === s} onClick={() => setSeverity(s)}>
              {s === 'all' ? `All ${items.length}` : `${s[0].toUpperCase()}${s.slice(1)} ${counts[s]}`}
            </button>
          ))}
        </div>
        <div className="filter" style={{ flex: 1, maxWidth: 320 }}>
          <Search size={14} />
          <input className="input" placeholder="Filter findings" value={text} onChange={(e) => setText(e.target.value)} />
        </div>
        <span className="spacer" />
        <button type="button" className="button ghost" onClick={() => exportReport('html')} title="Save an HTML report of the triage, findings and history">
          <FileText size={14} /> Export report
        </button>
        <button type="button" className="button ghost" disabled={!scan} onClick={exportSarif} title="Save the findings as SARIF 2.1.0">
          <Download size={14} /> Export SARIF
        </button>
        <button type="button" className="button primary" disabled={state !== 'idle'} onClick={run}>
          {state === 'running' ? <Loader2 size={14} className="spin" /> : <Play size={14} />} {scan ? 'Scan again' : 'Scan'}
        </button>
      </div>
      {error && <p className="notice" style={{ padding: '0 16px' }} role="alert">{error}</p>}
      {state === 'running' && <p className="notice muted" style={{ padding: '0 16px' }}>{progress || 'Scanning functions…'}</p>}
      <div className="list-view-body">
        {state === 'loading' && <p className="muted" style={{ padding: 16 }}><Loader2 size={13} className="spin" /> Loading findings</p>}
        {state !== 'loading' && !scan && (
          <div className="empty-state">
            <div>
              <h4>No scan yet</h4>
              <p>Scan this program for risky calls, format strings, unchecked sizes, hard-coded secrets and weak crypto.</p>
            </div>
          </div>
        )}
        {scan && shown.length === 0 && <p className="muted" style={{ padding: 16 }}>No findings match.</p>}
        {shown.map((f) => (
          <button type="button" key={`${f.ruleId}:${f.address}:${f.message}`} className="finding-line" onClick={() => open(f)} title={f.message}>
            <span className={`chip sev-${f.severity}`}>{f.severity}</span>
            <span className="fn-addr">{f.address}</span>
            <span className="finding-rule">{f.ruleId}</span>
            <span className="finding-text">
              <span className="finding-fn">{f.function ?? 'data'}</span> {f.message}
            </span>
            <span className="muted">{f.confidence} confidence</span>
            <CornerDownRight size={13} className="go" />
          </button>
        ))}
      </div>
    </div>
  );
}
