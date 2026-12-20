// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Build time only: which module `@opcodex/extensions` resolves to. Another edition builds this
// app with OPCODEX_EXTENSIONS set to the absolute path of its own module.
import { statSync } from 'node:fs';
import { isAbsolute } from 'node:path';

export function extensionsModule(fromEnv: string | undefined, builtIn: string): string {
  const path = fromEnv?.trim();
  if (!path) return builtIn;
  if (!isAbsolute(path)) {
    throw new Error(`OPCODEX_EXTENSIONS must be an absolute path to a module, not "${path}".`);
  }
  let isFile = false;
  try {
    isFile = statSync(path).isFile();
  } catch {
    isFile = false;
  }
  if (!isFile) throw new Error(`OPCODEX_EXTENSIONS is not a file: ${path}`);
  return path;
}
