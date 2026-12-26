# Why it works this way

**Why build it?** Signal bars hide too much. They don't tell you which SIM, band or cell you are on, or whether the problem is
weak signal or interference. RF Walker shows the numbers for all the phone's radios in one place, and records them so
you can compare places fairly.

**Why does it show "—" instead of an estimate?** A measuring tool must not invent readings. If Android gives no value, or one
that is impossible, you see a gap.

**Why no root or hidden features?** The app uses only the public Android SDK. It works on normal phones and does not break
when a manufacturer changes something internal. The cost is that some values in a phone's service menu are not available.

**Why does it need Location?** Android treats cell IDs, Wi-Fi names and Bluetooth addresses as location information. Without the
permission and the Location switch, it returns empty results. The app saves your coordinates only if you turn on
**Store GNSS position**, which is off by default.

**Why no internet permission?** Your readings describe where you live and work. Without that permission the app cannot send
them anywhere. Export is always something you start yourself.

**Why are raw values stored?** Bands, frequencies and quality classes are worked out from the raw reading when needed. If a rule
changes later, old recordings are still correct and can be read again with the new rule.

**Why use the median?** A radio signal jumps around, even when you stand still. The median ignores short spikes and drops that
would pull an average.

**Why compare sessions instead of drawing a heatmap?** GNSS position is poor indoors, so a map would look more exact than it is.
Named sessions are simple and honest.

**Why are there two timestamps?** Android can return a reading that is several seconds old. The app keeps the time it received
the value and, where Android gives it, the time it was measured.

**Why does the app check the phone first?** Phones differ a lot. The check hides what your phone cannot do, so an empty page is
not mistaken for a missing signal. You can change its decisions in **Settings > Phone capabilities**.
