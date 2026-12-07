/*
 * Copyright (c) 2026 the BuildCraftUnofficial contributors
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics.ai;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import buildcraft.api.robots.AIRobot;
import buildcraft.api.robots.DockingStation;
import buildcraft.api.robots.IRobotAccess;

/** {@link AIRobotRecharge} completes once the battery reaches the re-pin-safe headroom — Decision 3's
 *  {@code MAX_POWER - MAX_POWER/200}, not 7.1.x's hard 500. Termination is observed through a subclass that
 *  records {@code end()}. */
public class AIRobotRechargeTest {

    private final MockRobotAccess robot = new MockRobotAccess();

    @Test
    public void terminatesAtTheHeadroomThreshold() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER); // full — past the headroom line
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertTrue(recharge.ended, "a robot at full charge has nowhere left to store, so it terminates");
    }

    @Test
    public void doesNotTerminateBelowTheThreshold() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER / 2); // safely below the headroom line
        robot.setDockingStation(new ChargingStationStub());
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertFalse(recharge.ended, "a half-charged robot keeps charging");
    }

    /** A robot whose station was taken from under it (the station removed: the registry undocks whoever sat on it)
     *  is charging nowhere. The recharge ends as a failure, so the main AI searches again; waiting on would hold
     *  it idle in mid-air for good. */
    @Test
    public void aRobotLeftWithNoDockFailsTheRecharge() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER / 2);
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertTrue(recharge.ended, "no dock and no flight under way: nothing to wait for");
        Assertions.assertFalse(recharge.success());
    }

    @Test
    public void theThresholdIsExactlyTheBatteryProportion() {
        // At the current pin MAX_POWER/200 is 50 MJ = 500 RF at the 1 MJ = 10 RF bridge — numerically the
        // SAME as 7.1.x's hard 500, so the distinction is the derivation, not the number: the proportion
        // scales if MAX_POWER is ever re-pinned, where a literal would not. Pin the exact threshold
        // behaviourally (the two tests above only bound it to (MAX_POWER/2, MAX_POWER]).
        long threshold = IRobotAccess.MAX_POWER - IRobotAccess.MAX_POWER / 200;

        robot.setDockingStation(new ChargingStationStub());
        robot.getBattery().setStored(threshold - 1);
        TrackedRecharge justBelow = new TrackedRecharge(robot);
        justBelow.update();
        Assertions.assertFalse(justBelow.ended, "one unit below the threshold keeps charging");

        robot.getBattery().setStored(threshold);
        TrackedRecharge at = new TrackedRecharge(robot);
        at.update();
        Assertions.assertTrue(at.ended, "at the threshold the recharge terminates");
    }

    /** #264 follow-up: a switched-off charger is somewhere to wait, never a reason to work on and die. A
     *  below-threshold robot docked on an idle charger keeps waiting there; the live search is retried only
     *  every {@code AIRobotRecharge.IDLE_RETRY_TICKS}, so a single update() before that interval starts
     *  nothing. */
    @Test
    public void anIdleChargerIsWaitedOnRatherThanFailed() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER / 2); // below the headroom line, so it would wait
        ChargingStationStub dock = new ChargingStationStub();
        dock.providesPower = false; // the limiter under the station is at its off level...
        dock.idleCharger = true; // ...but the station charges again the moment the pipe comes back on
        robot.setDockingStation(dock);
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertFalse(recharge.ended,
                "a robot with no live charger waits docked on the switched-off one instead of giving up");
        Assertions.assertTrue(recharge.success(), "and nothing about it failed");
        Assertions.assertTrue(recharge.isWaitingOnIdleCharger(),
                "and the goggles label reads it as waiting for power, not charging");
    }

    /** The dock that is neither: a station that can no longer charge and is no idle charger either (an RF
     *  station closed by config). The recharge fails there as before idle chargers existed, and the station
     *  counts as one that exists but cannot be used now. */
    @Test
    public void aDockThatIsNeitherALiveNorAnIdleChargerFailsTheRecharge() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER / 2); // below the headroom line
        ChargingStationStub dock = new ChargingStationStub();
        dock.providesPower = false; // and idleCharger left false: there is nothing to wait for here
        robot.setDockingStation(dock);
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertTrue(recharge.ended,
                "a docked robot whose station can neither charge nor be waited on gives up");
        Assertions.assertFalse(recharge.success(),
                "...and reports the recharge as failed, so AIRobotMain backs off and searches again");
        Assertions.assertTrue(StationOutcome.unavailable(recharge),
                "...and reports the station as one that exists but cannot be used now");
    }

    /** A robot that has filled up has recharged, whatever its dock says by then: the battery is asked first. */
    @Test
    public void aFullRobotOnADockThatStoppedProvidingPowerStillSucceeds() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER);
        ChargingStationStub dock = new ChargingStationStub();
        dock.providesPower = false;
        robot.setDockingStation(dock);
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertTrue(recharge.ended, "a full robot ends the recharge");
        Assertions.assertTrue(recharge.success(), "...as a success, though the dock no longer provides power");
    }

    /** The control for the test above: at the same low charge, a dock that still provides power keeps waiting. */
    @Test
    public void aDockThatStillProvidesPowerKeepsWaiting() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER / 2);
        robot.setDockingStation(new ChargingStationStub());
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertFalse(recharge.ended, "a robot still charging at a powered dock keeps waiting");
        Assertions.assertTrue(recharge.success(), "and nothing about it failed");
        Assertions.assertFalse(recharge.isWaitingOnIdleCharger(),
                "a robot at a live dock is charging, not waiting for power");
    }

    /** A docking station the test can switch the charger off under, as a limiter pipe at its off level is. */
    private static class ChargingStationStub extends DockingStation {
        boolean providesPower = true;
        boolean idleCharger;

        @Override
        public Iterable<buildcraft.api.statements.StatementSlot> getActiveActions() {
            return java.util.Collections.emptyList();
        }

        @Override
        public boolean providesPower() {
            return providesPower;
        }

        @Override
        public boolean isIdleCharger() {
            return idleCharger;
        }
    }

    /** Records termination through {@code end()}. */
    private static class TrackedRecharge extends AIRobotRecharge {
        boolean ended;

        TrackedRecharge(IRobotAccess robot) {
            super(robot);
        }

        @Override
        public void end() {
            ended = true;
        }
    }
}
