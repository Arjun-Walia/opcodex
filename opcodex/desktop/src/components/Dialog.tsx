// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// A small modal used by the edit dialogs: title, body, and Cancel / primary buttons.
import { useEffect, type FormEvent, type ReactNode } from 'react';
import { Loader2, X } from 'lucide-react';

interface Props {
  title: string;
  onClose: () => void;
  onSubmit: () => void;
  submitLabel: string;
  busy?: boolean;
  disabled?: boolean;
  error?: string;
  children: ReactNode;
  footer?: ReactNode;
}

export function Dialog({ title, onClose, onSubmit, submitLabel, busy, disabled, error, children, footer }: Props) {
  useEffect(() => {
    const onKey = (e: KeyboardEvent) => e.key === 'Escape' && onClose();
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  }, [onClose]);

  function submit(event: FormEvent) {
    event.preventDefault();
    if (!busy && !disabled) onSubmit();
  }

  return (
    <div className="palette-backdrop" onMouseDown={onClose}>
      <form
        className="sheet edit-dialog"
        role="dialog"
        aria-label={title}
        onMouseDown={(e) => e.stopPropagation()}
        onSubmit={submit}
      >
        <div className="sheet-head">
          <h2 className="edit-dialog-title">{title}</h2>
          <button type="button" className="icon-button" style={{ marginLeft: 'auto' }} aria-label="Close" onClick={onClose}>
            <X size={15} />
          </button>
        </div>
        <div className="edit-dialog-body">
          {children}
          {error && (
            <p className="edit-error" role="alert">
              {error}
            </p>
          )}
        </div>
        <div className="sheet-foot">
          {footer}
          <button type="button" className="button ghost" onClick={onClose}>
            Cancel
          </button>
          <button type="submit" className="button primary" disabled={busy || disabled}>
            {busy && <Loader2 size={14} className="spin" />} {submitLabel}
          </button>
        </div>
      </form>
    </div>
  );
}

/** A labelled field row inside a dialog. */
export function Field({ label, hint, children }: { label: string; hint?: string; children: ReactNode }) {
  return (
    <label className="edit-field">
      <span className="edit-label">{label}</span>
      {children}
      {hint && <span className="edit-hint">{hint}</span>}
    </label>
  );
}
