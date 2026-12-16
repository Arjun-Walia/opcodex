// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Patching bytes or one instruction, and exporting the patched file.
import { useEffect, useState } from 'react';
import { call, EngineError, isDesktopApp } from '../engine/client';
import { edit } from '../engine/edits';
import { checkHex, patchedFileName, spacedHex } from '../lib/patch';
import { useSession } from '../state/session';
import { Dialog, Field } from './Dialog';

type Mode = 'bytes' | 'instruction';

function errorText(e: unknown, fallback: string): string {
  return e instanceof EngineError || e instanceof Error ? e.message : fallback;
}

export function PatchDialog({ address: initial, onClose }: { address?: string; onClose: () => void }) {
  const session = useSession();
  const [address, setAddress] = useState(initial ?? session.location ?? '');
  const [mode, setMode] = useState<Mode>('bytes');
  const [text, setText] = useState('');
  const [current, setCurrent] = useState<string>();
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);
  const check = mode === 'bytes' ? checkHex(text) : null;
  const length = check && 'count' in check ? check.count : 8;

  useEffect(() => {
    if (!address.trim()) return setCurrent(undefined);
    let live = true;
    const timer = setTimeout(() => {
      call<{ hex: string }>('memory.read', { programId: session.programId, address: address.trim(), length }).then(
        (r) => live && setCurrent(spacedHex(r.hex)),
        () => live && setCurrent(undefined),
      );
    }, 150);
    return () => {
      live = false;
      clearTimeout(timer);
    };
  }, [address, length, session.programId]);

  async function save() {
    setBusy(true);
    setError(undefined);
    try {
      if (mode === 'bytes') {
        if (!check || 'error' in check) throw new Error(check && 'error' in check ? check.error : 'Type the bytes.');
        await edit(session.programId!, 'memory.patch', { address: address.trim(), hex: check.hex });
      } else {
        await edit(session.programId!, 'instruction.assemble', { address: address.trim(), instruction: text.trim() });
      }
      session.bump();
      onClose();
    } catch (e) {
      setError(errorText(e, 'The patch failed.'));
    } finally {
      setBusy(false);
    }
  }

  const inputError = mode === 'bytes' && text.trim() && check && 'error' in check ? check.error : undefined;
  return (
    <Dialog
      title="Patch"
      onClose={onClose}
      onSubmit={save}
      submitLabel="Write"
      busy={busy}
      disabled={!address.trim() || !text.trim() || !!inputError}
      error={error ?? inputError}
    >
      <Field label="Address">
        <input className="input mono" autoFocus={!initial} value={address} onChange={(e) => setAddress(e.target.value)} />
      </Field>
      <div className="segmented" role="radiogroup" aria-label="What to write">
        {(['bytes', 'instruction'] as Mode[]).map((m) => (
          <button type="button" key={m} role="radio" aria-checked={mode === m} onClick={() => setMode(m)}>
            {m === 'bytes' ? 'Bytes' : 'Instruction'}
          </button>
        ))}
      </div>
      <Field
        label={mode === 'bytes' ? 'New bytes (hex)' : 'Instruction'}
        hint={mode === 'bytes' ? 'For example 90 90 or c3.' : 'In this processor’s syntax, for example MOV EAX,0x7.'}
      >
        <input
          className="input mono"
          autoFocus={!!initial}
          value={text}
          onChange={(e) => setText(e.target.value)}
          aria-label={mode === 'bytes' ? 'New bytes' : 'Instruction'}
        />
      </Field>
      <p className="muted edit-hint">
        {current ? <>Now: <code>{current}</code>. </> : null}Code here is disassembled again. You can undo this in History.
      </p>
    </Dialog>
  );
}

export function ExportDialog({ onClose }: { onClose: () => void }) {
  const session = useSession();
  const program = session.programs.find((p) => p.programId === session.programId);
  const [path, setPath] = useState('');
  const [overwrite, setOverwrite] = useState(false);
  const [error, setError] = useState<string>();
  const [done, setDone] = useState<string>();
  const [busy, setBusy] = useState(false);

  async function choose() {
    if (!isDesktopApp()) return;
    const { save } = await import('@tauri-apps/plugin-dialog');
    const picked = await save({ title: 'Export the patched file', defaultPath: patchedFileName(program?.name ?? 'program') });
    if (picked) {
      setPath(picked);
      setOverwrite(false);
    }
  }

  async function run() {
    setBusy(true);
    setError(undefined);
    try {
      const result = await call<{ path: string; bytes: number }>('program.exportBinary', {
        programId: session.programId,
        path: path.trim(),
        overwrite,
      });
      setDone(`Wrote ${result.bytes.toLocaleString()} bytes to ${result.path}.`);
    } catch (e) {
      setError(errorText(e, 'The export failed.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog title="Export patched file" onClose={onClose} onSubmit={done ? onClose : run} submitLabel={done ? 'Done' : 'Export'} busy={busy} disabled={!path.trim()} error={error}>
      <p className="muted edit-hint">
        Writes {program?.name ?? 'the program'} in its original format with your byte patches applied. The project
        itself is not changed.
      </p>
      <Field label="Save as" hint={'A full path, for example C:\\work\\tar.patched.exe.'}>
        <div className="edit-row">
          <input className="input mono" value={path} onChange={(e) => setPath(e.target.value)} aria-label="Save as" />
          {isDesktopApp() && (
            <button type="button" className="button" onClick={choose}>
              Choose…
            </button>
          )}
        </div>
      </Field>
      <label className="edit-check">
        <input type="checkbox" checked={overwrite} onChange={(e) => setOverwrite(e.target.checked)} /> Replace the file if it exists
      </label>
      {done && <p className="notice" role="status">{done}</p>}
    </Dialog>
  );
}
