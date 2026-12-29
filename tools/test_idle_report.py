import runpy
import unittest
from pathlib import Path

summarize = runpy.run_path(str(Path(__file__).with_name("idle-report.py")))["summarize"]
SAMPLE = """ticks_per_second=100
uptime_s=100
pid=80 start_ticks=7 cpu_ticks=30
---
uptime_s=110
pid=80 start_ticks=7 cpu_ticks=35
"""


class IdleReportTest(unittest.TestCase):
    def test_core_percentage(self):
        self.assertIn("0.500% of one core", summarize(SAMPLE))

    def test_memory_and_power_states(self):
        full = SAMPLE.replace("---", "mWakefulness=Awake\nTOTAL PSS: 2048\n---")
        report = summarize(full + "mWakefulness=Dozing\nTOTAL PSS: 1536\n")
        self.assertIn("Awake -> Dozing", report)
        self.assertIn("2.00 -> 1.50 MiB", report)

    def test_invalid_comparisons(self):
        for old, new in [("pid=80", "pid=81"), ("start_ticks=7", "start_ticks=9"),
                         ("cpu_ticks=30", "cpu_ticks=50"), ("uptime_s=100", "uptime_s=110"),
                         ("ticks_per_second=100", ""), ("---", "TOTAL PSS: 600")]:
            with self.subTest(old=old):
                with self.assertRaises(ValueError):
                    summarize(SAMPLE.replace(old, new, 1))


if __name__ == "__main__":
    unittest.main()
