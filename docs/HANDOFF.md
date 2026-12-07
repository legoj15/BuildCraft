# Handoff — 2026-12-06 evening (#268 implemented, review gate still running)

## Done

- #268 is claimed and implemented on `main` in one commit, deliberately WITHOUT `Closes #268`:
  - `AIRobotRecharge` keeps a `JobClaim.station` latch (`leftDock`) on the idle charger a live-charger trip leaves; taken right after `startDelegateAI` returns undocked, released in `update()` once docked and in `end()`.
  - `AIRobotGotoSleep` tries an idle charger (home excluded) after home and every live charger fail, before sleeping in the air.
  - One new unit test (`goingToSleepFallsBackToAnIdleChargerWhenNoPoweredStationCanBeReached`), changelog and `docs/robotics-resurrection.md` sentences, delegation-log line.
- Verified in the scratch worktree `E:/GitHub/.tpr-worktrees/wt-268` (the GLM patch at `b708e1e04`, before the orchestrator's comment-only edits): `:26.3:test --tests "buildcraft.robotics.*"` pass, `:26.3:runGameTestServer` exit 0. `fullTestSuite` was NOT run.
- Haiku `reviewer`: pass with nits. Taken: the `end()` javadoc and the changelog's "until it has arrived". Not yet decided: its other points, below.

## In progress

- `review_fast` group `issue-268-gate-20261206-205549-2aff` (shop26 + deepseek-flash, `implemented_by: glm`) on the uncommitted snapshot `fb604d511`, which predates the two nit fixes. Collect with `review_wait_group`; the notify hook delivers the finish at the next prompt.

## Next

1. Collect the gate, verify any medium or high by running it, fix, and re-gate the final sha.
2. Run `./gradlew fullTestSuite` on the final tree.
3. Decide the Haiku points still open:
   - a sleep that starts from an idle dock that is not home gives that dock up during the home flight (the recharge latch has no twin in `AIRobotGotoSleep`); not a regression;
   - the sleep's idle flight has no affordability rule (bounded: the powered fallback has the same shape);
   - a guess, unverified: a station removed and re-placed at the same index mid-trip could have the new dock's registry entry trimmed by the old object's release (`RobotRegistry` about line 610 against `JobClaim.StationByIndex`); the goto's visit latch shares the pattern.
4. The kept claim has no test: the unit mock cannot undock. Either write a game test (two robots, an idle charger, a live one appearing; use the `add-game-test` skill) or file it with `issues.sh add`.
5. Close with `issues.sh done 268` (or a follow-up commit carrying `Closes #268`), then remove the scratch worktree (`git worktree remove --force E:/GitHub/.tpr-worktrees/wt-268`).

## Uncommitted changes

None. Nothing is pushed.

---

# Handoff — 2026-11-22 (MinecraftForge port merged, nothing released)

`main` now carries MinecraftForge as a third loader: `26.3-forge`, `26.2-forge`, `26.1.2-forge`, `1.21.11-forge` and `1.21.1-forge`, each with the whole mod, server and client. There is no Forge build for 1.21.10 and there will not be one. `mod_version` is still 2026.5.0. Nothing was pushed, tagged or published. The user lifted the Forge hold on 2026-11-24 (`heldBack` in the gitignored `release/config/release.json` is empty), so 2026.5.0 ships Forge; `fullTestSuite` on Server1 at b4186a0c9 passed all 17 nodes that day.

The standing record is [forge-port.md](forge-port.md): toolchain, what each Forge line lacks and how it is served, every measured result. Issues #208, #209, #211, #212 and #213 close with the merge commit when it is pushed.

## What was verified

- `./gradlew fullTestSuite` on Server1: all 17 `nodeVerification` tasks green (at `d8400444c`; later commits touch only scripts and docs).
- Client smoke, full default batch on every Forge line: see "Client batches after the last line merged" in forge-port.md. Every scenario passed, five of them only on a rerun (bridge timeouts on a busy Server1).
- Networked multiplayer with the server on Server1 and two local clients: full cycles on 26.2, 26.1.2, 1.21.11 and 1.21.1 Forge (`scripts/smoke/multiplayer/mp.py`).
- `review_final` on the whole branch: one confirmed finding (the multiplayer rig's `stop`), fixed and re-reviewed.

## Decisions waiting for the user

- Whether and when Forge ships, and whether Forge shares NeoForge's update manifest.
- Server1's firewall has no rule for the Java 21 runtime, so the 1.21.x multiplayer servers are reached through an ssh tunnel (#238, the user's call, blocked by #214).
- `versions/1.21.1-forge/run` has no accepted EULA, so `:1.21.1-forge:runServer` was never run by hand (the game tests and the multiplayer rig cover the server).
- Two Forge defects worth reporting upstream are the user's to file: the 1.21.1 quick-play crash (#226) and the shaped-recipe network encoding on 26.3 (forge-port.md, Open).

## Open follow-ups

#216 to #232 were worked on branch `claude/issues-216-232-cffea1` (2026-11-22). Its remainders #230, #233, #235, #236 and #237 were closed on `claude/issues-230-233-235-237-652414` (2026-11-23); follow-ups filed there: #238 (Server1 firewall, the user's call), #239 (mp.py artifacts lock on a fresh worktree), #240 (place-task cube quad check), #242 (should refused harvests sleep PROTECTED?). #234 closed 2026-11-23 (creative tank-gauge clicks follow createFilledResult; NeoForge held bucket stacks fixed too); its offhand remainder is #241.

The gitignored release test matrix (`testing/config/runtimes.json`) now has all five Forge rows enabled with clients (edited on this machine after the merge; the release rig was not run with them). Server1 has no McDevBridge jar for `1.21.11-forge`; build it there before running that line's client batch remotely.

Nothing is in progress.
