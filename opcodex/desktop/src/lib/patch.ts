// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Checking bytes typed into the patch dialog.

export const MAX_PATCH = 4096;

export type HexCheck = { hex: string; count: number } | { error: string };

/** Normalises "90 90", "0x9090" or "90,90" to "9090", or explains what's wrong. */
export function checkHex(text: string): HexCheck {
  let compact = text.replace(/[\s,]/g, '');
  if (/^0x/i.test(compact)) compact = compact.slice(2);
  if (!compact) return { error: 'Type the bytes to write, e.g. 90 90.' };
  if (!/^[0-9a-f]+$/i.test(compact)) return { error: 'Use hex digits only, e.g. 90 90 or c3.' };
  if (compact.length % 2 !== 0) return { error: 'Each byte needs two hex digits.' };
  if (compact.length / 2 > MAX_PATCH) return { error: `A patch is at most ${MAX_PATCH} bytes.` };
  return { hex: compact.toLowerCase(), count: compact.length / 2 };
}

/** Shows hex as spaced byte pairs. */
export function spacedHex(hex: string): string {
  return hex.replace(/(..)(?!$)/g, '$1 ');
}

/** A suggested file name for the patched export, beside the original name. */
export function patchedFileName(name: string): string {
  const dot = name.lastIndexOf('.');
  return dot > 0 ? `${name.slice(0, dot)}.patched${name.slice(dot)}` : `${name}.patched`;
}
