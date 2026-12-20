// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Retyping a variable or global, and editing a function's signature.
import { useState } from 'react';
import { EngineError } from '../engine/client';
import { edit } from '../engine/edits';
import type { FunctionDetail } from '../engine/types';
import { useEngine, useSession } from '../state/session';
import { Dialog, Field } from './Dialog';

function errorText(e: unknown, fallback: string): string {
  return e instanceof EngineError || e instanceof Error ? e.message : fallback;
}

/** What to retype: a function's parameter or local by name, or a global by address. */
export type RetypeTarget = { function: string; variable: string } | { address: string; label?: string };

export function RetypeDialog({ target, onClose }: { target: RetypeTarget; onClose: () => void }) {
  const session = useSession();
  const [type, setType] = useState('');
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);
  const what = 'variable' in target ? target.variable : target.label ?? target.address;

  async function save() {
    setBusy(true);
    setError(undefined);
    try {
      await edit(session.programId!, 'variable.retype', { ...stripLabel(target), type: type.trim() });
      session.bump();
      onClose();
    } catch (e) {
      setError(
        e instanceof EngineError && e.code === 'NOT_FOUND' && 'variable' in target
          ? `${what} exists only in the decompiled view, not in the function's variables, so it can't be retyped here.`
          : errorText(e, 'Retype failed.'),
      );
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog title={`Retype ${what}`} onClose={onClose} onSubmit={save} submitLabel="Retype" busy={busy} disabled={!type.trim()} error={error}>
      <Field label="New type" hint="For example uint, char *, Point[4] or /net/Header.">
        <input className="input mono" autoFocus value={type} onChange={(e) => setType(e.target.value)} aria-label="New type" />
      </Field>
    </Dialog>
  );
}

function stripLabel(target: RetypeTarget): Record<string, string> {
  if ('variable' in target) return { function: target.function, variable: target.variable };
  return { address: target.address };
}

export function SignatureDialog({ entry, signature, onClose }: { entry: string; signature: string; onClose: () => void }) {
  const session = useSession();
  const [prototype, setPrototype] = useState(signature);
  const [convention, setConvention] = useState('');
  const [error, setError] = useState<string>();
  const [busy, setBusy] = useState(false);

  async function save() {
    setBusy(true);
    setError(undefined);
    try {
      await edit(session.programId!, 'function.setSignature', {
        function: entry,
        prototype: prototype.trim(),
        ...(convention.trim() ? { callingConvention: convention.trim() } : {}),
      });
      session.bump();
      onClose();
    } catch (e) {
      setError(errorText(e, 'The signature could not be set.'));
    } finally {
      setBusy(false);
    }
  }

  return (
    <Dialog title="Edit signature" onClose={onClose} onSubmit={save} submitLabel="Save" busy={busy} disabled={!prototype.trim()} error={error}>
      <Field label="C prototype" hint="Name, return type and parameters, e.g. int parse(char * buf, uint len).">
        <textarea className="input mono edit-textarea" autoFocus value={prototype} onChange={(e) => setPrototype(e.target.value)} aria-label="C prototype" rows={3} />
      </Field>
      <Field label="Calling convention" hint="Leave empty to keep the current one, or e.g. __stdcall.">
        <input className="input mono" value={convention} onChange={(e) => setConvention(e.target.value)} aria-label="Calling convention" />
      </Field>
    </Dialog>
  );
}

/** Opens the signature editor for the current function, loading its signature first. */
export function CurrentSignatureDialog({ onClose }: { onClose: () => void }) {
  const session = useSession();
  const fn = useEngine<FunctionDetail>(session.location ? 'function.get' : null, { programId: session.programId, address: session.location }, []);
  if (!session.location || fn.error) {
    return (
      <Dialog title="Edit signature" onClose={onClose} onSubmit={onClose} submitLabel="Close" error={fn.error ?? 'Open a function first.'}>
        <span />
      </Dialog>
    );
  }
  if (!fn.data) return null;
  return <SignatureDialog entry={fn.data.entry} signature={fn.data.signature} onClose={onClose} />;
}
