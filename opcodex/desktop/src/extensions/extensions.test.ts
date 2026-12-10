// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { describe, expect, it } from 'vitest';
import { extensions } from '@opcodex/extensions';

describe('built-in extensions', () => {
  it('is the Community edition with nothing extra', () => {
    expect(extensions.edition).toEqual({ id: 'community', name: 'Opcodex' });
    expect(extensions.settingsSections).toEqual([]);
  });
});
