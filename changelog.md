###### Changes since 2026.5.0:

- An Iron or Diamond Kinesis/FE pipe set to 0 now actually cuts the power off instead of letting residual power leak through.
- Robots now recognize a Docking Station placed on a pipe that has its power limit set to 0. A robot low on power skips it and goes to a station that has power (i.e., the pipe limit is not 0). If every station in reach is switched off, it waits on one as before, and the Robot Goggles now say Waiting for power instead of Charging. If a switched-on station becomes available while it waits, it moves there, as long as it has enough charge left for the trip.
- Docking Stations that are removed after a robot is away and replaced into the same spot no longer permanently keep that robot's record, allowing for other robots to claim that station instead (if the existing robot was removed, no new robots could take it either).
- RF pipes fed by a source offering more than half of a pipe's rate no longer flicker, and actually deliver at the full rate of the pipe. Thank you for reporting, [Gitcrafter](https://github.com/Gitcrafter)!
