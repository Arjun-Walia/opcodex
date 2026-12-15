// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { describe, expect, it, vi } from 'vitest';

const calls: { method: string; params: Record<string, unknown> }[] = [];
vi.mock('./client', () => ({
  call: vi.fn(async (method: string, params: Record<string, unknown>) => {
    calls.push({ method, params });
    return method === 'program.info' ? { revision: 41 } : { revision: 42, entryId: 'e1' };
  }),
}));

import { edit, REVERTIBLE } from './edits';

describe('edit', () => {
  it('sends the current revision with the change', async () => {
    const result = await edit('p1', 'memory.patch', { address: '0x10', hex: '90' });
    expect(calls).toEqual([
      { method: 'program.info', params: { programId: 'p1' } },
      { method: 'memory.patch', params: { address: '0x10', hex: '90', programId: 'p1', expectedRevision: 41 } },
    ]);
    expect(result).toEqual({ revision: 42, entryId: 'e1' });
  });

  it('knows which history entries can be reverted', () => {
    expect(REVERTIBLE.has('type.define')).toBe(true);
    expect(REVERTIBLE.has('program.exportBinary')).toBe(false);
  });
});
