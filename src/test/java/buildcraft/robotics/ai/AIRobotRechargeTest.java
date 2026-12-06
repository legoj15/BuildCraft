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
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertFalse(recharge.ended, "a half-charged robot keeps charging");
    }

    @Test
    public void theThresholdIsExactlyTheBatteryProportion() {
        // At the current pin MAX_POWER/200 is 50 MJ = 500 RF at the 1 MJ = 10 RF bridge — numerically the
        // SAME as 7.1.x's hard 500, so the distinction is the derivation, not the number: the proportion
        // scales if MAX_POWER is ever re-pinned, where a literal would not. Pin the exact threshold
        // behaviourally (the two tests above only bound it to (MAX_POWER/2, MAX_POWER]).
        long threshold = IRobotAccess.MAX_POWER - IRobotAccess.MAX_POWER / 200;

        robot.getBattery().setStored(threshold - 1);
        TrackedRecharge justBelow = new TrackedRecharge(robot);
        justBelow.update();
        Assertions.assertFalse(justBelow.ended, "one unit below the threshold keeps charging");

        robot.getBattery().setStored(threshold);
        TrackedRecharge at = new TrackedRecharge(robot);
        at.update();
        Assertions.assertTrue(at.ended, "at the threshold the recharge terminates");
    }

    /** #264: a robot already docked and charging when the limiter under its station is switched off must not sit
     *  there forever -- the recharge ends as a failure, so AIRobotMain backs off and searches for another
     *  charger instead of waiting on a station that can no longer deliver. */
    @Test
    public void aDockThatStopsProvidingPowerEndsTheRechargeUnsuccessfully() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER / 2); // below the headroom line, so it would wait
        ChargingStationStub dock = new ChargingStationStub();
        dock.providesPower = false; // the limiter under the station is at its off level
        robot.setDockingStation(dock);
        TrackedRecharge recharge = new TrackedRecharge(robot);

        recharge.update();

        Assertions.assertTrue(recharge.ended,
                "a docked robot whose station no longer provides power gives up rather than wait there forever");
        Assertions.assertFalse(recharge.success(),
                "...and reports the recharge as failed, so AIRobotMain backs off and searches again");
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
    }

    /** A docking station the test can switch the charger off under, as a limiter pipe at its off level is. */
    private static class ChargingStationStub extends DockingStation {
        boolean providesPower = true;

        @Override
        public Iterable<buildcraft.api.statements.StatementSlot> getActiveActions() {
            return java.util.Collections.emptyList();
        }

        @Override
        public boolean providesPower() {
            return providesPower;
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
