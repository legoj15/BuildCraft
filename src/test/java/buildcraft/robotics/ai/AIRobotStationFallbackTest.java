/*
 * Copyright (c) 2026 the BuildCraftUnofficial contributors
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics.ai;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;

import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.phys.Vec3;

import buildcraft.api.robots.AIRobot;
import buildcraft.api.robots.DockingStation;
import buildcraft.api.robots.IRobotAccess;
import buildcraft.api.statements.StatementSlot;
import buildcraft.robotics.entity.RobotSleepReason;

/** A robot that cannot reach the nearest powered station must try the next one. A goto is capped (the A* weight prune
 *  and the expansion budget keep a path within ~96 blocks), so a robot that wandered further than that from the
 *  nearest powered station used to fail its recharge outright and shut down where it stood, even with another
 *  powered station in reach; going to sleep likewise gave up when home was out of reach. Both now try the powered
 *  stations in order of distance until one flight succeeds.
 *
 *  <p>Every goto here but those to an idle charger fails at once: the registry resolves no station ({@code getStation} is null, so
 *  {@link AIRobotGotoStation} ends unsuccessful in {@code start()}), and records each station asked for, so the
 *  order of the attempts is what is observed. */
public class AIRobotStationFallbackTest {

    private static final BlockPos HOME = new BlockPos(5, 64, 0);
    private static final BlockPos NEAR = new BlockPos(10, 64, 0);
    private static final BlockPos FAR = new BlockPos(40, 64, 0);

    private final MockRobotAccess robot = new MockRobotAccess();
    private final List<BlockPos> asked = new ArrayList<>();
    private final List<DockingStation> stations = List.of(new Station(FAR, true), new Station(NEAR, true));

    {
        robot.setPosition(new Vec3(0.5, 64.5, 0.5));
        robot.setRegistry(new MockRobotAccess.InertRobotRegistry() {
            @Override
            public Collection<DockingStation> getStations() {
                return stations;
            }

            @Override
            public DockingStation getStation(BlockPos pos, Direction side) {
                asked.add(pos);
                return null; // unreachable: the goto fails
            }
        });
    }

    @Test
    public void rechargeTriesTheNextPoweredStationWhenTheNearestCannotBeReached() {
        Parent parent = new Parent(robot);
        AIRobotRecharge recharge = new AIRobotRecharge(robot);

        parent.startDelegateAI(recharge);

        Assertions.assertEquals(List.of(NEAR, FAR), asked,
                "the recharge tries every powered station, nearest first, until one flight succeeds");
        Assertions.assertSame(recharge, parent.ended, "with none reachable it gives up");
        Assertions.assertFalse(recharge.success());
    }

    /** No powered station anywhere and one idle charger (#264): the recharge heads for the idle charger and
     *  does not fail. A switched-off charger is somewhere to wait, never a reason to work on and die. The robot
     *  starts docked on it, as one that was charging there when the limiter was switched off is; that is also
     *  what makes the fallback pick it without a flight (AIRobotSearchStation takes the dock at once), so this
     *  registry resolves the station the way a real one would. */
    @Test
    public void rechargeFallsBackToTheIdleChargerWhenNoPoweredStationExists() {
        robot.getBattery().setStored(IRobotAccess.MAX_POWER / 2); // below the headroom line
        Station idle = new Station(NEAR, false, true);
        robot.setDockingStation(idle);
        robot.setRegistry(new MockRobotAccess.InertRobotRegistry() {
            @Override
            public Collection<DockingStation> getStations() {
                return List.of(idle);
            }

            @Override
            public DockingStation getStation(BlockPos pos, Direction side) {
                asked.add(pos);
                return idle.getPos().equals(pos) && idle.side() == side ? idle : null;
            }
        });
        Parent parent = new Parent(robot);
        AIRobotRecharge recharge = new AIRobotRecharge(robot);

        parent.startDelegateAI(recharge);

        Assertions.assertEquals(List.of(NEAR), asked, "the live search empty, the recharge heads for the idle charger");
        Assertions.assertNull(parent.ended, "and does not fail: it waits on the idle charger");
        Assertions.assertSame(recharge, parent.getDelegateAI(), "the recharge is still the running AI");
        Assertions.assertSame(idle, robot.getDockingStation(), "and the robot is still docked on the idle charger");
    }

    /** A robot waiting on an idle charger sets off only for a live charger it can afford the trip to (#267):
     *  the trip undocks it and drains it, and the main AI shuts a robot down for good the moment it is flat
     *  off a dock, so the decision is made per station, from its distance, inside the search — before anything
     *  undocks the robot. Just under the price of the nearest live charger, no live station is tried across
     *  retries and the recharge goes on waiting; at that price the nearest one is tried, and no other. A robot
     *  that can afford the nearest live charger but not a farther one never tries the farther one after the
     *  nearest fails: one retry is one trip. */
    @Test
    public void aRobotOnAnIdleChargerSetsOffOnlyForALiveChargerItCanAfford() {
        Station idle = new Station(HOME, false, true);
        robot.setDockingStation(idle);
        // The two powered stations stay listed and unreachable; the idle one resolves, as a real one would.
        robot.setRegistry(new MockRobotAccess.InertRobotRegistry() {
            @Override
            public Collection<DockingStation> getStations() {
                return List.of(stations.get(0), stations.get(1), idle);
            }

            @Override
            public DockingStation getStation(BlockPos pos, Direction side) {
                if (idle.getPos().equals(pos) && idle.side() == side) {
                    return idle;
                }
                asked.add(pos);
                return null;
            }
        });

        // The trip prices come from the affordability constants, through the same helper the recharge asks.
        long nearTrip = AIRobotRecharge.affordableTripPower(robot.position(), NEAR);
        long farTrip = AIRobotRecharge.affordableTripPower(robot.position(), FAR);
        Assertions.assertTrue(nearTrip < farTrip,
                "the farther charger is the dearer trip, or the steps below show nothing");

        robot.getBattery().setStored(nearTrip - 1);
        Parent parent = new Parent(robot);
        AIRobotRecharge recharge = new AIRobotRecharge(robot);
        parent.startDelegateAI(recharge);
        for (int i = 0; i < 2 * AIRobotRecharge.IDLE_RETRY_TICKS + 2; i++) {
            recharge.update();
        }

        Assertions.assertTrue(asked.isEmpty(),
                "every live charger is past what this charge covers: none is tried, got " + asked);
        Assertions.assertNull(parent.ended, "and the recharge goes on waiting on the idle charger");
        Assertions.assertSame(idle, robot.getDockingStation(), "docked where it was");

        robot.getBattery().setStored(nearTrip);
        for (int i = 0; i < AIRobotRecharge.IDLE_RETRY_TICKS + 1; i++) {
            recharge.update();
        }

        Assertions.assertEquals(List.of(NEAR), asked,
                "a live charger the charge covers the trip to is tried, alone");
        Assertions.assertNull(parent.ended, "and the failed retry leaves the recharge waiting");
        // This goto fails before it undocks; in the world a failed flight undocks the robot and the idle
        // fallback docks it again, which a game test would have to show.
        Assertions.assertSame(idle, robot.getDockingStation(), "on the idle charger");

        // Enough for the near trip, one short of the far one: the far live charger is passed over, even after
        // the near one fails.
        asked.clear();
        robot.getBattery().setStored(farTrip - 1);
        for (int i = 0; i < AIRobotRecharge.IDLE_RETRY_TICKS + 1; i++) {
            recharge.update();
        }

        Assertions.assertEquals(List.of(NEAR), asked,
                "the nearest live charger alone again: one it cannot afford is never tried");
        Assertions.assertNull(parent.ended, "and the recharge is still waiting on the idle charger");
        Assertions.assertSame(idle, robot.getDockingStation(), "still on the idle charger");

        // Enough for either trip: the far live charger is still not tried after the near one fails. One retry
        // is one trip, because a tour of live chargers the robot cannot reach is paid for off its dock.
        asked.clear();
        robot.getBattery().setStored(farTrip);
        for (int i = 0; i < AIRobotRecharge.IDLE_RETRY_TICKS + 1; i++) {
            recharge.update();
        }

        Assertions.assertEquals(List.of(NEAR), asked,
                "the nearest live charger alone, though the charge covers the next one too");
        Assertions.assertNull(parent.ended, "and the recharge is still waiting");
    }

    /** A live charger past the reach of a flight is not set off for, whatever the charge: the flight would undock
     *  the robot, fail at once and dock it again, giving up its dock for nothing. */
    @Test
    public void aRobotOnAnIdleChargerDoesNotSetOffForALiveChargerPastAFlightsReach() {
        Station idle = new Station(HOME, false, true);
        BlockPos beyond = new BlockPos(AIRobotGotoBlock.FLIGHT_REACH + 20, 64, 0);
        Station outOfReach = new Station(beyond, true);
        robot.setDockingStation(idle);
        robot.setRegistry(new MockRobotAccess.InertRobotRegistry() {
            @Override
            public Collection<DockingStation> getStations() {
                return List.of(outOfReach, idle);
            }

            @Override
            public DockingStation getStation(BlockPos pos, Direction side) {
                if (idle.getPos().equals(pos) && idle.side() == side) {
                    return idle;
                }
                asked.add(pos);
                return null;
            }
        });
        robot.getBattery().setStored(AIRobotRecharge.affordableTripPower(robot.position(), beyond));
        Parent parent = new Parent(robot);
        AIRobotRecharge recharge = new AIRobotRecharge(robot);
        parent.startDelegateAI(recharge);
        for (int i = 0; i < AIRobotRecharge.IDLE_RETRY_TICKS + 1; i++) {
            recharge.update();
        }

        Assertions.assertTrue(asked.isEmpty(), "a charger no flight can reach is not tried, got " + asked);
        Assertions.assertNull(parent.ended, "and the recharge goes on waiting");
    }

    /** A recharge that starts on an idle charger (after a load, say) applies the same rule as a retry (#267):
     *  it looks no further than the nearest live charger, and sets off only when the charge covers the trip. */
    @Test
    public void aRechargeStartedOnAnIdleChargerTriesTheNearestLiveChargerItCanAfford() {
        Station idle = new Station(HOME, false, true);
        robot.setDockingStation(idle);
        robot.setRegistry(new MockRobotAccess.InertRobotRegistry() {
            @Override
            public Collection<DockingStation> getStations() {
                return List.of(stations.get(0), stations.get(1), idle);
            }

            @Override
            public DockingStation getStation(BlockPos pos, Direction side) {
                if (idle.getPos().equals(pos) && idle.side() == side) {
                    return idle;
                }
                asked.add(pos);
                return null;
            }
        });
        long nearTrip = AIRobotRecharge.affordableTripPower(robot.position(), NEAR);
        long farTrip = AIRobotRecharge.affordableTripPower(robot.position(), FAR);

        robot.getBattery().setStored(nearTrip - 1);
        Parent parent = new Parent(robot);
        parent.startDelegateAI(new AIRobotRecharge(robot));

        Assertions.assertTrue(asked.isEmpty(),
                "no live charger within reach of this charge: the start searches and stays put, got " + asked);
        Assertions.assertNull(parent.ended, "and the recharge waits on the idle charger");
        Assertions.assertSame(idle, robot.getDockingStation(), "docked where it was");

        // Enough for the near trip, one short of the far one.
        asked.clear();
        robot.getBattery().setStored(farTrip - 1);
        parent = new Parent(robot);
        parent.startDelegateAI(new AIRobotRecharge(robot));

        Assertions.assertEquals(List.of(NEAR), asked,
                "the nearest live charger the charge covers is tried, alone; one it cannot afford is not");
        Assertions.assertNull(parent.ended, "and the recharge waits on the idle charger");
    }

    @Test
    public void goingToSleepFallsBackToThePoweredStationsWhenHomeCannotBeReached() {
        robot.setLinkedStation(new Station(HOME, false));
        Parent parent = new Parent(robot);

        parent.startDelegateAI(new AIRobotGotoSleep(robot, RobotSleepReason.NO_WORK));

        Assertions.assertEquals(List.of(HOME, NEAR, FAR), asked,
                "home first, then every powered station nearest first");
        Assertions.assertTrue(parent.getActiveAI() instanceof AIRobotSleep,
                "with none reachable the robot still sleeps where it is, got " + parent.getActiveAI());
    }

    /** A robot that cannot get home and finds no powered station in reach either still tries an idle charger
     *  before it sleeps (#264, #268): docked on a switched-off charger it is charged the moment the pipe is
     *  switched back on, which beats draining its battery in mid-air. */
    @Test
    public void goingToSleepFallsBackToAnIdleChargerWhenNoPoweredStationCanBeReached() {
        BlockPos idlePos = new BlockPos(20, 64, 0);
        Station idle = new Station(idlePos, false, true);
        robot.setRegistry(new MockRobotAccess.InertRobotRegistry() {
            @Override
            public Collection<DockingStation> getStations() {
                return List.of(stations.get(0), stations.get(1), idle);
            }

            @Override
            public DockingStation getStation(BlockPos pos, Direction side) {
                asked.add(pos);
                return null; // unreachable: the goto fails
            }
        });
        robot.setLinkedStation(new Station(HOME, false));
        Parent parent = new Parent(robot);

        parent.startDelegateAI(new AIRobotGotoSleep(robot, RobotSleepReason.NO_WORK));

        Assertions.assertEquals(List.of(HOME, NEAR, FAR, idlePos), asked,
                "home first, then every powered station nearest first, then the idle charger");
        Assertions.assertTrue(parent.getActiveAI() instanceof AIRobotSleep,
                "with nothing reachable at all the robot still sleeps, got " + parent.getActiveAI());
    }

    @Test
    public void aRobotWithNoHomeStillSleepsWhereItIs() {
        Parent parent = new Parent(robot);

        parent.startDelegateAI(new AIRobotGotoSleep(robot, RobotSleepReason.NO_WORK));

        Assertions.assertTrue(asked.isEmpty(), "a homeless robot does not go looking for stations to sleep at");
        Assertions.assertTrue(parent.getActiveAI() instanceof AIRobotSleep, "it sleeps in place, as in 7.1.x");
    }

    private static final class Station extends DockingStation {
        private final boolean powered;
        private final boolean idle;

        Station(BlockPos pos, boolean powered) {
            this(pos, powered, false);
        }

        Station(BlockPos pos, boolean powered, boolean idle) {
            super(pos, Direction.UP);
            this.powered = powered;
            this.idle = idle;
        }

        @Override
        public boolean providesPower() {
            return powered;
        }

        @Override
        public boolean isIdleCharger() {
            return idle;
        }

        @Override
        public Iterable<StatementSlot> getActiveActions() {
            return Collections.emptyList();
        }
    }

    private static final class Parent extends AIRobot {
        AIRobot ended;

        Parent(IRobotAccess robot) {
            super(robot);
        }

        @Override
        public void delegateAIEnded(AIRobot ai) {
            ended = ai;
        }
    }
}
