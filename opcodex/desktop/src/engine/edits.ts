// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Journaled edits: read the program's current revision, then make the change against it.
import { call } from './client';

export interface EditResult {
  revision: number;
  entryId: string;
  [extra: string]: unknown;
}

/** Calls a write operation with the program's current revision as expectedRevision. */
export async function edit(programId: string, method: string, params: Record<string, unknown>): Promise<EditResult> {
  const info = await call<{ revision: number }>('program.info', { programId });
  return call<EditResult>(method, { ...params, programId, expectedRevision: info.revision });
}

/** Journal operations that history.revert can undo one by one. */
export const REVERTIBLE = new Set([
  'symbol.rename',
  'comment.set',
  'memory.patch',
  'instruction.assemble',
  'code.define',
  'data.define',
  'listing.clear',
  'type.define',
  'variable.retype',
  'function.setSignature',
]);
