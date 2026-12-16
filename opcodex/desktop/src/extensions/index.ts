// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// The edition slot. The app imports this module as `@opcodex/extensions`; another edition builds
// the app with OPCODEX_EXTENSIONS pointing at its own module with the same exports. Community
// ships the edition name and nothing else.
import type { ReactNode } from 'react';

export interface EditionInfo {
  id: string;
  name: string;
}

export interface SettingsSection {
  id: string;
  title: string;
  render: () => ReactNode;
}

export interface Extensions {
  edition: EditionInfo;
  settingsSections: SettingsSection[];
}

export const extensions: Extensions = { edition: { id: 'community', name: 'Opcodex' }, settingsSections: [] };
