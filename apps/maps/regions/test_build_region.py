import tempfile
import unittest
from pathlib import Path
from unittest.mock import patch

import build_region


def failing(times: int, calls: list[str]):
    def save(url: str, target: Path) -> None:
        calls.append(url)
        if len(calls) <= times:
            raise OSError("Network is unreachable")
        target.write_text("data")

    return save


class FetchTest(unittest.TestCase):
    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.target = Path(folder.name) / "a.pbf"

    def test_a_short_network_failure_is_survived(self) -> None:
        calls: list[str] = []
        with patch.object(build_region, "save", failing(2, calls)):
            found = build_region.fetch("https://example.org/a.pbf", self.target, (0, 0, 0))
        self.assertEqual(("data", 3), (found.read_text(), len(calls)))

    def test_a_lasting_failure_is_reported(self) -> None:
        with patch.object(build_region, "save", failing(9, [])), self.assertRaises(OSError):
            build_region.fetch("https://example.org/a.pbf", self.target, (0, 0))
        self.assertFalse(self.target.exists())


if __name__ == "__main__":
    unittest.main()
