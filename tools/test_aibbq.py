"""DecodeTest frames are built from the decompiled app. CaptureTest replays real captures."""

import json
import unittest
from pathlib import Path

from aibbq import decode

ID = "a1 b2 c3 d4 e5 f6"
MAC = "A1:B2:C3:D4:E5:F6"
CAPTURES = Path(__file__).parent / "captures"


def frame(kind, body):
    return bytes.fromhex(f"ff {kind} {ID} {body} fd")


class DecodeTest(unittest.TestCase):
    def test_temperature(self):
        r = decode(frame("10", "46"))
        self.assertEqual((r.kind, r.probe_id, r.temp_c), ("temperature", MAC, 70.0))

    def test_battery(self):
        self.assertEqual(decode(frame("11", "5a")).battery_pct, 90)

    def test_group(self):
        r = decode(frame("21", "01 5a 1b 6c 00 b4"))
        self.assertEqual((r.index, r.battery_pct, r.temp_c, r.ambient_c), (1, 90, 70.2, 180.0))

    def test_group_index_zero_is_the_box(self):
        r = decode(frame("21", "00 5a 00 00 00 00"))
        self.assertEqual((r.kind, r.battery_pct, r.temp_c), ("box_battery", 90, None))

    def test_connection_with_index(self):
        r = decode(frame("20", "02 01"))
        self.assertEqual((r.index, r.status), (2, 1))

    def test_display_unit(self):
        self.assertEqual(decode(frame("d4", "01")).unit, "C")
        self.assertEqual(decode(frame("d4", "02")).unit, "F")

    def test_target_set_on_device(self):
        r = decode(frame("d2", "46 01"))
        self.assertEqual((r.kind, r.target, r.unit), ("target_set", 70, "C"))

    def test_rejects_bad_frames(self):
        good = frame("10", "46")
        for bad in (b"", b"\xff", good[:-1], b"\x00" + good[1:], frame("99", "46"), frame("21", "01 5a")):
            self.assertIsNone(decode(bad), bad.hex())


def replay(name):
    lines = (CAPTURES / name).read_text(encoding="utf-8").splitlines()
    rows = [json.loads(line) for line in lines]
    return [decode(bytes.fromhex(r["hex"])) for r in rows if r.get("src", "notify") == "notify"]


class CaptureTest(unittest.TestCase):
    def test_docked_sends_only_box_battery(self):
        readings = replay("aibbqlife-docked.jsonl")
        self.assertEqual([(r.kind, r.battery_pct) for r in readings], [("box_battery", 80)] * 2)

    def test_undocked(self):
        readings = replay("aibbqlife-undocked.jsonl")
        self.assertEqual(len(readings), 13)
        self.assertNotIn(None, readings)

        def values(kind, field):
            return [getattr(r, field) for r in readings if r.kind == kind]

        self.assertEqual(values("temperature", "temp_c"), [17, 17, 18, 19])
        self.assertEqual(values("battery", "battery_pct"), [100, 100, 90])
        self.assertEqual(values("box_battery", "battery_pct"), [80, 80, 90, 80, 90, 80])
        self.assertEqual(
            {r.probe_id for r in readings if r.kind in ("temperature", "battery")},
            {"02:00:00:00:00:02"},
        )

    def test_hot_water(self):
        readings = replay("aibbqlife-hot-water.jsonl")
        self.assertEqual(len(readings), 96)
        self.assertNotIn(None, readings)
        temps = [r.temp_c for r in readings if r.kind == "temperature"]
        peak = temps.index(max(temps))
        self.assertEqual((temps[0], temps[peak], temps[-1]), (17, 79, 22))
        self.assertEqual(temps[: peak + 1], sorted(temps[: peak + 1]))
        self.assertEqual(temps[peak:], sorted(temps[peak:], reverse=True))


if __name__ == "__main__":
    unittest.main()
