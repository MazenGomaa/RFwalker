"""Check an RF Walker export ZIP on the PC.

Usage: python tools/check-export.py <export.zip>

Opens every *.csv with pandas (encoding utf-8-sig) when pandas is installed, otherwise with the strict csv module;
checks that every _derived column comes after the raw columns, that session_id is numeric, that each data row has
as many cells as the header, and that sessions.json and every cells_raw.jsonl line parse as JSON.
Exit code 1 on any failure.
"""
import csv
import io
import json
import sys
import zipfile

try:
    import pandas as pd
except ImportError:  # the strict csv fallback still catches quoting and column-count errors
    pd = None


def check_csv(name, data, errors):
    if not data.startswith(b"\xef\xbb\xbf"):
        errors.append(f"{name}: no UTF-8 BOM")
    text = data.decode("utf-8-sig")
    rows = list(csv.reader(io.StringIO(text, newline=""), strict=True))
    if not rows:
        errors.append(f"{name}: empty file (no header)")
        return
    header = rows[0]
    derived = [i for i, c in enumerate(header) if c.endswith("_derived")]
    raw = [i for i, c in enumerate(header) if not c.endswith("_derived")]
    if derived and raw and min(derived) < max(raw):
        errors.append(f"{name}: a _derived column comes before a raw column")
    for n, r in enumerate(rows[1:], start=2):
        if len(r) != len(header):
            errors.append(f"{name}: line {n} has {len(r)} cells, header has {len(header)}")
            break
    if "session_id" in header:
        i = header.index("session_id")
        if any(not r[i].isdigit() for r in rows[1:]):
            errors.append(f"{name}: session_id not numeric")
    cols = len(header)
    nrows = len(rows) - 1
    if pd is not None:
        try:
            df = pd.read_csv(io.BytesIO(data), encoding="utf-8-sig", low_memory=False)
            nrows, cols = df.shape
            if "session_id" in df.columns and len(df) and not pd.api.types.is_numeric_dtype(df["session_id"]):
                errors.append(f"{name}: pandas reads session_id as non-numeric")
        except Exception as e:  # noqa: BLE001 - any parse error is a failure
            errors.append(f"{name}: pandas failed: {e}")
    print(f"  {name}: {nrows} rows, {cols} columns")


def main():
    if len(sys.argv) != 2:
        print(__doc__)
        return 2
    errors = []
    print(f"checking {sys.argv[1]} ({'pandas ' + pd.__version__ if pd else 'csv module, pandas not installed'})")
    with zipfile.ZipFile(sys.argv[1]) as z:
        for info in z.infolist():
            name = info.filename.split("/", 1)[-1]
            data = z.read(info)
            if name.endswith(".csv"):
                check_csv(name, data, errors)
            elif name == "sessions.json":
                try:
                    j = json.loads(data.decode("utf-8"))
                    print(f"  sessions.json: {len(j['sessions'])} sessions")
                except Exception as e:  # noqa: BLE001
                    errors.append(f"sessions.json: {e}")
            elif name.endswith(".jsonl"):
                lines = [l for l in data.decode("utf-8").splitlines() if l]
                for n, l in enumerate(lines, start=1):
                    try:
                        json.loads(l)
                    except Exception as e:  # noqa: BLE001
                        errors.append(f"{name}: line {n}: {e}")
                        break
                print(f"  {name}: {len(lines)} lines")
            else:
                print(f"  {name}: {len(data)} bytes")
    for e in errors:
        print("FAIL", e)
    print("OK" if not errors else f"{len(errors)} problem(s)")
    return 1 if errors else 0


if __name__ == "__main__":
    sys.exit(main())
