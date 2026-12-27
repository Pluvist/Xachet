"""Compare Xachet universal APKs in bytes, using only the Python standard library.

  python native/tools/apk_footprint.py app-release.apk --check
  python native/tools/apk_footprint.py new.apk --baseline old.apk --json
  python -B -m doctest native/tools/apk_footprint.py

Packed payloads plus ZIP overhead (headers, padding, signing block, directory)
reconcile to the file length. Expanded bytes describe ZIP contents. Android
normally keeps assets inside the APK. The copy scenario adds one expanded copy
of each non-mappable DEX and native libraries requiring extraction for ONE ABI.
It excludes ART outputs, filesystem allocation, app data and caches. A failed
alignment check can also mean install/load failure on a 16 KiB device.
Checks assume Xachet ships the same set of shared libraries for all four ABIs.
They check ZIP integrity and selected headers, not APK signatures or bytecode.
"""

import argparse
import json
from pathlib import Path
import re
import struct
import zipfile
import zlib


BASELINE = Path.home() / "dev/sachet-tools/releases/v0.19.85/xachet-v0.19.85-universal.apk"
GROUPS = ("dex", "fonts", "pdf", "resources.arsc", "other")
PAGE = 16384
ANDROID_ABIS = {"armeabi-v7a": (1, 40), "arm64-v8a": (2, 183),
                "x86": (1, 3), "x86_64": (2, 62)}


def group(name):
    """Count PDFBox's own font with PDF assets, before matching app fonts.

    >>> group("assets/com/tom_roush/pdfbox/resources/ttf/LiberationSans-Regular.ttf")
    'pdf'
    >>> [group(n) for n in ("classes2.dex", "res/Gx.ttf", "assets/a.pdf", "assets/dexopt/baseline.prof")]
    ['dex', 'fonts', 'pdf', 'other']
    """
    if re.fullmatch(r"classes[0-9]*\.dex", name):
        return "dex"
    if name == "resources.arsc":
        return name
    pdf_dirs = ("assets/com/tom_roush/pdfbox/", "assets/com/tom_roush/fontbox/")
    if name.startswith(pdf_dirs) or name.lower().endswith(".pdf"):
        return "pdf"
    if name.lower().endswith((".ttf", ".otf", ".ttc", ".woff", ".woff2")):
        return "fonts"
    return "other"


def data_offset(fp, entry):
    """zipalign can add padding to just the local header, absent from ZipInfo.extra.

    >>> from io import BytesIO
    >>> header = struct.pack("<4s4xH16xHH", b"PK" + bytes((3, 4)), 0, 11, 7)
    >>> entry = zipfile.ZipInfo("classes.dex")
    >>> entry.header_offset = entry.CRC = 0
    >>> data_offset(BytesIO(header), entry)
    48
    """
    fp.seek(entry.header_offset)
    magic, flags, method, crc, packed, expanded, name_size, extra_size = struct.unpack(
        "<4s2xHH4xIIIHH", fp.read(30))
    if magic != b"PK\x03\x04" or flags != entry.flag_bits or method != entry.compress_type:
        raise ValueError(f"invalid local ZIP header for {entry.filename}")
    # With a data descriptor (bit 3) a streaming writer can leave these fields zero.
    if not flags & 8 and (crc, packed, expanded) != (entry.CRC, entry.compress_size, entry.file_size):
        raise ValueError(f"inconsistent local ZIP sizes or CRC for {entry.filename}")
    if method == zipfile.ZIP_STORED and entry.compress_size != entry.file_size:
        raise ValueError(f"inconsistent stored size for {entry.filename}")
    return fp.tell() + name_size + extra_size


def manifest_settings(xml):
    """Read minSdkVersion and extractNativeLibs by compiled attribute ID."""
    kind, pos, end = struct.unpack_from("<HHI", xml)
    if kind != 3 or not 8 <= pos <= end or end != len(xml):
        raise ValueError("expected a binary AndroidManifest.xml")
    ids = ()
    min_sdk, extract = 1, True  # Defaults when omitted from the manifest.
    while pos < end:
        kind, header, size = struct.unpack_from("<HHI", xml, pos)
        if not 8 <= header <= size or pos + size > end:
            raise ValueError("invalid AndroidManifest.xml chunk")
        body = pos + header
        if kind == 0x180:  # RES_XML_RESOURCE_MAP_TYPE
            ids = struct.unpack_from(f"<{(size - header) // 4}I", xml, body)
        elif kind == 0x102:  # RES_XML_START_ELEMENT_TYPE
            start, width, count = struct.unpack_from("<HHH", xml, body + 8)
            if start < 20 or width < 20 or header + start + width * count > size:
                raise ValueError("invalid AndroidManifest.xml attribute table")
            for i in range(count):
                name, value_type, value = struct.unpack_from("<4xI7xBI", xml, body + start + i * width)
                if name >= len(ids):
                    continue
                if ids[name] == 0x0101020C:
                    if value_type not in (0x10, 0x11):
                        raise ValueError("expected an integer android:minSdkVersion")
                    min_sdk = value
                elif ids[name] == 0x010104EA:
                    if value_type != 0x12:  # TYPE_INT_BOOLEAN
                        raise ValueError("expected a boolean android:extractNativeLibs")
                    extract = bool(value)
        pos += size
    return min_sdk, extract


def cmap_index(data):
    """Read PackPdfBox's big-endian directory without decoding the glyph data.

    >>> list(cmap_index(struct.pack(">HH1sII", 1, 1, b"H", 0, 1) + b"x"))
    ['H']
    >>> list(cmap_index(struct.pack(">HH1sII", 1, 1, b"H", 0, 2) + b"x"))
    Traceback (most recent call last):
    ...
    ValueError: invalid PDFBox CMap bounds
    """
    count, = struct.unpack_from(">H", data)
    pos = 2
    for _ in range(count):
        length, = struct.unpack_from(">H", data, pos)
        pos += 2
        name = data[pos:pos + length].decode("ascii")
        pos += length
        offset, size = struct.unpack_from(">II", data, pos)
        pos += 8
        if not name or not size or pos + offset + size > len(data):
            raise ValueError("invalid PDFBox CMap bounds")
        yield name


def pdf_maps(apk):
    """Support both the original loose CMaps and Xachet's packed resources."""
    prefix = "assets/com/tom_roush/fontbox/resources/"
    result = []
    for entry in apk.infolist():
        if not entry.filename.startswith(prefix) or entry.is_dir():
            continue
        name = entry.filename[len(prefix):]
        if name.startswith("cmap/") and entry.file_size:
            result.append(name[5:])
        elif re.fullmatch(r"cmaps(?:-[0-9a-f]+)?\.bin", name):
            result.extend(cmap_index(apk.read(entry)))
    if len(result) != len(set(result)):
        raise ValueError("duplicate PDFBox CMap")
    return sorted(result)


def check_elf(data, abi):
    """Check ABI and PT_LOAD alignment independently of ZIP alignment."""
    if data[:4] != b"\x7fELF" or data[5:6] != b"\x01":
        return "expected little-endian ELF"
    if len(data) < (64 if data[4] == 2 else 52):
        return "truncated ELF header"
    if (data[4], struct.unpack_from("<H", data, 18)[0]) != ANDROID_ABIS.get(abi):
        return "ELF class/machine does not match ABI"
    if data[4] == 2:
        start, stride, count = struct.unpack_from("<Q14xHH", data, 32)
        segment = struct.Struct("<I4xQQ24xQ")
    else:
        start, stride, count = struct.unpack_from("<I10xHH", data, 28)
        segment = struct.Struct("<III16xI")
    if stride < segment.size or start + count * stride > len(data):
        return "invalid ELF program header table"
    loads = 0
    for i in range(count):
        kind, offset, address, align = segment.unpack_from(data, start + i * stride)
        if kind == 1:  # PT_LOAD
            loads += 1
            if align < PAGE or align & (align - 1) or (address - offset) % align:
                return f"ELF PT_LOAD[{i}] incompatible with 16 KiB pages (p_align={align})"
    if not loads:
        return "missing ELF PT_LOAD"


def valid_header(category, header, size):
    """Check the outer container even when a damaged entry has been re-zipped.

    >>> valid_header("resources.arsc", struct.pack("<HHII", 2, 12, 256, 1), 256)
    True
    >>> valid_header("resources.arsc", struct.pack("<HHII", 2, 12, 256, 1), 128)
    False
    >>> valid_header("dex", bytes(112), 112)
    False
    """
    if category == "resources.arsc":
        if len(header) < 12:
            return False
        kind, length, total = struct.unpack_from("<HHI", header)
        return kind == 2 and 12 <= length <= total == size
    if len(header) < 112 or not re.fullmatch(rb"dex\n[0-9]{3}\x00", header[:8]):
        return False
    # Starting with DEX 041, several logical DEX files can share one container.
    if header[4:7] >= b"041":
        return len(header) >= 120 and struct.unpack_from("<I", header, 112)[0] == size
    return struct.unpack_from("<I", header, 32)[0] == size


def inspect_apk(path):
    groups = {g: dict(entries=0, packed=0, expanded=0) for g in GROUPS}
    issues = []
    offsets = {}
    dex_copy = 0
    native_copy = {}
    libraries = {}
    with path.open("rb") as fp, zipfile.ZipFile(fp) as apk:
        size = fp.seek(0, 2)
        names = set(apk.namelist())
        if len(apk.infolist()) != len(names):
            raise ValueError(f"{path} has duplicate ZIP names")
        # Verify names and payload CRCs, including files only counted in the report.
        # testzip streams in chunks and never extracts files to the filesystem.
        bad = apk.testzip()
        if bad is not None:
            raise ValueError(f"{path} has a damaged ZIP entry {bad}")
        for name in ("AndroidManifest.xml", "classes.dex", "resources.arsc"):
            if name not in names:
                issues.append(f"missing {name}")
        min_sdk = extract = None
        if "AndroidManifest.xml" in names:
            min_sdk, extract = manifest_settings(apk.read("AndroidManifest.xml"))
            if min_sdk != 33:
                issues.append(f"expected Android 13 universal APK (minSdk 33), found {min_sdk}")
        maps = pdf_maps(apk)
        if len(maps) != 92:
            issues.append(f"expected 92 offline PDFBox CMaps, found {len(maps)}")
        for entry in apk.infolist():
            name = entry.filename
            category = group(name)
            totals = groups[category]
            totals["entries"] += 1
            totals["packed"] += entry.compress_size
            totals["expanded"] += entry.file_size
            offset = data_offset(fp, entry)
            stored = entry.compress_type == zipfile.ZIP_STORED
            lib = re.fullmatch(r"lib/([^/]+)/([^/]+\.so)", name)
            alignment = PAGE if lib else 4
            if stored and not entry.is_dir() and offset % alignment:
                issues.append(f"{name} data at {offset} is not {alignment}-byte aligned")
            if lib or category in ("dex", "resources.arsc"):
                offsets[name] = dict(offset=offset, stored=stored, aligned=offset % alignment == 0,
                                     packed=entry.compress_size, expanded=entry.file_size)
                if not stored:
                    issues.append(f"{name} compressed, cannot map directly")
                if not entry.file_size:
                    issues.append(f"{name} is empty")
                elif not lib:
                    with apk.open(entry) as source:
                        if not valid_header(category, source.read(120), entry.file_size):
                            issues.append(f"{name} invalid header or declared size")
            if category == "dex" and (not stored or offset % 4):
                dex_copy += entry.file_size
            if lib:
                abi, library = lib.groups()
                libraries.setdefault(library, set()).add(abi)
                native_copy.setdefault(abi, 0)
                if extract is not False or not stored or offset % PAGE:
                    native_copy[abi] += entry.file_size
                error = check_elf(apk.read(entry), abi)
                if error:
                    issues.append(f"{name} {error}")
    if native_copy and extract:
        issues.append("extractNativeLibs enabled, native libraries may be copied")
    if set(native_copy) != set(ANDROID_ABIS):
        issues.append(f"expected universal ABIs {sorted(ANDROID_ABIS)}, found {sorted(native_copy)}")
    for library, abis in libraries.items():
        missing = set(native_copy) - abis
        if missing:
            issues.append(f"{library} missing for {sorted(missing)}")
    packed = sum(g["packed"] for g in groups.values())
    if packed > size:
        raise ValueError(f"{path} payload exceeds APK length")
    with_copies = {abi: size + dex_copy + extra for abi, extra in sorted(native_copy.items())}
    return dict(path=str(path), apk=size, zip_overhead=size - packed, groups=groups,
                expanded=sum(g["expanded"] for g in groups.values()), offsets=offsets,
                min_sdk=min_sdk, pdf_maps=maps, extract_native_libs=extract, dex_copy=dex_copy, native_copy=native_copy,
                with_copies=with_copies, issues=issues)


def compare(base, candidate):
    """All deltas are candidate minus baseline. Keep device ABIs separate.

    >>> old = dict(apk=100, expanded=150, dex_copy=0, zip_overhead=20, groups={},
    ...            with_copies={"arm": 100, "x86": 100})
    >>> new = dict(old, apk=80, dex_copy=50, with_copies={"arm": 132, "x86": 136})
    >>> compare(old, new)["with_copies"]
    {'arm': 32, 'x86': 36}
    >>> compare(old, new)["warnings"]
    ['Smaller APK, larger footprint if non-mappable files are copied']
    >>> len(compare(old, dict(new, expanded=200))["warnings"])
    2
    """
    delta = {k: candidate[k] - base[k] for k in ("apk", "zip_overhead", "expanded", "dex_copy")}
    delta["groups"] = {
        g: {k: candidate["groups"][g][k] - v for k, v in totals.items()}
        for g, totals in base["groups"].items()
    }
    delta["with_copies"] = {abi: n - base["with_copies"][abi]
                            for abi, n in candidate["with_copies"].items() if abi in base["with_copies"]}
    warnings = []
    if delta["apk"] < 0 and delta["expanded"] > 0:
        warnings.append("Smaller APK, larger expanded ZIP contents")
    if delta["apk"] < 0 and any(n > 0 for n in delta["with_copies"].values()):
        warnings.append("Smaller APK, larger footprint if non-mappable files are copied")
    delta["warnings"] = warnings
    return delta


def report(base, candidate, delta):
    print(f"Baseline   {base['path']}\nCandidate  {candidate['path']}")
    print(f"{'Bytes':<16}{'Packed old':>13}{'Packed new':>13}{'Change':>12}"
          f"{'Expanded old':>15}{'Expanded new':>15}{'Change':>12}")
    for group_name in GROUPS:
        a, b, d = (p["groups"][group_name] for p in (base, candidate, delta))
        print(f"{group_name:<16}{a['packed']:>13,}{b['packed']:>13,}{d['packed']:>+12,}"
              f"{a['expanded']:>15,}{b['expanded']:>15,}{d['expanded']:>+12,}")
    for key in ("zip_overhead", "apk", "dex_copy"):
        print(f"{key:<16}{base[key]:>13,}{candidate[key]:>13,}{delta[key]:>+12,}")
    print(f"Expanded ZIP contents  {base['expanded']:,} -> {candidate['expanded']:,} ({delta['expanded']:+,})")
    for label, info in (("Baseline", base), ("Candidate", candidate)):
        print(f"{label} minSdk={info['min_sdk']}  PDF CMaps={len(info['pdf_maps'])}  "
              f"ABIs {', '.join(sorted(info['native_copy']))}  extractNativeLibs={info['extract_native_libs']}")
        for issue in info["issues"]:
            print(f"  FAIL  {issue}")
        if not info["issues"]:
            print("  PASS  universal, DEX/ARSC stored and aligned, ZIP and ELF 16 KiB native alignment")
    print("APK plus possible copies per device ABI (excludes ART, app data and caches)")
    for abi, growth in delta["with_copies"].items():
        print(f"  {abi:<12} {base['with_copies'][abi]:,} -> {candidate['with_copies'][abi]:,} ({growth:+,})")
    for warning in delta["warnings"]:
        print(f"  WARN  {warning}")


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("apk", type=Path, help="candidate universal APK")
    parser.add_argument("--baseline", type=Path, default=BASELINE, help=f"reference APK (default {BASELINE})")
    parser.add_argument("--json", action="store_true", help="emit machine-readable byte counts and offsets")
    parser.add_argument("--check", action="store_true",
                        help="exit 1 on candidate packaging errors, APK or copy scenario growth")
    args = parser.parse_args()
    try:
        base = inspect_apk(args.baseline)
        candidate = inspect_apk(args.apk)
        if len(base["pdf_maps"]) == 92 and candidate["pdf_maps"] != base["pdf_maps"]:
            candidate["issues"].append("offline PDFBox CMap names differ from baseline")
    except (OSError, EOFError, ValueError, RuntimeError, struct.error, zipfile.BadZipFile, zlib.error) as error:
        parser.error(str(error))
    delta = compare(base, candidate)
    if args.json:
        print(json.dumps(dict(baseline=base, candidate=candidate, delta=delta), indent=2))
    else:
        report(base, candidate, delta)
    growth = delta["apk"] > 0 or any(n > 0 for n in delta["with_copies"].values())
    if args.check and (candidate["issues"] or growth):
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
