// Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import { describe, expect, it } from 'vitest';
import type { ScanFinding } from '../engine/types';
import { countBySeverity, exportName, filterFindings, findingTarget } from './findings';

function finding(over: Partial<ScanFinding> = {}): ScanFinding {
  return {
    ruleId: 'OPX001', severity: 'high', confidence: 'high', function: 'main', functionEntry: '00401000',
    address: '00401010', message: 'strcpy copies a string with no length limit.', evidence: { callee: 'strcpy' },
    ...over,
  };
}

describe('findings', () => {
  const list = [
    finding(),
    finding({ ruleId: 'OPX004', severity: 'medium', address: '00401020' }),
    finding({ ruleId: 'OPX005', severity: 'high', function: undefined, functionEntry: undefined, address: '00402000' }),
    finding({ ruleId: 'OPX006', severity: 'low', address: '00401030', message: 'Uses MD5 constants.' }),
  ];

  it('filters by severity and text, keeping address order', () => {
    expect(filterFindings(list, 'all', '').length).toBe(4);
    expect(filterFindings(list, 'high', '').map((f) => f.ruleId)).toEqual(['OPX001', 'OPX005']);
    expect(filterFindings(list, 'all', 'md5').map((f) => f.ruleId)).toEqual(['OPX006']);
    expect(filterFindings(list, 'all', 'opx004').map((f) => f.ruleId)).toEqual(['OPX004']);
  });

  it('counts each severity', () => {
    expect(countBySeverity(list)).toEqual({ high: 2, medium: 1, low: 1 });
  });

  it('opens code for findings in functions and bytes for data findings', () => {
    expect(findingTarget(list[0])).toEqual({ entry: '00401000', tab: 'decompile' });
    expect(findingTarget(list[2])).toEqual({ entry: '00402000', tab: 'hex' });
  });

  it('makes safe export file names', () => {
    expect(exportName('evil/../x.exe', 'sarif')).toBe('evil_.._x.exe.sarif');
    expect(exportName('', 'html')).toBe('program-report.html');
    expect(exportName('a b.exe', 'html')).toBe('a_b.exe-report.html');
  });
});
