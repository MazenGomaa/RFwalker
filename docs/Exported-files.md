# Exported files

An export is one ZIP, even when you select several sessions. The `README.txt` inside describes every column.

| File | Contents |
|---|---|
| `sessions.json` | Sessions, settings used, markers and statistics |
| `readings.csv` | The main values, one per row |
| `cell_samples.csv` | One row per SIM per second: network generation and serving cell |
| `cells.csv` | Details of the cells |
| `cells_raw.jsonl` | The cell data as Android gave it |
| `wifi.csv` | Access points seen |
| `ble.csv` | Bluetooth LE devices seen |
| `gnss.csv` | Satellites |
| `events.csv` | Handovers, loss of service, pauses and other events |
| `markers.csv` | Your markers |
| `stats.csv` | Median, minimum, maximum and other statistics |
| `gnss_fixes.csv` | Positions, only if you stored them and chose to include them |

- Files are UTF-8 with commas and a decimal point.
- An empty cell means no value.
- Columns ending in `_derived` are calculated by the app; the others are as recorded.
- Excel keeps only 15 digits, so very long numbers such as `elapsed_ns` can be rounded there.

**Before you share an export:** it contains network names, access point addresses, Bluetooth addresses and cell IDs. These can
show where it was recorded, even without GNSS positions.

To check a ZIP on a PC: `python tools/check-export.py <export.zip>`
