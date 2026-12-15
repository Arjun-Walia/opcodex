// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { cleanup, render, screen } from '@testing-library/react';
import { afterEach, describe, expect, it, vi } from 'vitest';
import { PrefsProvider } from '../state/prefs';
import { Settings } from './Settings';

vi.mock('../engine/client', () => {
  class EngineError extends Error {
    constructor(
      readonly code: string,
      message: string,
    ) {
      super(message);
    }
  }
  const results: Record<string, unknown> = {
    'engine.info': { product: 'Opcodex', edition: 'community', engineVersion: '12.1.4', apiVersion: '1.0' },
    '__desktop.defaultProjectsDir': 'C:/projects',
    'plugin.themes': [],
  };
  return {
    EngineError,
    isDesktopApp: () => false,
    pickPath: async () => null,
    call: async (method: string) => {
      if (method in results) return results[method];
      throw new EngineError('NOT_FOUND', `no ${method}`);
    },
  };
});

const extensionState = vi.hoisted(() => ({ double: false }));

vi.mock('@opcodex/extensions', async (importOriginal) => {
  const real = await importOriginal<typeof import('@opcodex/extensions')>();
  const double = {
    edition: { id: 'test', name: 'Opcodex Test' },
    settingsSections: [{ id: 'extra', title: 'Extra things', render: () => <p>Extra section body</p> }],
  };
  return {
    get extensions() {
      return extensionState.double ? double : real.extensions;
    },
  };
});

function renderSettings() {
  render(
    <PrefsProvider>
      <Settings onOpenAgents={() => undefined} />
    </PrefsProvider>,
  );
}

afterEach(() => {
  cleanup();
  extensionState.double = false;
});

describe('Settings and edition extensions', () => {
  it('shows only the built-in sections and the Community About by default', () => {
    renderSettings();
    expect(screen.getByRole('heading', { name: 'Opcodex Community' })).toBeTruthy();
    expect(screen.queryByText('Extra things')).toBeNull();
    expect(document.querySelectorAll('[data-extension-section]').length).toBe(0);
  });

  it('renders each extension section after the built-in ones and names the edition', () => {
    extensionState.double = true;
    renderSettings();
    const heading = screen.getByRole('heading', { name: 'Extra things' });
    expect(screen.getByText('Extra section body')).toBeTruthy();
    expect(screen.getByRole('heading', { name: 'Opcodex Test' })).toBeTruthy();
    const engine = screen.getByRole('heading', { name: 'Engine and files' });
    expect(engine.compareDocumentPosition(heading) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });
});
