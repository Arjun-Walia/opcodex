// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
// Pure helpers for the Findings view: filtering, counting, navigation and export names.
import type { ScanFinding, Severity } from '../engine/types';

export type SeverityFilter = Severity | 'all';

export const SEVERITIES: Severity[] = ['high', 'medium', 'low'];

/** Findings of one severity (or all) whose rule, function, message or address contains the text. */
export function filterFindings(findings: readonly ScanFinding[], severity: SeverityFilter, text: string): ScanFinding[] {
  const needle = text.trim().toLowerCase();
  return findings.filter((f) => {
    if (severity !== 'all' && f.severity !== severity) return false;
    if (!needle) return true;
    return [f.ruleId, f.function ?? '', f.message, f.address].some((v) => v.toLowerCase().includes(needle));
  });
}

export function countBySeverity(findings: readonly ScanFinding[]): Record<Severity, number> {
  const out: Record<Severity, number> = { high: 0, medium: 0, low: 0 };
  for (const f of findings) out[f.severity] += 1;
  return out;
}

/** Where clicking a finding goes: its function's code, or the bytes of a data finding. */
export function findingTarget(finding: ScanFinding): { entry: string; tab: 'decompile' | 'hex' } {
  return finding.functionEntry
    ? { entry: finding.functionEntry, tab: 'decompile' }
    : { entry: finding.address, tab: 'hex' };
}

/** A file name for an export: the program name with only safe characters. */
export function exportName(programName: string, kind: 'sarif' | 'html' | 'md'): string {
  const base = programName.replace(/[^A-Za-z0-9._-]+/g, '_').replace(/^\.+/, '') || 'program';
  return kind === 'sarif' ? `${base}.sarif` : `${base}-report.${kind}`;
}

/** Saves text as a file through the webview's download, as the theme export does. */
export function downloadText(fileName: string, content: string, type: string): void {
  const blob = new Blob([content], { type });
  const link = document.createElement('a');
  link.href = URL.createObjectURL(blob);
  link.download = fileName;
  link.click();
  URL.revokeObjectURL(link.href);
}
