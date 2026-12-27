# Limits and troubleshooting

## Limits set by Android
- **Wi-Fi scans:** 4 every 2 minutes for a normal app. A 30-second session may contain a single scan. The connected network is
  not limited and updates every second. To lift the limit, turn off **Developer options > Wi-Fi scan throttling**.
- **Cell information:** the app asks every 2 seconds, but the phone decides how often it answers. Gaps of 10 to 15 seconds have
  been seen on the S24 Ultra. The SIM that does not carry mobile data often reports less.
- **Bluetooth with the screen off:** Android pauses general scans. Only starred devices can continue.
- **5G:** in 5G NSA mode some 5G values, and often the 5G cell's identity, are not given to apps.
- **Not available to apps:** IMEI, IMSI, ICCID and other service-menu values.

RF Walker is not a calibrated instrument. The values come from the phone's own radio chips, and different phones in the
same place can differ by several dB. Compare places with the same phone.

## Problems and fixes
| Problem | Try this |
|---|---|
| "Location is turned off" | Turn on Location in the phone's quick settings |
| A tab stays empty | Check the app's permissions, and that the radio is on |
| A tab or feature is missing | **⋮ > Settings > Phone capabilities > Run the check again**. A change needs a restart of the app |
| Bluetooth features show as not checked | Turn on Bluetooth and run the check again |
| Wi-Fi list updates slowly | This is the scan limit above |
| Recording has gaps with the screen off | Turn off Power saving. Open **Settings > Battery & power** in the app. On Samsung, use Never sleeping apps |
| Values look unreal | Check that **Demo mode** is off |
| No satellites | Go near a window or outside, and wait a minute |
| An update will not install | Test builds from before 1.0 used another key. Export your sessions, uninstall, then install the latest version |

## Reporting a problem
[Open an issue](https://github.com/MazenGomaa/RFwalker/issues) with the phone model, Android version, app version (⋮ > About) and
what you did. A Debug log or Raw dump helps, but **read it before posting**: it can contain network names, cell IDs and
device addresses, which can reveal where you are.
