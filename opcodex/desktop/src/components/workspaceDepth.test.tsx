// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { cleanup, fireEvent, render, screen, waitFor } from '@testing-library/react';

const calls: { method: string; params: Record<string, unknown> }[] = [];
const replies: Record<string, unknown> = {};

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
  call: vi.fn(async (method: string, params: Record<string, unknown> = {}) => {
    calls.push({ method, params });
    const reply = replies[method];
    if (reply instanceof Error) throw reply;
    return typeof reply === 'function' ? (reply as (p: unknown) => unknown)(params) : reply;
  }),
}));

// jsdom has no layout, so render every row of the virtual lists.
vi.mock('@tanstack/react-virtual', () => ({
  useVirtualizer: ({ count }: { count: number }) => ({
    getTotalSize: () => count * 30,
    getVirtualItems: () => Array.from({ length: count }, (_, index) => ({ index, start: index * 30 })),
  }),
}));

const session = {
  programId: 'p1',
  programs: [{ programId: 'p1', name: 'demo.exe', path: '/demo.exe', open: true }],
  location: '00401000',
  revision: 0,
  searchRequest: undefined as undefined | { mode: string; query: string; id: number },
  openAddress: vi.fn(async () => undefined),
  bump: vi.fn(),
  search: vi.fn(),
  setTab: vi.fn(),
  goTo: vi.fn(),
};

vi.mock('../state/session', async (importActual) => {
  const actual = await importActual<typeof import('../state/session')>();
  return { ...actual, useSession: () => session };
});

import { SearchView } from './SearchView';
import { SymbolsView } from './SymbolsView';
import { TypeEditor } from './TypeEditor';
import { PatchDialog } from './PatchDialogs';
import { retypeTarget } from './CodeViews';
import { searchSuggestions } from './CommandPalette';
import { newDraft } from '../lib/typeDraft';

beforeEach(() => {
  calls.length = 0;
  for (const key of Object.keys(replies)) delete replies[key];
  replies['program.info'] = { revision: 7 };
  vi.clearAllMocks();
});
afterEach(cleanup);

describe('SearchView', () => {
  it('searches names and opens a result', async () => {
    replies['search.text'] = { items: [{ address: '00401000', text: 'parse_header', kind: 'function', function: 'parse_header' }] };
    render(<SearchView />);
    fireEvent.change(screen.getByLabelText('Search for'), { target: { value: 'parse' } });
    fireEvent.submit(screen.getByRole('search'));
    await screen.findByText('parse_header', { selector: '.string-value' });
    expect(calls.find((c) => c.method === 'search.text')?.params).toMatchObject({ programId: 'p1', query: 'parse', in: 'names', caseSensitive: false });
    expect(screen.getByRole('status').textContent).toContain('1 found');
    fireEvent.click(screen.getByText('parse_header', { selector: '.string-value' }));
    expect(session.openAddress).toHaveBeenCalledWith('00401000');
  });

  it('a newer search replaces an older one that is still running', async () => {
    let releaseOld: () => void = () => undefined;
    replies['search.text'] = (p: { query: string }) =>
      p.query === 'old'
        ? new Promise((resolve) => (releaseOld = () => resolve({ items: [{ address: '1', text: 'old_hit', kind: 'function' }] })))
        : { items: [{ address: '2', text: 'new_hit', kind: 'function' }] };
    render(<SearchView />);
    fireEvent.change(screen.getByLabelText('Search for'), { target: { value: 'old' } });
    fireEvent.submit(screen.getByRole('search'));
    fireEvent.change(screen.getByLabelText('Search for'), { target: { value: 'new' } });
    fireEvent.submit(screen.getByRole('search'));
    await screen.findByText('new_hit', { selector: '.string-value' });
    releaseOld();
    await new Promise((r) => setTimeout(r, 20));
    expect(screen.queryByText('old_hit', { selector: '.string-value' })).toBeNull();
    expect(screen.getByRole('status').textContent).toContain('1 found');
  });

  it('checks a byte pattern before searching', async () => {
    render(<SearchView />);
    fireEvent.change(screen.getByLabelText('Search in'), { target: { value: 'bytes' } });
    fireEvent.change(screen.getByLabelText('Search for'), { target: { value: '48 8' } });
    fireEvent.submit(screen.getByRole('search'));
    await screen.findByText(/whole bytes/);
    expect(calls.some((c) => c.method === 'search.bytes')).toBe(false);
  });
});

describe('SymbolsView', () => {
  it('lists symbols and switches to imports', async () => {
    replies['symbol.list'] = {
      items: [{ id: 1, name: 'main', fullName: 'main', type: 'function', address: '00401000', namespace: 'Global', source: 'user', primary: true, external: false }],
    };
    replies['program.imports'] = { items: [{ library: 'KERNEL32.DLL', name: 'CreateFileW', address: 'EXTERNAL:00000001', function: true, references: 3 }] };
    render(<SymbolsView />);
    fireEvent.click(await screen.findByText('main'));
    expect(session.openAddress).toHaveBeenCalledWith('00401000');
    fireEvent.click(screen.getByRole('radio', { name: 'Imports' }));
    await screen.findByText('CreateFileW');
    expect(screen.getByText('3 refs')).toBeTruthy();
  });
});

describe('TypeEditor', () => {
  it('saves a new structure through type.define with the current revision', async () => {
    replies['type.define'] = { revision: 8, entryId: 'e' };
    const saved = vi.fn();
    render(<TypeEditor initial={newDraft('struct', '/net/Header')} isNew onClose={() => undefined} onSaved={saved} />);
    fireEvent.click(screen.getByText('Add field'));
    fireEvent.change(screen.getByLabelText('Type of field 2'), { target: { value: 'char *' } });
    fireEvent.change(screen.getByLabelText('Name of field 2'), { target: { value: 'name' } });
    fireEvent.click(screen.getByText('Save'));
    await waitFor(() => expect(saved).toHaveBeenCalledWith('/net/Header'));
    expect(calls.find((c) => c.method === 'type.define')?.params).toEqual({
      path: '/net/Header',
      programId: 'p1',
      expectedRevision: 7,
      definition: { kind: 'struct', packed: true, fields: [{ name: 'field_0', type: 'int' }, { name: 'name', type: 'char *' }] },
    });
  });

  it('will not save a draft with problems', () => {
    render(<TypeEditor initial={newDraft('struct', 'bad path')} isNew onClose={() => undefined} onSaved={() => undefined} />);
    expect(screen.getByRole('alert').textContent).toContain('/category/Name');
    expect((screen.getByText('Save').closest('button') as HTMLButtonElement).disabled).toBe(true);
  });
});

describe('PatchDialog', () => {
  it('writes normalised bytes at the address', async () => {
    replies['memory.read'] = { hex: '5548' };
    replies['memory.patch'] = { revision: 8, entryId: 'e' };
    const closed = vi.fn();
    render(<PatchDialog address="00401000" onClose={closed} />);
    fireEvent.change(screen.getByLabelText('New bytes'), { target: { value: '90 90' } });
    fireEvent.click(screen.getByText('Write'));
    await waitFor(() => expect(closed).toHaveBeenCalled());
    expect(calls.find((c) => c.method === 'memory.patch')?.params).toEqual({ address: '00401000', hex: '9090', programId: 'p1', expectedRevision: 7 });
    expect(session.bump).toHaveBeenCalled();
  });

  it('assembles an instruction instead', async () => {
    replies['memory.read'] = { hex: '' };
    replies['instruction.assemble'] = { revision: 8, entryId: 'e', bytes: 'b807000000' };
    render(<PatchDialog address="00401004" onClose={() => undefined} />);
    fireEvent.click(screen.getByRole('radio', { name: 'Instruction' }));
    fireEvent.change(screen.getByLabelText('Instruction'), { target: { value: 'MOV EAX,0x7' } });
    fireEvent.click(screen.getByText('Write'));
    await waitFor(() => expect(calls.some((c) => c.method === 'instruction.assemble')).toBe(true));
    expect(calls.find((c) => c.method === 'instruction.assemble')?.params).toMatchObject({ instruction: 'MOV EAX,0x7' });
  });

  it('explains malformed bytes', () => {
    render(<PatchDialog address="00401000" onClose={() => undefined} />);
    fireEvent.change(screen.getByLabelText('New bytes'), { target: { value: '9' } });
    expect(screen.getByRole('alert').textContent).toBe('Each byte needs two hex digits.');
  });
});

describe('decompiler retype and palette search', () => {
  it('retypes locals by name and globals by address', () => {
    expect(retypeTarget({ text: 'local_10', kind: 'variable', varName: 'local_10', address: '00401010' }, '00401000')).toEqual({
      function: '00401000',
      variable: 'local_10',
    });
    expect(retypeTarget({ text: 'DAT_00403000', kind: 'variable', globalAddress: '00403000' }, '00401000')).toEqual({
      address: '00403000',
      label: 'DAT_00403000',
    });
    expect(retypeTarget({ text: 'if', kind: 'syntax' }, '00401000')).toBeNull();
  });

  it('offers searches for what was typed, bytes only when it is a pattern', () => {
    expect(searchSuggestions('a')).toEqual([]);
    expect(searchSuggestions('parse').map((s) => s.mode)).toEqual(['names', 'strings', 'comments', 'memory', 'instructions']);
    expect(searchSuggestions('48 8b ?? 24').map((s) => s.mode)).toContain('bytes');
  });
});
