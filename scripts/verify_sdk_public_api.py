#!/usr/bin/env python3
"""Verify that generated SDK ABI files respect module ownership and the public inventory."""
from __future__ import annotations

import argparse
import re
from pathlib import Path

TYPE_RE = re.compile(r"^public .*? class (com/[A-Za-z0-9_/$]+)(?:\\s|:)", re.MULTILINE)


def public_types(api_text: str) -> list[str]:
    return TYPE_RE.findall(api_text)


def verify_api_text(core_text: str, shizuku_text: str, inventory_text: str) -> list[str]:
    errors: list[str] = []
    core_types = public_types(core_text)
    shizuku_types = public_types(shizuku_text)

    if not core_types:
        errors.append("Core ABI contains no public SDK types.")
    if not shizuku_types:
        errors.append("Optional Shizuku ABI contains no public types.")

    core_prefix = "com/mojtaba/simcallrecorder/sdk/"
    shizuku_prefix = "com/mojtaba/simcallrecorder/sdk/shizuku/"
    for name in core_types:
        if not name.startswith(core_prefix) or name.startswith(shizuku_prefix):
            errors.append(f"Core ABI exports a type outside its owner package: {name}")
    for name in shizuku_types:
        if not name.startswith(shizuku_prefix):
            errors.append(f"Optional Shizuku ABI exports a type outside its owner package: {name}")

    forbidden_core = (
        "com/mojtaba/simcallrecorder/domain/model/",
        "com/mojtaba/simcallrecorder/sdk/shizuku/",
        "CallRecordFilter",
        "CallStateEvent",
        "SimSlot",
        "AudioRoute",
        "phoneNumber",
        "simSlotIndex",
        "subscriptionId",
        "iccid",
        "absolutePath",
        "filePath",
        "ShizukuProviderControl",
    )
    for token in forbidden_core:
        if token in core_text:
            errors.append(f"Core ABI contains a forbidden app/device/provider detail: {token}")

    if "com/mojtaba/simcallrecorder/sdk/SimCallRecorderSdk" not in core_types:
        errors.append("Core ABI is missing SimCallRecorderSdk.")
    if "com/mojtaba/simcallrecorder/sdk/SimCallRecorderSdkEntryPoint" not in core_types:
        errors.append("Core ABI is missing SimCallRecorderSdkEntryPoint.")
    if "com/mojtaba/simcallrecorder/sdk/shizuku/ShizukuProviderControl" not in shizuku_types:
        errors.append("Optional Shizuku ABI is missing ShizukuProviderControl.")
    if "rikka/shizuku" in shizuku_text or "ParcelFileDescriptor" in shizuku_text:
        errors.append("Optional Shizuku control ABI leaks implementation transport types.")

    for name in core_types + shizuku_types:
        simple_name = name.rsplit("/", 1)[-1]
        if f"`{simple_name}`" not in inventory_text:
            errors.append(f"Public type is missing from SDK_PUBLIC_API_INVENTORY.md: {simple_name}")
    return errors


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("--core", required=True, type=Path)
    parser.add_argument("--shizuku", required=True, type=Path)
    parser.add_argument("--inventory", required=True, type=Path)
    args = parser.parse_args()
    errors = verify_api_text(
        args.core.read_text(encoding="utf-8"),
        args.shizuku.read_text(encoding="utf-8"),
        args.inventory.read_text(encoding="utf-8"),
    )
    if errors:
        for error in errors:
            print(f"ERROR: {error}")
        return 1
    print("SDK public API ownership, privacy boundaries and inventory are valid.")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
