// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { afterEach, describe, expect, it, vi } from 'vitest';
import { cleanup, render, screen } from '@testing-library/react';

const replies: Record<string, (params: Record<string, unknown>) => unknown> = {};

vi.mock('../engine/client', () => ({
  EngineError: class extends Error {
    constructor(
      readonly code: string,
      message: string,
    ) {
      super(message);
    }
  },
  isDesktopApp: () => false,
  call: vi.fn(async (method: string, params: Record<string, unknown> = {}) => replies[method]?.(params)),
}));

vi.mock('@tanstack/react-virtual', () => ({
  useVirtualizer: ({ count }: { count: number }) => ({
    getTotalSize: () => count * 30,
    getVirtualItems: () => Array.from({ length: count }, (_, index) => ({ index, start: index * 30 })),
  }),
}));

const session = {
  programId: 'p1',
  programs: [
    { programId: 'p1', name: 'one.exe', path: '/one.exe', open: true },
    { programId: 'p2', name: 'two.exe', path: '/two.exe', open: true },
  ],
  revision: 0,
  openAddress: vi.fn(async () => undefined),
  setTab: vi.fn(),
};

vi.mock('../state/session', async (importActual) => {
  const actual = await importActual<typeof import('../state/session')>();
  return { ...actual, useSession: () => session };
});

import { FindingsView } from './FindingsView';

function page(message: string) {
  return {
    scanId: 's1', revision: 0, time: '2026-12-15T00:00:00Z', total: 1, counts: { high: 1, medium: 0, low: 0 },
    items: [{ ruleId: 'OPX001', severity: 'high', confidence: 'high', address: '00401000', message, evidence: {} }],
  };
}

afterEach(cleanup);

describe('FindingsView', () => {
  it("drops the previous program's findings as soon as another program is chosen", async () => {
    replies['scan.results'] = (p) => (p.programId === 'p1' ? page('finding in one.exe') : new Promise(() => undefined));
    const view = render(<FindingsView />);
    await screen.findByText('finding in one.exe');
    session.programId = 'p2';
    view.rerender(<FindingsView />);
    expect(screen.queryByText('finding in one.exe')).toBeNull();
    session.programId = 'p1';
  });
});
