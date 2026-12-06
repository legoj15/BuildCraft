###### Changes since 2026.5.0:

- An iron or diamond kinesis or RF pipe set to its off level now carries nothing: it used to keep handing on the power it still held after being switched off. A Docking Station on such a pipe no longer counts as a charger while it is off, so a low robot looks for another one instead of waiting there.
- RF pipes fed by a source offering more than half of a pipe's rate no longer flicker and carry only half of it; they now carry their full rate. Thank you for reporting, [Gitcrafter](https://github.com/Gitcrafter)!
