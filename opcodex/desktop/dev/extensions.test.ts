// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { mkdtempSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, expect, it } from 'vitest';
import { extensionsModule } from './extensions';

const DEFAULT = '/repo/src/extensions/index.ts';

describe('extensionsModule', () => {
  it('uses the built-in module when OPCODEX_EXTENSIONS is not set', () => {
    expect(extensionsModule(undefined, DEFAULT)).toBe(DEFAULT);
    expect(extensionsModule('  ', DEFAULT)).toBe(DEFAULT);
  });

  it('uses the module OPCODEX_EXTENSIONS names', () => {
    const dir = mkdtempSync(join(tmpdir(), 'opx-ext-'));
    const file = join(dir, 'index.ts');
    writeFileSync(file, 'export const extensions = {};');
    expect(extensionsModule(file, DEFAULT)).toBe(file);
  });

  it('refuses a relative path', () => {
    expect(() => extensionsModule('modules/ui/index.ts', DEFAULT)).toThrow(/absolute/);
  });

  it('refuses a path that is not a file', () => {
    const dir = mkdtempSync(join(tmpdir(), 'opx-ext-'));
    expect(() => extensionsModule(join(dir, 'missing.ts'), DEFAULT)).toThrow(/not a file/);
    expect(() => extensionsModule(dir, DEFAULT)).toThrow(/not a file/);
  });
});
