"""Build app/src/main/assets/oui.txt.gzip from the IEEE MA-L registry CSV.

Usage:
  1. Download https://standards-oui.ieee.org/oui/oui.csv (the IEEE MA-L list).
  2. python -I tools/build-oui.py <path to oui.csv> app/src/main/assets/oui.txt.gzip

Output: one line per prefix, "AABBCC<TAB>Organization Name", gzip-compressed. Read by :core OuiTable.
"""
import csv
import gzip
import sys


def main(src: str, dst: str) -> None:
    rows = {}
    with open(src, newline="", encoding="utf-8") as f:
        for row in csv.DictReader(f):
            prefix = (row.get("Assignment") or "").strip().upper()
            name = " ".join((row.get("Organization Name") or "").split())
            if len(prefix) == 6 and all(c in "0123456789ABCDEF" for c in prefix) and name:
                rows[prefix] = name
    text = "".join(f"{p}\t{n}\n" for p, n in sorted(rows.items()))
    with gzip.open(dst, "wt", encoding="utf-8", compresslevel=9) as out:
        out.write(text)
    print(f"{len(rows)} prefixes written to {dst}")


if __name__ == "__main__":
    if len(sys.argv) != 3:
        sys.exit(__doc__)
    main(sys.argv[1], sys.argv[2])
