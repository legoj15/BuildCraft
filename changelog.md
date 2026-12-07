###### Changes since 2026.5.0:

- An iron or diamond kinesis or RF pipe set to its off level now carries nothing: it used to keep handing on the power it still held after being switched off. A low robot now passes over a Docking Station on such a pipe for one that is charging, and moves on to one that appears whenever its charge covers the trip there and back; with no other charger it waits there, as before, until the pipe is switched back on, and the goggles then say Waiting for power instead of Charging. The guide's Robots, Docking Station and limiter pipe pages say so too.
- RF pipes fed by a source offering more than half of a pipe's rate no longer flicker and carry only half of it; they now carry their full rate. Thank you for reporting, [Gitcrafter](https://github.com/Gitcrafter)!
