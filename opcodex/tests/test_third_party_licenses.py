"""The desktop app and CLI ship a complete, current list of their third-party licences."""
# Copyright 2026 Opcodex contributors. SPDX-License-Identifier: Apache-2.0
import re
import unittest

from opcodex.generate_third_party_licenses import (
    CARGO_PROJECTS, NPM_PROJECT, OUTPUT, ROOT, cargo_lock_packages, npm_production_packages, verdict)

ROW = re.compile(r'^\| (crate|npm) \| (\S+) \| (\S+) \| (.+?) \| (.+?) \| (.+?) \|$', re.MULTILINE)


def listed() -> dict[tuple[str, str, str], tuple[str, str]]:
    text = OUTPUT.read_text(encoding='utf-8')
    return {(m[1], m[2], m[3]): (m[4], m[6]) for m in ROW.finditer(text)}


class ThirdPartyLicenceTests(unittest.TestCase):
    def test_every_locked_crate_is_listed(self):
        rows = listed()
        for project in CARGO_PROJECTS:
            lock = ROOT / project / 'Cargo.lock'
            missing = sorted(f'{n} {v}' for n, v in cargo_lock_packages(lock) if ('crate', n, v) not in rows)
            self.assertEqual([], missing, f'{lock.relative_to(ROOT)}: regenerate {OUTPUT.name}')

    def test_every_npm_production_dependency_is_listed(self):
        rows = listed()
        lock = ROOT / NPM_PROJECT / 'package-lock.json'
        packages = npm_production_packages(lock)
        self.assertIn(('react', '18.3.1'), packages)
        missing = sorted(f'{n} {v}' for n, v in packages if ('npm', n, v) not in rows)
        self.assertEqual([], missing, f'regenerate {OUTPUT.name}')

    def test_development_only_npm_packages_are_left_out(self):
        packages = npm_production_packages(ROOT / NPM_PROJECT / 'package-lock.json')
        self.assertFalse(any(name in ('vite', 'vitest', 'typescript') for name, _ in packages))

    def test_no_dependency_is_under_an_incompatible_licence(self):
        flagged = sorted(f'{key[1]} {key[2]}: {licence}' for key, (licence, verdict_text) in listed().items()
                         if verdict_text.startswith('incompatible'))
        self.assertEqual([], flagged)

    def test_licence_texts_are_included(self):
        text = OUTPUT.read_text(encoding='utf-8')
        self.assertIn('Permission is hereby granted, free of charge', text)
        self.assertIn('Apache License', text)

    def test_spdx_expressions_take_the_best_alternative(self):
        self.assertEqual(0, verdict('MIT OR Apache-2.0'))
        self.assertEqual(0, verdict('MIT/Apache-2.0'))
        self.assertEqual(0, verdict('MIT OR Apache-2.0 OR LGPL-2.1-or-later'))
        self.assertEqual(0, verdict('(MIT OR Apache-2.0) AND Unicode-3.0'))
        self.assertEqual(0, verdict('Apache-2.0 WITH LLVM-exception'))
        self.assertEqual(1, verdict('MPL-2.0'))
        self.assertEqual(2, verdict(''))
        self.assertEqual(2, verdict('Custom-Licence'))
        self.assertEqual(3, verdict('GPL-3.0-only'))
        self.assertEqual(3, verdict('MIT AND AGPL-3.0'))


if __name__ == '__main__':
    unittest.main()
