#!/usr/bin/env python3
"""Generate THIRD_PARTY_LICENSES.md for the Opcodex desktop app and CLI from their lockfiles.

Covers the desktop's npm production dependencies (bundled into the app by Vite), and every
crate locked by the desktop shell (opcodex/desktop/src-tauri/Cargo.lock) and the CLI
(opcodex/cli/Cargo.lock). Licence texts come from the installed packages: node_modules for npm
(run `npm ci` in opcodex/desktop first) and the Cargo registry sources for crates (fetched by
`cargo metadata` when missing).

    python opcodex/generate_third_party_licenses.py           # write the file
    python opcodex/generate_third_party_licenses.py --check   # fail if it is out of date
"""
# Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
from __future__ import annotations

import argparse
import hashlib
import json
import re
import subprocess
import sys
import tomllib
from dataclasses import dataclass
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
OUTPUT = ROOT / 'opcodex/THIRD_PARTY_LICENSES.md'
CARGO_PROJECTS = {
    'opcodex/desktop/src-tauri': 'desktop',
    'opcodex/cli': 'cli',
}
NPM_PROJECT = 'opcodex/desktop'
LICENCE_FILE = re.compile(r'^(licen[cs]e|copying|notice|unlicense|copyright)([-._].*)?$', re.IGNORECASE)
FENCE = '~~~~~~~~'

PERMISSIVE = {
    '0bsd', 'apache-2.0', 'apache-2.0 with llvm-exception', 'bsd-1-clause', 'bsd-2-clause',
    'bsd-3-clause', 'bsl-1.0', 'cc0-1.0', 'cdla-permissive-2.0', 'isc', 'mit', 'mit-0',
    'ofl-1.1', 'unicode-3.0', 'unicode-dfs-2016', 'unlicense', 'zlib', 'wtfpl',
}
WEAK_COPYLEFT = re.compile(r'^(lgpl|mpl|epl|cddl)-', re.IGNORECASE)
STRONG_COPYLEFT = re.compile(r'^(gpl|agpl|sspl|eupl|osl)-', re.IGNORECASE)
VERDICTS = ('permissive', 'weak copyleft (review)', 'unknown (review)', 'incompatible (GPL family)')


@dataclass(frozen=True)
class Package:
    ecosystem: str
    name: str
    version: str
    licence: str
    used_by: tuple[str, ...]
    texts: tuple[tuple[str, str], ...]


def cargo_lock_packages(lock: Path) -> set[tuple[str, str]]:
    """Every registry crate a Cargo.lock pins, as (name, version); local packages are left out."""
    data = tomllib.loads(lock.read_text(encoding='utf-8'))
    return {(p['name'], p['version']) for p in data.get('package', []) if p.get('source')}


def npm_production_packages(lock: Path) -> dict[tuple[str, str], dict]:
    """Every npm package a package-lock.json installs for production, keyed by (name, version)."""
    data = json.loads(lock.read_text(encoding='utf-8'))
    out = {}
    for path, entry in data.get('packages', {}).items():
        if not path or entry.get('dev') or entry.get('devOptional') or entry.get('link'):
            continue
        name = entry.get('name') or path.rsplit('node_modules/', 1)[-1]
        out[(name, entry['version'])] = {**entry, 'path': path}
    return out


def verdict(expression: str) -> int:
    """Ranks an SPDX expression by the index of its verdict in VERDICTS (best alternative wins)."""
    text = expression.strip()
    if not text:
        return 2
    tokens = re.findall(r'\(|\)|[^\s()]+(?:\s+WITH\s+[^\s()]+)?', text.replace('/', ' OR '))
    rank, _ = _expression(tokens, 0)
    return rank


def _expression(tokens: list[str], i: int) -> tuple[int, int]:
    alternatives: list[int] = []
    required: list[int] = []
    while i < len(tokens):
        token = tokens[i]
        if token == ')':
            return _combine(alternatives, required), i + 1
        if token.upper() == 'OR':
            alternatives.append(max(required, default=2))
            required = []
            i += 1
            continue
        if token.upper() == 'AND':
            i += 1
            continue
        if token == '(':
            rank, i = _expression(tokens, i + 1)
        else:
            rank, i = _term(token), i + 1
        required.append(rank)
    return _combine(alternatives, required), i


def _combine(alternatives: list[int], required: list[int]) -> int:
    return min(alternatives + [max(required, default=2)])


def _term(term: str) -> int:
    name = ' '.join(term.split()).lower()
    if name in PERMISSIVE:
        return 0
    if WEAK_COPYLEFT.match(name):
        return 1
    if STRONG_COPYLEFT.match(name):
        return 3
    return 2


def licence_texts(directory: Path, extra: str | None = None) -> tuple[tuple[str, str], ...]:
    """Licence and notice files at the top of a package (plus its declared licence file)."""
    files = [p for p in sorted(directory.iterdir()) if p.is_file() and LICENCE_FILE.match(p.name)]
    if extra:
        declared = (directory / extra).resolve()
        if declared.is_file() and declared not in [f.resolve() for f in files]:
            files.append(declared)
    out = []
    for file in files:
        text = file.read_text(encoding='utf-8', errors='replace').replace('\r\n', '\n')
        text = '\n'.join(line.rstrip() for line in text.split('\n')).strip('\n')
        out.append((file.name, text))
    return tuple(out)


def cargo_packages(root: Path) -> list[Package]:
    found: dict[tuple[str, str], Package] = {}
    for project, label in CARGO_PROJECTS.items():
        manifest = root / project / 'Cargo.toml'
        result = subprocess.run(['cargo', 'metadata', '--format-version', '1', '--locked',
                                 '--manifest-path', str(manifest)],
                                capture_output=True, text=True, encoding='utf-8')
        if result.returncode != 0:
            raise RuntimeError(f'cargo metadata failed for {project}: {result.stderr.strip()}')
        for meta in json.loads(result.stdout)['packages']:
            if not meta.get('source'):
                continue
            key = (meta['name'], meta['version'])
            previous = found.get(key)
            used_by = tuple(sorted(set(previous.used_by if previous else ()) | {label}))
            texts = previous.texts if previous else licence_texts(
                Path(meta['manifest_path']).parent, meta.get('license_file'))
            found[key] = Package('crate', meta['name'], meta['version'],
                                 meta.get('license') or '', used_by, texts)
    return list(found.values())


def npm_packages(root: Path) -> list[Package]:
    project = root / NPM_PROJECT
    out = []
    for (name, version), entry in npm_production_packages(project / 'package-lock.json').items():
        directory = project / entry['path']
        manifest = directory / 'package.json'
        if not manifest.is_file():
            raise RuntimeError(f'{name} {version} is not installed. Run `npm ci` in {NPM_PROJECT}.')
        installed = json.loads(manifest.read_text(encoding='utf-8'))
        if installed.get('version') != version:
            raise RuntimeError(f'{name} is installed at {installed.get("version")}, locked at {version}.')
        licence = entry.get('license') or installed.get('license') or ''
        out.append(Package('npm', name, version, licence, ('desktop',), licence_texts(directory)))
    return out


def render(packages: list[Package], standard_mit: str) -> str:
    packages = sorted(packages, key=lambda p: (p.ecosystem, p.name.lower(), p.version))
    lines = [
        '<!-- Generated by opcodex/generate_third_party_licenses.py. Do not edit by hand. -->',
        '',
        '# Third-party licences: Opcodex desktop app and command line',
        '',
        'The Opcodex desktop app (`Opcodex.exe`) and command line (`opcodex`) include the open-source',
        'packages below. The engine and its Java libraries are covered by `LICENSE`, `NOTICE`,',
        '`THIRD_PARTY_NOTICES.md` and the `licenses/` folder shipped with this distribution.',
        '"Used by" names the program that includes each package: desktop or cli.',
        '',
        '| Ecosystem | Package | Version | Licence | Used by | Verdict |',
        '| --- | --- | --- | --- | --- | --- |',
    ]
    for p in packages:
        lines.append(f'| {p.ecosystem} | {p.name} | {p.version} | {p.licence or "not declared"} | '
                     f'{", ".join(p.used_by)} | {VERDICTS[verdict(p.licence)]} |')
    lines += _review_section(packages) + _text_sections(packages, standard_mit)
    return '\n'.join(lines).rstrip('\n') + '\n'


def _review_section(packages: list[Package]) -> list[str]:
    flagged = [p for p in packages if verdict(p.licence) > 0]
    lines = ['', '## Licences that need review', '']
    if not flagged:
        return lines + ['None: every package is under a permissive licence.']
    for p in flagged:
        lines.append(f'- {p.ecosystem} {p.name} {p.version}: {p.licence or "not declared"} '
                     f'({VERDICTS[verdict(p.licence)]}). Included unmodified; source: {_source_url(p)}')
    return lines + ['', 'Weak-copyleft packages (such as MPL-2.0) are included unmodified. Their source',
                    'code is available at the addresses above, and their licence text is in the',
                    'licence texts below.']


def _source_url(p: Package) -> str:
    if p.ecosystem == 'crate':
        return f'https://crates.io/crates/{p.name}/{p.version}'
    return f'https://www.npmjs.com/package/{p.name}/v/{p.version}'


def _text_sections(packages: list[Package], standard_mit: str) -> list[str]:
    groups: dict[str, tuple[str, list[str]]] = {}
    bare: list[str] = []
    for p in packages:
        label = f'{p.name} {p.version}'
        if not p.texts:
            bare.append(f'{label} ({p.licence or "not declared"})')
        for file_name, text in p.texts:
            key = hashlib.sha256(text.encode('utf-8')).hexdigest()
            groups.setdefault(key, (text, []))[1].append(f'{label} ({file_name})')
    lines = ['', '## Licence texts', '']
    ordered = sorted(groups.values(), key=lambda group: group[1][0].lower())
    for number, (text, users) in enumerate(ordered, 1):
        lines += [f'### Text {number}', '', 'Used by: ' + ', '.join(users) + '.', '', FENCE, text, FENCE, '']
    lines += ['## Packages that ship no licence file', '',
              'These packages declare the licence shown but include no licence text. The Apache-2.0',
              'text is in this distribution\'s `LICENSE`; the standard MIT text follows.', '']
    lines += [f'- {label}' for label in bare] or ['- None.']
    return lines + ['', '### Standard MIT licence text', '', FENCE, standard_mit.strip('\n'), FENCE]


STANDARD_MIT = """Permission is hereby granted, free of charge, to any person obtaining a copy of this
software and associated documentation files (the "Software"), to deal in the Software without
restriction, including without limitation the rights to use, copy, modify, merge, publish,
distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the
Software is furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all copies or
substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT
NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND
NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES
OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE."""


def generate(root: Path = ROOT) -> str:
    return render(cargo_packages(root) + npm_packages(root), STANDARD_MIT)


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument('--check', action='store_true', help='Fail if the committed file is out of date.')
    args = parser.parse_args()
    text = generate()
    if args.check:
        current = OUTPUT.read_text(encoding='utf-8') if OUTPUT.is_file() else ''
        if current != text:
            print(f'{OUTPUT.relative_to(ROOT)} is out of date. Run {Path(__file__).name}.', file=sys.stderr)
            return 1
        return 0
    OUTPUT.write_text(text, encoding='utf-8', newline='\n')
    print(OUTPUT)
    return 0


if __name__ == '__main__':
    sys.exit(main())
