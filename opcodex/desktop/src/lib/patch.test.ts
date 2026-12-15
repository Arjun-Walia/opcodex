// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { describe, expect, it } from 'vitest';
import { checkHex, patchedFileName, spacedHex } from './patch';

describe('patch bytes', () => {
  it('accepts spaced, prefixed and comma-separated hex', () => {
    expect(checkHex('90 90')).toEqual({ hex: '9090', count: 2 });
    expect(checkHex('0xC3')).toEqual({ hex: 'c3', count: 1 });
    expect(checkHex('b8,07,00')).toEqual({ hex: 'b80700', count: 3 });
  });

  it('explains bad input', () => {
    expect(checkHex('')).toHaveProperty('error');
    expect(checkHex('9g')).toEqual({ error: 'Use hex digits only, e.g. 90 90 or c3.' });
    expect(checkHex('909')).toEqual({ error: 'Each byte needs two hex digits.' });
    expect(checkHex('00'.repeat(4097))).toEqual({ error: 'A patch is at most 4096 bytes.' });
  });

  it('formats and names output', () => {
    expect(spacedHex('b8070000')).toBe('b8 07 00 00');
    expect(patchedFileName('tar.exe')).toBe('tar.patched.exe');
    expect(patchedFileName('firmware')).toBe('firmware.patched');
  });
});
