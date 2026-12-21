"""AIBBQ Life probe protocol. See PROTOCOL.md. Decoding only: nothing here writes."""

from dataclasses import dataclass

SERVICE = "b114"
WRITE_CHAR = "f3f1"
NOTIFY_CHAR = "f3f2"
NAMES = {
    "aiprober", "AIBBQ", "AIBBQLife", "AIBBQLife2", "AIBBQLife4", "AIBBQLife-A7",
    "A1", "A5", "A7", "A8", "Q1", "Q2",
}


@dataclass(frozen=True)
class Reading:
    kind: str
    probe_id: str | None = None
    index: int | None = None
    temp_c: float | None = None
    ambient_c: float | None = None
    battery_pct: int | None = None
    status: int | None = None
    target: int | None = None
    unit: str | None = None


def decode(data: bytes) -> Reading | None:
    """Decode one F3F2 notification, or return None if it is not a known frame."""
    if len(data) < 10 or data[0] != 0xFF or data[-1] != 0xFD:
        return None
    kind = data[1]
    probe_id = ":".join(f"{b:02X}" for b in data[2:8])
    body = data[8:-1]
    if kind == 0x01:
        return Reading("box_battery", battery_pct=body[0])
    if kind == 0x02:
        return Reading("connection", probe_id, status=body[0])
    if kind == 0x10:
        return Reading("temperature", probe_id, temp_c=float(body[0]))
    if kind == 0x11:
        return Reading("battery", probe_id, battery_pct=body[0])
    if kind == 0x20 and len(body) >= 2:
        return Reading("connection", probe_id, index=body[0], status=body[1])
    if kind == 0x21 and len(body) >= 2 and body[0] == 0:
        return Reading("box_battery", index=0, battery_pct=body[1])
    if kind == 0x21 and len(body) >= 6:
        return Reading(
            "group",
            probe_id,
            index=body[0],
            battery_pct=body[1],
            temp_c=int.from_bytes(body[2:4], "big") / 100,
            ambient_c=float(int.from_bytes(body[4:6], "big")),
        )
    if kind == 0xD2 and len(body) >= 2:
        return Reading("target_set", probe_id, target=body[0], unit="C" if body[1] in (1, 3) else "F")
    if kind == 0xD4:
        return Reading("display_unit", probe_id, unit="C" if body[0] == 1 else "F")
    return None


def matches(uuid: str, short: str) -> bool:
    """The app matches UUIDs by substring, so do the same."""
    return short in uuid.lower()
