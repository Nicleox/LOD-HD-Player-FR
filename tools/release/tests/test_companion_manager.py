"""Check Companion substitutions against the same Player template used for packaging."""

from pathlib import Path
import sys
from tempfile import TemporaryDirectory
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import build_companion_runtime as companion


class CompanionManagerTest(unittest.TestCase):
    def test_release_template(self):
        pin = 'ab' * 32
        script = companion.manager_script(pin).decode('utf-8')
        self.assertIn(f"$indexPin = '{pin}'", script)
        upgrade = script.index('if ($previousRoot) {')
        question = script.index("$LocalSupport = Read-RequiredPath ")
        self.assertLess(upgrade, question)
        self.assertIn('$LocalSupport = $previousState', script[upgrade:question])
        self.assertNotIn('HD assets must come from', script)
        self.assertNotIn('Assets of other Player versions are not accepted', script)
        self.assertIn("Write-Host 'Setup verification failed. See the diagnostic above.'\n        throw", script)

    def test_template_drift_stops_generation(self):
        name = 'Release-Manager.ps1.in'
        template = (companion.TOOL / name).read_text(encoding='utf-8')
        with TemporaryDirectory() as folder, patch.object(companion, 'TOOL', Path(folder)):
            for change in ('changed', 'duplicated'):
                with self.subTest(change=change):
                    prompt = companion.SUPPORT_PROMPT
                    replacement = prompt.replace('3.0.0', '3.0.1') if change == 'changed' else prompt * 2
                    (Path(folder) / name).write_text(template.replace(prompt, replacement), encoding='utf-8')
                    with self.assertRaisesRegex(ValueError, 'Manager template changed near:'):
                        companion.manager_script('ab' * 32)


if __name__ == '__main__':
    unittest.main()
