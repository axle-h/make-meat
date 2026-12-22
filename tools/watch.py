# /// script
# requires-python = ">=3.10"
# dependencies = ["bleak>=1.0"]
# ///
"""Log F3F2 notifications and re-read every readable vendor characteristic. Never writes.

uv run tools/watch.py ADDRESS SECONDS OUT.jsonl    (OUT is overwritten)
"""
import asyncio, json, sys, time
from bleak import BleakClient
addr, secs, out = sys.argv[1], float(sys.argv[2]), open(sys.argv[3], "w")
def rec(src, uuid, data):
    out.write(json.dumps({"t": time.time(), "src": src, "uuid": uuid, "hex": bytes(data).hex()}) + "\n"); out.flush()
    if src == "notify": print(time.strftime("%H:%M:%S"), bytes(data).hex(), flush=True)
async def main():
    async with BleakClient(addr) as c:
        chars = [x for s in c.services if s.uuid.startswith(("3345", "43f4")) for x in s.characteristics]
        for x in chars:
            if "notify" in x.properties:
                await c.start_notify(x, lambda ch, d: rec("notify", ch.uuid, d))
        print("connected", flush=True)
        last, end = {}, time.monotonic() + secs
        while c.is_connected and time.monotonic() < end:
            for x in chars:
                if "read" in x.properties:
                    v = bytes(await c.read_gatt_char(x))
                    rec("read", x.uuid, v)
                    if last.get(x.uuid) != v:
                        print(time.strftime("%H:%M:%S"), "READ", x.uuid[:8], v.hex(), flush=True)
                    last[x.uuid] = v
            await asyncio.sleep(3)
        print("done, connected =", c.is_connected)
asyncio.run(main())
