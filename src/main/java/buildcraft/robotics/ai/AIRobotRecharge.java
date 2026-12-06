/**
 * Copyright (c) 2011-2017, SpaceToad and the BuildCraft Team
 * http://www.mod-buildcraft.com
 * <p/>
 * BuildCraft is distributed under the terms of the Minecraft Mod Public
 * License 1.0, or MMPL. Please check the contents of the license located in
 * http://www.mod-buildcraft.com/MMPL-1.0.txt
 */
package buildcraft.robotics.ai;

import net.minecraft.world.phys.Vec3;

import buildcraft.api.robots.AIRobot;
import buildcraft.api.robots.DockingStation;
import buildcraft.api.robots.IRobotAccess;
import buildcraft.robotics.IStationFilter;

/** Flies the robot to a power-providing station and recharges. Releases every resource lock first (the robot
 *  is going away), drops all motion, and terminates once the battery reaches the headroom threshold —
 *  {@code MAX_POWER - MAX_POWER/200} (Decision 3's re-pin-safe headroom, not 7.1.x's hard 500). A powered station
 *  it cannot reach is passed over for the next-nearest one (except from an idle charger, below). With no live charger in reach at all, a switched-off
 *  one ({@link DockingStation#isIdleCharger}, a limiter at its off level, #264) is somewhere to wait instead of a
 *  reason to work on and shut down for good: the robot heads for it and waits. While it holds charge to spare
 *  ({@link #IDLE_LEAVE_POWER}) it tries the live search again every {@link #IDLE_RETRY_TICKS}, and so moves to
 *  a live charger that has appeared; below that it stays where it is. A dock that can neither charge nor be
 *  waited on (an RF station closed by config) ends the recharge as a failure, unless the battery has already
 *  reached the threshold. */
public class AIRobotRecharge extends AIRobot implements StationOutcome {

    public AIRobotRecharge(IRobotAccess iRobot) {
        super(iRobot);
    }

    @Override
    public void start() {
        robot.releaseResources();
        robot.setDeltaMovement(Vec3.ZERO);

        DockingStation dock = robot.getDockingStation();
        if (!mustStayOnIdleCharger(dock)) {
            // A robot already on an idle charger (a recharge begun again after a load) is as safe there as one
            // at a retry, and looks no further than the nearest live charger either.
            searchForLiveCharger(dock == null || !dock.isIdleCharger());
        }
    }

    /** Whether the robot sits on an idle charger with too little charge to fly anywhere else: update() then
     *  waits there without a search. */
    private boolean mustStayOnIdleCharger(DockingStation dock) {
        return dock != null && dock.isIdleCharger() && robot.getPower() < IDLE_LEAVE_POWER;
    }

    /** The stations a robot can charge at. */
    static final IStationFilter POWERED = DockingStation::providesPower;

    /** The stations a robot can wait on for a charge: chargers whose pipe is switched off for now (#264). */
    static final IStationFilter IDLE = DockingStation::isIdleCharger;

    /** Ticks waited on an idle charger before the live search is tried again, so a live charger that appears is
     *  moved to without running the search every tick. */
    static final int IDLE_RETRY_TICKS = 200;

    /** The least charge a robot waiting on an idle charger leaves it with. A flight undocks the robot and drains
     *  it, and the main AI shuts a robot down for good the moment it is flat off a dock, so one with less than
     *  this stays where the wait costs nothing. The trip can fail, and then the robot flies back: at 0.3 MJ a tick
     *  and ten ticks a block, a straight flight at the full reach of a goto (~96 blocks) costs about 290 MJ each
     *  way, and a path search that finds nothing up to 300 MJ. Half the safety level (1,000 MJ) covers one such
     *  trip out and back with a failed search, with about 20 blocks each way to spare for a route that winds
     *  (the reach limits a path's weight, not its length), and a robot that spent it is under the floor and
     *  does not set off again; a retry tries the nearest live charger only, so one retry is one such trip, as
     *  long as the idle charger it left is still there to come back to. A longer
     *  winding route, or a flight given up part of the way (which has paid for the search that found the way
     *  out and pays for one back, a few MJ each in open air), can still cost more: that is the risk every low
     *  robot's recharge flight runs. */
    static final long IDLE_LEAVE_POWER = IRobotAccess.SAFETY_POWER / 2;

    private boolean stationUnavailable;

    /** Which filter the running search-and-goto uses: false for the live search ({@link #POWERED}), true for the
     *  idle fallback ({@link #IDLE}). The two delegates are the same class, so this is the only way to tell which
     *  one ended. */
    private boolean idleSearch;

    /** Ticks spent waiting on an idle charger since the last live search. */
    private int idleWaitTicks;

    @Override
    public long getPowerCost() {
        return 0;
    }

    @Override
    public void update() {
        if (robot.getPower() >= IRobotAccess.MAX_POWER - IRobotAccess.MAX_POWER / 200) {
            terminate();
            return;
        }
        DockingStation dock = robot.getDockingStation();
        // This only runs once no delegate holds the robot (AIRobot.cycle calls update() on an AI with no
        // delegate), so it cannot fire while a search-and-goto is still flying there.
        if (dock == null) {
            // Every trip that ends well ends docked, so this is a robot whose station was taken from under it
            // (removed: the registry undocks whoever sat on it). It is charging nowhere: fail, and let
            // AIRobotMain search again, rather than hold it here for good. Whatever an earlier search of this
            // recharge said about a station being busy or out of reach is not about this.
            stationUnavailable = false;
            setSuccess(false);
            terminate();
            return;
        }
        if (dock.providesPower()) {
            // Still charging.
            idleWaitTicks = 0;
            return;
        }
        if (dock.isIdleCharger()) {
            // The pipe under this charger is switched off (a limiter at its off level, #264): wait rather than
            // fail the recharge and work on until the robot shuts down for good, but look for a live charger
            // that has appeared every IDLE_RETRY_TICKS. A retry that finds no live station
            // does not move the robot, and the idle fallback that follows picks the station it sits on at once
            // (AIRobotSearchStation). A retry that finds one undocks the robot to fly there; if that fails, on the
            // spot or part of the way, the idle fallback docks it again from wherever it is, so the retry is
            // made only with charge to spare (IDLE_LEAVE_POWER).
            if (++idleWaitTicks >= IDLE_RETRY_TICKS) {
                idleWaitTicks = 0;
                if (!mustStayOnIdleCharger(dock)) {
                    // The nearest live charger only: the floor pays for one failed trip, and a tour of every
                    // live charger the robot cannot reach would run it flat off its dock.
                    searchForLiveCharger(false);
                }
            }
            return;
        }
        // A dock that can neither charge nor be waited on (an RF station closed by config): the robot is sitting
        // on a station that exists but cannot be used now, which is exactly what stationUnavailable says.
        stationUnavailable = true;
        setSuccess(false);
        terminate();
    }

    /** Sends the robot to the nearest live charger, and on a failed flight to the next-nearest one (not 7.1.x's
     *  nearest only: a goto is capped at ~96 blocks, so a robot that wandered further than that from the nearest
     *  one would shut down with another in reach). A robot that leaves an idle charger to look is safe where
     *  it is, so it tries the nearest only ({@code tryEveryStation} false). */
    private void searchForLiveCharger(boolean tryEveryStation) {
        idleSearch = false;
        startDelegateAI(new AIRobotSearchAndGotoStation(robot, POWERED, null, tryEveryStation));
    }

    @Override
    public void delegateAIEnded(AIRobot ai) {
        if (ai instanceof AIRobotSearchAndGotoStation) {
            if (!ai.success()) {
                if (!idleSearch) {
                    // No live charger anywhere in reach: an idle charger is somewhere to wait rather than a
                    // reason to work on and die (#264). A robot still docked on one is picked at once and stays
                    // exactly where it is; one that a failed retry undocked flies back to the nearest.
                    idleSearch = true;
                    // Kept across the idle search: a live charger that exists but was busy or out of reach is
                    // still the reason, should the idle search find nothing either.
                    stationUnavailable = StationOutcome.unavailable(ai);
                    startDelegateAI(new AIRobotSearchAndGotoStation(robot, IDLE, null, true));
                    return;
                }
                stationUnavailable |= StationOutcome.unavailable(ai);
                setSuccess(false);
                terminate();
            }
        }
    }

    @Override
    public boolean stationUnavailable() {
        return stationUnavailable;
    }
}
