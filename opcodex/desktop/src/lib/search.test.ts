// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { describe, expect, it } from 'vitest';
import { bytePatternError, instructionQuery, runSearch, searchRequest, type SearchPage } from './search';

describe('byte patterns', () => {
  it('accepts spaced, compact and wildcard bytes', () => {
    expect(bytePatternError('48 8b ?? 24')).toBeNull();
    expect(bytePatternError('488b??24')).toBeNull();
    expect(bytePatternError('e8 4? ?')).toBeNull();
  });

  it('rejects what the engine rejects', () => {
    expect(bytePatternError('')).toMatch(/48 8b/);
    expect(bytePatternError('48 8b 2')).toMatch(/whole bytes/);
    expect(bytePatternError('zz')).toMatch(/hex/);
    expect(bytePatternError('?? ??')).toMatch(/known byte/);
    expect(bytePatternError('00 '.repeat(257))).toMatch(/256/);
  });
});

describe('search requests', () => {
  it('builds text searches with their scope and options', () => {
    expect(searchRequest('names', ' parse ')).toEqual({
      method: 'search.text',
      params: { query: 'parse', in: 'names', caseSensitive: false },
    });
    expect(searchRequest('memory', 'Key', { caseSensitive: true, utf16: true })).toEqual({
      method: 'search.text',
      params: { query: 'Key', in: 'memory', caseSensitive: true, encoding: 'utf16le' },
    });
  });

  it('validates byte patterns before asking the engine', () => {
    expect(searchRequest('bytes', '48 8b ?? 24')).toEqual({ method: 'search.bytes', params: { pattern: '48 8b ?? 24' } });
    expect(searchRequest('bytes', '4')).toHaveProperty('error');
    expect(searchRequest('names', '   ')).toHaveProperty('error');
  });

  it('splits instruction queries into mnemonic and operands, or a regex', () => {
    expect(instructionQuery('mov *rsp*')).toEqual({ mnemonic: 'mov', operands: '*rsp*' });
    expect(instructionQuery('ret')).toEqual({ mnemonic: 'ret' });
    expect(instructionQuery('/^XOR EAX,EAX$/')).toEqual({ regex: '^XOR EAX,EAX$' });
    expect(searchRequest('instructions', 'call *')).toEqual({
      method: 'search.instructions',
      params: { mnemonic: 'call', operands: '*' },
    });
  });
});

describe('runSearch', () => {
  const pages: SearchPage[] = [
    { items: [{ address: '1000' }], nextCursor: 'a', partial: true },
    { items: [], nextCursor: 'b', partial: true },
    { items: [{ address: '2000' }, { address: '3000' }] },
  ];

  it('follows cursors through partial pages to the end', async () => {
    const cursors: (string | undefined)[] = [];
    const progress: number[] = [];
    const run = await runSearch(
      async (cursor) => {
        cursors.push(cursor);
        return pages[cursors.length - 1];
      },
      (hits) => progress.push(hits.length),
      () => false,
    );
    expect(cursors).toEqual([undefined, 'a', 'b']);
    expect(progress).toEqual([1, 1, 3]);
    expect(run).toEqual({ hits: [{ address: '1000' }, { address: '2000' }, { address: '3000' }], complete: true });
  });

  it('stops between pages when cancelled', async () => {
    let calls = 0;
    let stop = false;
    const run = await runSearch(
      async () => {
        calls++;
        stop = true;
        return pages[0];
      },
      () => undefined,
      () => stop,
    );
    expect(calls).toBe(1);
    expect(run.complete).toBe(false);
    expect(run.hits).toEqual([]);
  });

  it('stops at the hit cap', async () => {
    const run = await runSearch(async () => pages[0], () => undefined, () => false, 1);
    expect(run).toEqual({ hits: [{ address: '1000' }], complete: false });
  });
});
