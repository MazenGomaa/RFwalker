# Getting started

## Install
1. On the phone, open the [latest release](https://github.com/MazenGomaa/RFwalker/releases/latest) and download the APK.
2. Open the file. If Android asks, allow your browser or file manager to install apps.
3. Open **RF Walker**.

You need Android 11 or newer. RF Walker is not on Google Play, so it does not update itself: install a newer APK over the
old one, and your sessions stay. Uninstalling the app deletes them, so export first.

## First run
Three short pages appear once.

1. **Permissions.** Tap **Allow access**, or **Not now** to decide later.
2. **This phone.** The app checks which radio features your phone supports. Tap a feature to see what Android
   reported. With Bluetooth off, some Bluetooth features cannot be checked: tap **Turn on Bluetooth**.
3. **How RF Walker works.** Tap **Start**.

## Permissions
| Permission | Used for |
|---|---|
| Location | Android requires it for cell, Wi-Fi and GNSS readings |
| Phone | Signal and cell information for your SIMs |
| Nearby devices | Bluetooth and Wi-Fi scans |
| Notifications | The notification shown while a recording runs |
| Phone number (optional) | Shows your number on the SIM page |

## Turn on Location
**The phone's Location switch must be on**, as well as the permission. With it off, Android returns empty results, and the
live tabs show "Location is turned off".

## The tabs
- **Cellular:** SIMs, Network, Phone
- **Wi-Fi:** List, Channels, Stats, Connected, Direct
- **Bluetooth:** Devices, Connect, Paired, Phone
- **GNSS:** Bars, Sky, Satellites, Fix, Measurements, Messages, Phone
- **Survey:** your recorded sessions

Swipe sideways to move between the pages of a tab. The **⋮** menu has Settings, Demo mode, Debug log, Raw dump, About and
Exit. **Demo mode** shows made-up readings, so you can explore the app without real signals. Turn it off to measure.

Next: [How-to guides](How-to-guides.md)
