# /// script
# requires-python = ">=3.10"
# dependencies = ["bleak>=1.0"]
# ///
"""Explore a BLE meat probe. Only reads and subscribes; never writes commands.

uv run tools/probe.py live
uv run tools/probe.py scan [--seconds 15]
uv run tools/probe.py dump ADDRESS
uv run tools/probe.py log ADDRESS [--seconds 60] [--out capture.jsonl]
"""

import argparse
import asyncio
import json
import sys
import time

from bleak import BleakClient, BleakScanner
from bleak.exc import BleakError

import aibbq


async def scan(args):
    found = await BleakScanner.discover(timeout=args.seconds, return_adv=True)
    for device, adv in sorted(found.values(), key=lambda r: -r[1].rssi):
        print(f"{device.address}  {adv.rssi:4} dBm  {adv.local_name or device.name or '(no name)'}")
        for uuid in adv.service_uuids:
            print(f"    service       {uuid}")
        for company, data in adv.manufacturer_data.items():
            print(f"    manufacturer  0x{company:04x}: {data.hex(' ')}")
        for uuid, data in adv.service_data.items():
            print(f"    service data  {uuid}: {data.hex(' ')}")
    print(f"\n{len(found)} device(s)")


async def dump(args):
    async with BleakClient(args.address) as client:
        for service in client.services:
            print(f"\n{service.uuid}  {service.description}")
            for char in service.characteristics:
                print(f"  {char.uuid}  [{', '.join(char.properties)}]  {char.description}")
                if "read" in char.properties:
                    try:
                        value = bytes(await client.read_gatt_char(char))
                        print(f"      {value.hex(' ')}  {value!r}")
                    except BleakError as error:
                        print(f"      read failed: {error}")


async def log(args):
    out = open(args.out, "a", encoding="utf-8") if args.out else None
    count = 0

    def on_data(char, data):
        nonlocal count
        count += 1
        now = time.time()
        clock = time.strftime("%H:%M:%S", time.localtime(now))
        print(f"{clock}  {char.uuid}  {data.hex(' ')}", flush=True)
        if out:
            out.write(json.dumps({"t": now, "uuid": char.uuid, "hex": data.hex()}) + "\n")
            out.flush()

    try:
        async with BleakClient(args.address) as client:
            for service in client.services:
                for char in service.characteristics:
                    if {"notify", "indicate"} & set(char.properties):
                        try:
                            await client.start_notify(char, on_data)
                            print(f"subscribed {char.uuid}")
                        except BleakError as error:
                            print(f"could not subscribe {char.uuid}: {error}")
            deadline = time.monotonic() + args.seconds
            while client.is_connected and time.monotonic() < deadline:
                await asyncio.sleep(0.5)
            if not client.is_connected:
                print("probe disconnected")
    finally:
        if out:
            out.close()
    print(f"{count} notification(s)")


async def live(args):
    if args.address:
        target = args.address
    else:
        print("looking for a probe...")
        target = await BleakScanner.find_device_by_filter(
            lambda device, adv: (adv.local_name or device.name) in aibbq.NAMES, timeout=args.seconds
        )
        if target is None:
            sys.exit("no probe found; is it out of the charger and disconnected from the phone?")
        print(f"found {target.name} {target.address}")

    def on_data(_, data):
        reading = aibbq.decode(bytes(data))
        if reading is None:
            text = "unknown frame"
        else:
            text = "  ".join(f"{k}={v}" for k, v in vars(reading).items() if v is not None)
        print(f"{time.strftime('%H:%M:%S')}  {text}  [{data.hex(' ')}]", flush=True)

    async with BleakClient(target) as client:
        chars = [
            char
            for service in client.services
            if aibbq.matches(service.uuid, aibbq.SERVICE)
            for char in service.characteristics
            if aibbq.matches(char.uuid, aibbq.NOTIFY_CHAR)
        ]
        if not chars:
            sys.exit("connected, but this device has no B114/F3F2; run the dump command")
        await client.start_notify(chars[0], on_data)
        print("connected; Ctrl+C to stop")
        while client.is_connected:
            await asyncio.sleep(0.5)
    print("probe disconnected")


def main():
    parser = argparse.ArgumentParser(description="Explore a BLE meat probe")
    commands = parser.add_subparsers(dest="command", required=True)
    p = commands.add_parser("scan")
    p.add_argument("--seconds", type=float, default=15)
    p.set_defaults(run=scan)
    p = commands.add_parser("live")
    p.add_argument("address", nargs="?")
    p.add_argument("--seconds", type=float, default=30, help="how long to look for a probe")
    p.set_defaults(run=live)
    p = commands.add_parser("dump")
    p.add_argument("address")
    p.set_defaults(run=dump)
    p = commands.add_parser("log")
    p.add_argument("address")
    p.add_argument("--seconds", type=float, default=60)
    p.add_argument("--out")
    p.set_defaults(run=log)
    args = parser.parse_args()
    try:
        asyncio.run(args.run(args))
    except (BleakError, TimeoutError) as error:
        sys.exit(f"Bluetooth error: {error or 'timed out'}")
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()
