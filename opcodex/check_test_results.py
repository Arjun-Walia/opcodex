#!/usr/bin/env python3
"""Fail release verification when upstream Gradle ignored JUnit failures."""
# Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
from __future__ import annotations

import argparse
from pathlib import Path
import xml.etree.ElementTree as ET


MISSING_TEST_DATA = 'Test data file not found'
MISSING_NATIVE_LIBRARY = 'java.lang.UnsatisfiedLinkError'

# Upstream tests that need what a public CI runner lacks. Each is waived only when it fails for
# exactly that reason; any other failure in these classes still blocks the release.
WAIVERS = (
    # Z3's native library is not installed on hosted runners.
    ('ghidra.pcode.emu.symz3.', 'native'),
    # These open binaries from Ghidra's private test-data repository.
    ('ghidra.features.codecompare.decompile.DualDecompilerActionTest', 'data'),
    ('ghidra.feature.vt.api.BSimSelfSimilarCorrelatorTest', 'data'),
)


def _problem(case: ET.Element) -> ET.Element:
    found = case.find('failure')
    return found if found is not None else case.find('error')


def _z3_missing(problem: ET.Element, z3_load_failed: bool) -> bool:
    # The first test sees the failed native load. Later ones in the same JVM see the classes whose
    # setup loaded Z3 left uninitialised; waive those only when this run shows that failed load.
    if problem.get('type') == MISSING_NATIVE_LIBRARY:
        return True
    return (z3_load_failed and problem.get('type') == 'java.lang.NoClassDefFoundError'
            and 'Could not initialize class' in problem.get('message', ''))


def _waiver(classname: str, case: ET.Element, suite_output: str, z3_load_failed: bool) -> str | None:
    problem = _problem(case)
    for prefix, kind in WAIVERS:
        if not classname.startswith(prefix):
            continue
        if kind == 'native' and _z3_missing(problem, z3_load_failed):
            return 'Z3 native library not installed'
        if kind == 'data' and MISSING_TEST_DATA in suite_output:
            return 'private upstream test data not available'
    return None


def _classify(failed_cases: list, summary: dict) -> None:
    z3_load_failed = any(case.get('classname', '').startswith('ghidra.pcode.emu.symz3.')
                         and _problem(case).get('type') == MISSING_NATIVE_LIBRARY
                         for _, case, _ in failed_cases)
    for report, case, output in failed_cases:
        name = f"{case.get('classname', report.stem)}.{case.get('name', '?')}"
        reason = _waiver(case.get('classname', ''), case, output, z3_load_failed)
        if reason:
            summary['waived'].append(f'{name} ({reason})')
        else:
            summary['failures'].append(name)


def inspect_results(root: Path) -> dict:
    reports = sorted(root.glob('Ghidra/**/build/test-results/test/TEST-*.xml'))
    if not reports:
        raise ValueError('No upstream JUnit reports found')
    summary = {'reports': len(reports), 'tests': 0, 'skipped': 0, 'failures': [], 'waived': []}
    failed_cases = []
    for report in reports:
        suite = ET.parse(report).getroot()
        cases = list(suite.iter('testcase'))
        summary['tests'] += len(cases)
        summary['skipped'] += sum(case.find('skipped') is not None for case in cases)
        failed = [case for case in cases
                  if case.find('failure') is not None or case.find('error') is not None]
        output = ''.join(node.text or '' for node in suite.iter('system-out'))
        failed_cases.extend((report, case, output) for case in failed)
        declared = sum(int(node.get(key, '0')) for node in suite.iter('testsuite')
                       for key in ('failures', 'errors'))
        if declared and not failed:
            summary['failures'].append(f'{report}: {declared} declared failures/errors')
    _classify(failed_cases, summary)
    if not summary['tests']:
        raise ValueError('Upstream reports contain no test cases')
    if summary['tests'] == summary['skipped']:
        raise ValueError('Upstream reports contain no executed test cases')
    return summary


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--root', type=Path, default=Path('.'))
    args = parser.parse_args()
    try:
        result = inspect_results(args.root)
    except (ValueError, OSError, ET.ParseError) as error:
        print(f'Upstream test verification failed: {error}')
        return 1
    print(f"Upstream JUnit: {result['tests']} tests in {result['reports']} reports; "
          f"{result['skipped']} skipped; {len(result['failures'])} failures/errors; "
          f"{len(result['waived'])} waived for a missing CI resource")
    for waived in result['waived']:
        print('WAIVED:', waived)
    for failure in result['failures']:
        print('FAILED:', failure)
    return 1 if result['failures'] else 0


if __name__ == '__main__':
    raise SystemExit(main())
