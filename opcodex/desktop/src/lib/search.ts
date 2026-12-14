// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Building search requests and paging through time-bounded search results.

export type SearchMode = 'names' | 'comments' | 'strings' | 'memory' | 'bytes' | 'instructions';

export const SEARCH_MODES: { id: SearchMode; label: string; hint: string }[] = [
  { id: 'names', label: 'Names', hint: 'Functions, labels, variables' },
  { id: 'strings', label: 'Strings', hint: 'Defined strings' },
  { id: 'comments', label: 'Comments', hint: 'Every comment kind' },
  { id: 'memory', label: 'Text in memory', hint: 'Raw bytes as text' },
  { id: 'bytes', label: 'Bytes', hint: 'Hex with ?? wildcards: 48 8b ?? 24' },
  { id: 'instructions', label: 'Instructions', hint: 'mov *rsp*  or  /regex/' },
];

export interface SearchHit {
  address: string;
  text?: string;
  bytes?: string;
  kind?: string;
  function?: string;
  block?: string;
}

export interface SearchPage {
  items: SearchHit[];
  nextCursor?: string;
  /** The engine's time budget ran out before the page filled; more may follow. */
  partial?: boolean;
}

export interface SearchOptions {
  caseSensitive?: boolean;
  utf16?: boolean;
}

export type SearchRequest = { method: string; params: Record<string, unknown> } | { error: string };

const MAX_PATTERN = 256;

/** Checks a byte pattern the way the engine does; returns a message, or null when it's fine. */
export function bytePatternError(text: string): string | null {
  const words = text.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return 'Write bytes like 48 8b ?? 24.';
  const tokens: string[] = [];
  for (const word of words) {
    if (word === '?' || word.length === 2) tokens.push(word === '?' ? '??' : word);
    else if (word.length % 2 !== 0) return `"${word}" isn't whole bytes.`;
    else for (let i = 0; i < word.length; i += 2) tokens.push(word.slice(i, i + 2));
  }
  if (tokens.length > MAX_PATTERN) return `Patterns are at most ${MAX_PATTERN} bytes.`;
  if (tokens.some((t) => !/^[0-9a-fA-F?]{2}$/.test(t))) return 'Use hex digits, or ? for any nibble.';
  if (tokens.every((t) => t === '??')) return 'The pattern needs at least one known byte.';
  return null;
}

/** Splits an instruction query: "/regex/", or a mnemonic followed by an operand pattern. */
export function instructionQuery(query: string): Record<string, string> {
  const q = query.trim();
  if (q.length > 2 && q.startsWith('/') && q.endsWith('/')) return { regex: q.slice(1, -1) };
  const space = q.search(/\s/);
  if (space < 0) return { mnemonic: q };
  const operands = q.slice(space).trim();
  return { mnemonic: q.slice(0, space), ...(operands ? { operands } : {}) };
}

export function searchRequest(mode: SearchMode, query: string, options: SearchOptions = {}): SearchRequest {
  const q = query.trim();
  if (!q) return { error: 'Type something to search for.' };
  if (mode === 'bytes') {
    const error = bytePatternError(q);
    return error ? { error } : { method: 'search.bytes', params: { pattern: q } };
  }
  if (mode === 'instructions') return { method: 'search.instructions', params: instructionQuery(q) };
  const params: Record<string, unknown> = { query: q, in: mode, caseSensitive: !!options.caseSensitive };
  if (mode === 'memory' && options.utf16) params.encoding = 'utf16le';
  return { method: 'search.text', params };
}

export interface SearchRun {
  hits: SearchHit[];
  /** True when the whole program was searched (not stopped or capped). */
  complete: boolean;
}

/**
 * Fetches pages until the engine reports no more, the caller stops it, or `maxHits` is reached.
 * Each engine call is time-bounded, so stopping takes effect within one page.
 */
export async function runSearch(
  fetchPage: (cursor?: string) => Promise<SearchPage>,
  onProgress: (hits: SearchHit[]) => void,
  stopped: () => boolean,
  maxHits = 5000,
): Promise<SearchRun> {
  const hits: SearchHit[] = [];
  let cursor: string | undefined;
  for (;;) {
    if (stopped()) return { hits, complete: false };
    const page = await fetchPage(cursor);
    if (stopped()) return { hits, complete: false };
    hits.push(...page.items);
    onProgress([...hits]);
    if (!page.nextCursor) return { hits, complete: true };
    if (hits.length >= maxHits) return { hits, complete: false };
    cursor = page.nextCursor;
  }
}
