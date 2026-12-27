# /// script
# requires-python = ">=3.10"
# dependencies = ["fonttools==4.66.1"]
# ///
"""Rebuild Xachet's Google Sans Flex from the range-limited TTF in Git.

See GoogleSansFlex.md for the license and the supported axis combinations.
"""

import argparse
from hashlib import sha256
from io import BytesIO
from pathlib import Path
import subprocess

from fontTools.otlLib.optimize.gpos import compact
from fontTools.ttLib import TTFont
from fontTools.ttLib.tables.otBase import USE_HARFBUZZ_REPACKER
from fontTools.varLib import varStore  # Registers VarStore and VarRegion methods.


ROOT = Path(__file__).resolve().parents[2]
RESOURCE = "native/app/src/main/res/font/google_sans_flex_vf.ttf"
BASE = "c3680886ebc150e3076664c67d2fb56683711430"
BASE_SHA256 = "9a7ad94fcec1d3af1de9cb3d3b86674d1bc4984c5886b63912c692e307c90f3b"
OUTPUT_SHA256 = "04e5e5c019d68e23acb9926d5aa4873557d92c9b7760df82683cd959aa9d3620"


def unused(support):
    # OpenType regions are normalized around the font's defaults. A region
    # contributes zero when any participating axis is on the opposite side
    # of its default or at the default itself. Keep the entire slant range.
    def above(tag):
        return tag in support and support[tag][0] >= 0 and support[tag][1] > 0

    def below(tag):
        return tag in support and support[tag][2] <= 0 and support[tag][1] < 0

    # Only RobotoFlexTall's fallback pairs opsz > 18 with wdth < 100.
    # It uses wght 760 and ROND 0, even when the platform requests italics.
    return above("opsz") and below("wdth") and (below("wght") or above("ROND"))


def prune_store(store, axes):
    # Preserve every outer/inner index referenced by positioning and metrics.
    # Only remove columns of deltas whose multipliers are always zero.
    removed = {
        i for i, region in enumerate(store.VarRegionList.Region)
        if unused(region.get_support(axes))
    }
    for block in store.VarData:
        keep = [i for i, region in enumerate(block.VarRegionIndex) if region not in removed]
        block.VarRegionIndex = [block.VarRegionIndex[i] for i in keep]
        block.Item = [[row[i] for i in keep] for row in block.Item]
        block.calculateNumShorts()
    store.prune_regions()


def rebuild(source):
    if sha256(source).hexdigest() != BASE_SHA256:
        raise ValueError(f"Expected the range-limited TTF from {BASE} (SHA-256 {BASE_SHA256})")
    font = TTFont(BytesIO(source), recalcTimestamp=False)
    # Produce identical bytes with and without optional uharfbuzz installed.
    font.cfg[USE_HARFBUZZ_REPACKER] = False
    variations = font["gvar"].variations
    for glyph, tuples in variations.items():
        variations[glyph] = [item for item in tuples if not unused(item.axes)]
    for tag in ("GDEF", "HVAR"):
        prune_store(font[tag].table.VarStore, font["fvar"].axes)
    compact(font, level=4)  # Split sparse kerning classes without rounding values.
    result = BytesIO()
    font.save(result)
    output = result.getvalue()
    if sha256(output).hexdigest() != OUTPUT_SHA256:
        raise ValueError("Unexpected output. Rebuild with fontTools 4.66.1 and verify the font.")
    return output


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, help="Range-limited TTF for a shallow checkout")
    parser.add_argument("--check", action="store_true", help="Compare without writing the resource")
    args = parser.parse_args()
    source = args.source.read_bytes() if args.source else subprocess.check_output(
        ["git", "show", f"{BASE}:{RESOURCE}"], cwd=ROOT
    )
    output = rebuild(source)
    target = ROOT / RESOURCE
    if args.check:
        if target.read_bytes() != output:
            raise SystemExit(f"{RESOURCE} differs from the rebuilt font")
    else:
        target.write_bytes(output)
    print(f"{RESOURCE}  {len(source):,} -> {len(output):,} bytes  SHA-256 {OUTPUT_SHA256}")


if __name__ == "__main__":
    main()
