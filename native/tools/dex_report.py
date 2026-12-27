"""Attribute optimized Xachet DEX instructions to their surviving R8 classes.

    python native/tools/dex_report.py app-release.apk mapping.txt

Use outputs/mapping/<variant>/mapping.txt to include the merged Compose mapping.
Class merging and inlining can move code between groups. Instruction bytes
include payloads, exclude metadata and count a shared code_item once. They are
not estimates of removable APK bytes.
"""

import argparse
from collections import Counter
import hashlib
import json
from pathlib import Path
import re
import struct
from zipfile import BadZipFile, ZipFile
from zlib import adler32


# Most specific first. Keep the consumer-rule target separate from PDF reading.
GROUPS = (
    "com.tom_roush.pdfbox.pdmodel.documentinterchange", "com.tom_roush.pdfbox",
    "com.tom_roush.fontbox", "org.bouncycastle", "com.pluvist", "org.jsoup",
    "com.google.re2j", "androidx.compose.foundation", "androidx.compose.material3",
    "androidx.compose.runtime", "androidx.compose.ui", "androidx.compose",
    "androidx", "kotlinx", "kotlin",
)


def read_mapping(path):
    """Validate both the R8 map ID (paired below) and the mapping body hash."""
    names = {}
    map_id = expected = None
    digest = hashlib.sha256()
    with path.open("rb") as source:
        for line in source:
            if line.startswith(b"# pg_map_id: "):
                map_id = line.split()[-1].decode("ascii")
            if line.startswith(b"# pg_map_hash: SHA-256 "):
                expected = line.split()[-1].decode("ascii")
                break
        for line in source:
            digest.update(line)
            if line.startswith((b"#", b" ")) or b" -> " not in line:
                continue
            original, renamed = line.rstrip().removesuffix(b":").split(b" -> ")
            if not renamed.startswith(b"R8$$REMOVED$$CLASS$$"):
                names[renamed] = original.decode("utf-8")
    if not map_id or digest.hexdigest() != expected:
        raise ValueError("Missing R8 map ID or invalid mapping.txt SHA-256")
    return map_id, names


def code_offsets(data, pos):
    """Walk a DEX class_data_item, skipping field and method metadata."""
    def uleb128():
        nonlocal pos
        value = 0
        for shift in range(0, 35, 7):
            byte = data[pos]
            pos += 1
            value |= (byte & 127) << shift
            if byte < 128:
                return value
        raise ValueError("Invalid ULEB128")

    if pos:
        static, instance, direct, virtual = (uleb128() for _ in range(4))
        for _ in range(2 * (static + instance)):
            uleb128()
        for _ in range(direct + virtual):
            uleb128()  # method_idx_diff
            uleb128()  # access_flags
            offset = uleb128()
            if offset:  # Abstract and native methods have no code.
                yield offset


def inspect_dex(data, map_id, names, classes, instructions):
    def uint(pos):
        return struct.unpack_from("<I", data, pos)[0]

    if data[:4] != b"dex\n" or uint(32) != len(data) or uint(36) != 112:
        raise ValueError("Expected a standalone standard DEX with a 112-byte header")
    if uint(8) != adler32(memoryview(data)[12:]):
        raise ValueError("Invalid DEX checksum")
    markers = re.findall(rb"~~R8(\{[^\0]*\})\0", data)
    if not any(json.loads(marker).get("pg-map-id") == map_id for marker in markers):
        raise ValueError("DEX and mapping.txt have different or missing R8 map IDs")

    strings, types, definitions = uint(60), uint(68), uint(100)
    owners = {}
    for index in range(uint(96)):
        item = definitions + index * 32
        descriptor = uint(types + 4 * uint(item))
        pos = uint(strings + 4 * descriptor)
        while data[pos] >= 128:  # Skip the ULEB128 UTF-16 length prefix.
            pos += 1
        descriptor = data[pos + 1:data.index(b"\0", pos + 1)]
        if not descriptor.startswith(b"L") or not descriptor.endswith(b";"):
            raise ValueError("Invalid class descriptor")
        renamed = descriptor[1:-1].replace(b"/", b".")
        if renamed not in names:
            raise ValueError(f"Missing class in mapping.txt: {renamed!r}")
        name = names[renamed]
        group = next((g for g in GROUPS if name.startswith(g + ".")), "other")
        classes[group] += 1
        for offset in code_offsets(data, uint(item + 24)):
            if owners.setdefault(offset, group) != group:
                owners[offset] = "shared across groups"
    for offset, group in owners.items():
        size = 2 * uint(offset + 12)  # insns_size is in 16-bit units.
        if offset % 4 or offset + 16 + size > len(data):
            raise ValueError("Invalid DEX code_item offset or instruction length")
        instructions[group] += size


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("apk", type=Path)
    parser.add_argument("mapping", type=Path)
    args = parser.parse_args()
    classes, instructions = Counter(), Counter()
    try:
        map_id, names = read_mapping(args.mapping)
        with ZipFile(args.apk) as apk:
            dex = [e for e in apk.infolist() if re.fullmatch(r"classes\d*\.dex", e.filename)]
            if not dex:
                raise ValueError("No DEX files found")
            if len({e.filename for e in dex}) != len(dex):
                raise ValueError("Duplicate DEX entries in APK")
            for entry in dex:
                inspect_dex(apk.read(entry), map_id, names, classes, instructions)
    except (OSError, BadZipFile, ValueError, IndexError, struct.error) as error:
        parser.error(str(error))

    print(f"R8 map {map_id}")
    print(f"DEX bytes {sum(e.file_size for e in dex):,}    "
          f"classes {sum(classes.values()):,}    instruction bytes {sum(instructions.values()):,}")
    print(" instruction bytes   classes   original package")
    for group in sorted(classes.keys() | instructions.keys(), key=lambda g: (-instructions[g], g)):
        print(f"{instructions[group]:18,}{classes[group]:10,}   {group}")


if __name__ == "__main__":
    main()
