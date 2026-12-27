# Reading the numbers

Signal levels are in dBm and are negative: **closer to zero is stronger**, so −70 dBm is better than −100 dBm. A 3 dB change is
double or half the power, and 10 dB is ten times.

## The main values
| Radio | Main value | Meaning |
|---|---|---|
| 5G | SS-RSRP | Strength of the cell's reference signal |
| 4G | RSRP | The same for 4G |
| 3G | RSCP | Strength of the cell's pilot |
| 2G | RSSI | Total received strength |
| Wi-Fi, Bluetooth | RSSI | Received strength |
| GNSS | Top-4 C/N0, in dB-Hz | Average of the four strongest satellites. Higher is better |

**Strength is not everything.** RSRQ and SINR tell you how clean the signal is. Strong RSRP with poor SINR usually means
interference from other cells, and moving closer to a window may not help.

## The SIM card, explained
![The SIM card with every item labelled, what its four buttons open, and the default quality limits](images/sim-card-explained.png)

The values in the picture are examples. The line under the big number, `B3  EARFCN 1650  1850.0 MHz`, reads:
- **B3** is the band: a block of frequencies, here 4G band 3.
- **EARFCN 1650** is the channel number: the exact position inside the band.
- **1850.0 MHz** is the same channel as a frequency, from the tower to the phone.

| Network | Band looks like | Channel number is called |
|---|---|---|
| 5G | n78 | NR-ARFCN |
| 4G | B3 | EARFCN |
| 3G | B1 | UARFCN |
| 2G | GSM 900 | ARFCN |

On 5G NSA the phone may not report the band and channel of the 5G part. **Details** then shows those of the 4G part.

## Default quality classes
| Measurement | Excellent | Good | Fair | Poor |
|---|---|---|---|---|
| 4G / 5G RSRP (dBm) | −80 or more | −80 to −90 | −90 to −100 | below −100 |
| 4G / 5G RSRQ (dB) | −10 or more | −10 to −15 | −15 to −20 | below −20 |
| 4G / 5G SINR (dB) | 20 or more | 13 to 20 | 0 to 13 | below 0 |
| 3G RSCP (dBm) | −75 or more | −75 to −85 | −85 to −100 | below −100 |
| 3G Ec/No (dB) | −6 or more | −6 to −10 | −10 to −14 | below −14 |
| 2G RSSI (dBm) | −70 or more | −70 to −85 | −85 to −100 | below −100 |
| Wi-Fi RSSI (dBm) | −50 or more | −50 to −67 | −67 to −80 | below −80 |
| Bluetooth RSSI (dBm) | −60 or more | −60 to −75 | −75 to −90 | below −90 |
| GNSS top-4 (dB-Hz) | 38 or more | 30 to 38 | 22 to 30 | below 22 |

You can change them all in Settings. Bluetooth classes are only a guide, because devices transmit at different powers.

## Symbols
- **"—"** means the phone did not give the value.
- **"12 s ago"** is the age of the reading, shown when it is older than 5 seconds.
- **Derived** or **theoretical** values are calculated by the app from measured ones.

## Session statistics
The **median** is the typical value, and ranking uses it. **p10** is the level that 90 % of readings are at or above, so it shows
the bad moments. With fewer than 3 readings, a session is listed but not ranked.

Ranking first compares the network generation: a place that drops to 3G ranks below one that stays on 4G or 5G,
because strength on different generations cannot be compared directly.
