"""Frames here are built from the decompiled app, not captured from a probe."""

import unittest

from aibbq import decode

ID = "a1 b2 c3 d4 e5 f6"
MAC = "A1:B2:C3:D4:E5:F6"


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


if __name__ == "__main__":
    unittest.main()
