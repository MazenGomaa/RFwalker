> **Note:** This is a vibe coded project and was built by Claude Code, working iteratively with the project owner across design, implementation, review, testing, and fixes, feel free to add your own tests and verification, open issues or reuse.

# RF Walker

An Android app that measures every radio on the phone that a normal app can read: cellular on both SIMs, Wi-Fi,
Bluetooth and GNSS. Use it to see what the phone really receives, and to find the spot with the best reception.

**[Download the APK](https://github.com/MazenGomaa/RFwalker/releases/latest)** · **[Wiki](https://github.com/MazenGomaa/RFwalker/wiki)** ·
[Getting started](docs/Getting-started.md) · [How-to guides](docs/How-to-guides.md) · [Why it works this way](docs/Why.md)

Android 11 or newer. No root, no account. The app does not ask for internet permission, so nothing leaves the phone
unless you export it.

## What it shows

| Radio | Live values |
|---|---|
| **Cellular** | Both SIMs: 2G / 3G / 4G / 5G mode, band, channel, frequency, cell IDs, RSRP / RSRQ / SINR (and the 3G and 2G equivalents), neighbour cells, registration, carrier configuration, mobile network and traffic |
| **Wi-Fi** | Access points on 2.4 / 5 / 6 GHz with signal, channel, width, standard, security and vendor; channel graph; congestion and best channel; connected link; distance by Wi-Fi RTT; Wi-Fi Direct devices |
| **Bluetooth** | BLE devices, classic devices on demand, paired devices, services of a connected device |
| **GNSS** | Signal per satellite, sky plot, fix quality, raw measurements, NMEA and navigation messages |

Some values depend on the phone, the Android version and the network. A value the phone does not give is shown as
"—", never guessed.

## What you can do with it

- **Compare spots:** record 10 to 120 seconds in each place, then rank them for each SIM, Wi-Fi network or GNSS.
- **Log over time:** record with the screen off, with markers, handovers and loss of service on a timeline.
- **Find a device or a source:** track one Bluetooth device, access point, cell or satellite signal, with an optional beep.
- **Choose a Wi-Fi channel** from what the phone sees at that place.
- **Export** sessions as a ZIP of CSV and JSON files.

## Status

Version 1.0.1. Developed on a Samsung Galaxy S24 Ultra with two SIMs, with checks on a Galaxy A23 and a Galaxy M32.

Not verified yet in 1.0.1:
- recording with the screen off for longer than about 15 minutes
- battery use during a 1-hour walk
- one long, full survey session from start to end

Planned for later versions: support for a tinySA Ultra spectrum analyzer over USB, and Android 10.

## Build

You need JDK 17 or newer (built with 21) and the Android SDK with platform 36.

```sh
./gradlew test                 # unit tests
./gradlew :app:assembleDebug   # APK in app/build/outputs/apk/debug/
```

Release builds are unsigned unless you add your own key: see [Building from source](docs/Building-from-source.md).

## Documentation

- [Getting started](docs/Getting-started.md): install, permissions, first run
- [How-to guides](docs/How-to-guides.md): step by step for common jobs
- [Reading the numbers](docs/Reading-the-numbers.md): what the values mean and the quality classes
- [Why it works this way](docs/Why.md): the reasons behind the design
- [Limits and troubleshooting](docs/Limits-and-troubleshooting.md): what Android restricts, and fixes
- [Exported files](docs/Exported-files.md): what is in the ZIP
- [Building from source](docs/Building-from-source.md): project layout and builds

The same pages are in the [wiki](https://github.com/MazenGomaa/RFwalker/wiki).

## Third-party data and libraries

The app lists its libraries and their licenses in **⋮ > About > Licenses**. It includes the IBM Plex Sans font (SIL Open
Font License 1.1), the IEEE OUI registry and Bluetooth SIG assigned numbers.

## License

[MIT](LICENSE). The third-party parts above keep their own licenses.
