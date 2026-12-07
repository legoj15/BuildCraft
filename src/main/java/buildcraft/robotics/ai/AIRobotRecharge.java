/**
 * Copyright (c) 2011-2017, SpaceToad and the BuildCraft Team
 * http://www.mod-buildcraft.com
 * <p/>
 * BuildCraft is distributed under the terms of the Minecraft Mod Public
 * License 1.0, or MMPL. Please check the contents of the license located in
 * http://www.mod-buildcraft.com/MMPL-1.0.txt
 */
package buildcraft.robotics.ai;

import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;

import buildcraft.api.mj.MjAPI;
import buildcraft.api.robots.AIRobot;
import buildcraft.api.robots.DockingStation;
import buildcraft.api.robots.IRobotAccess;
import buildcraft.robotics.IStationFilter;
import buildcraft.robotics.JobClaim;
import buildcraft.robotics.StationIndex;

/** Flies the robot to a power-providing station and recharges. Releases every resource lock first (the robot
 *  is going away), drops all motion, and terminates once the battery reaches the headroom threshold —
 *  {@code MAX_POWER - MAX_POWER/200} (Decision 3's re-pin-safe headroom, not 7.1.x's hard 500). A powered station
 *  it cannot reach is passed over for the next-nearest one (except from an idle charger, below). With no live
 *  charger in reach at all, a switched-off one ({@link DockingStation#isIdleCharger}, a limiter at its off
 *  level, #264) is somewhere to wait instead of a reason to work on and shut down for good: the robot heads for
 *  it and waits, and tries the live search again every {@link #IDLE_RETRY_TICKS}. From that wait it sets off
 *  only for a live charger it can afford the trip to, however low its charge is (#267): the search itself is a
 *  sweep of the registry that moves nothing, so it always runs, and the charge decides per station, from its
 *  distance, whether the trip is made. The dock such a trip leaves stays claimed for the robot until the trip
 *  is over (#268), so a flight that fails has that dock to come back to. A dock that can neither
 *  charge nor be waited on (an RF station closed by config) ends the recharge as a failure, unless the battery
 *  has already reached the threshold. */
public class AIRobotRecharge extends AIRobot implements StationOutcome {

    public AIRobotRecharge(IRobotAccess iRobot) {
        super(iRobot);
    }

    @Override
    public void start() {
        robot.releaseResources();
        robot.setDeltaMovement(Vec3.ZERO);

        DockingStation dock = robot.getDockingStation();
        // A robot already on an idle charger (a recharge begun again after a load) is as safe there as one
        // at a retry, and can afford no more of a trip than one at a retry either.
        searchForLiveCharger(dock != null && dock.isIdleCharger());
    }

    /** The stations a robot can charge at. */
    static final IStationFilter POWERED = DockingStation::providesPower;

    /** The stations a robot can wait on for a charge: chargers whose pipe is switched off for now (#264). */
    static final IStationFilter IDLE = DockingStation::isIdleCharger;

    /** Ticks waited on an idle charger before the live search is tried again, so a live charger that appears is
     *  moved to without running the search every tick. */
    static final int IDLE_RETRY_TICKS = 200;

    /** What a flight costs per block travelled: flying draws 0.3 MJ a tick at ten ticks a block. */
    static final long FLIGHT_POWER_PER_BLOCK = 3 * MjAPI.MJ;

    /** What a path search that finds nothing can cost before the robot gives up on it. */
    static final long FAILED_SEARCH_POWER = 300 * MjAPI.MJ;

    /** What the flights out and back cost per block of straight-line distance, with a quarter extra for a route
     *  that winds (the reach limits a path's weight, not its length). */
    static final long ROUND_TRIP_POWER_PER_BLOCK = FLIGHT_POWER_PER_BLOCK * 2 * 5 / 4;

    private boolean stationUnavailable;

    /** Which filter the running search-and-goto uses: false for the live search ({@link #POWERED}), true for the
     *  idle fallback ({@link #IDLE}). The two delegates are the same class, so this is the only way to tell which
     *  one ended. */
    private boolean idleSearch;

    /** Whether the running live search-and-goto is gated by the trip rule of {@link #canAffordTripTo}, as it is
     *  while the robot waits on an idle charger. That search's own report of why it failed answers the same
     *  gated question, so a live charger that exists but is too far to afford comes out of it as "none"; where
     *  the plain existence question is wanted, {@link #POWERED} is asked instead. */
    private boolean affordabilityGated;

    /** Whether the robot last sat docked on an idle charger this recharge is waiting out (#266), as the goggles
     *  label tells a wait from a charge. Maintained by update() from the dock the robot sits on, because the
     *  status deriver must stay pure and a station's {@code isIdleCharger()} resolves its pipe, which is a side
     *  effect. Not saved: a recharge is never read back from a save. */
    private boolean waitingOnIdleCharger;

    /** Ticks spent waiting on an idle charger since the last live search. */
    private int idleWaitTicks;

    /** The dock a live-charger trip leaves behind, held for this robot until the trip is over (#268): without it
     *  another robot could take the idle dock while the flight is out, and a failed trip's idle fallback would
     *  have to find another idle charger the trip's charge rule ({@link #canAffordTripTo}) never budgeted for.
     *  Given back once the robot is docked again or the recharge ends. Not saved: a recharge is never read back
     *  from a save. */
    private final JobClaim<StationIndex> leftDock = JobClaim.station(robot, JobClaim.OnReload.FORGET);

    @Override
    public long getPowerCost() {
        return 0;
    }

    /** Whether the robot is waiting this recharge out on an idle charger. The status deriver also checks the
     *  delegate chain before calling this a wait, so a retry flight in progress still reads as charging. */
    public boolean isWaitingOnIdleCharger() {
        return waitingOnIdleCharger;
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
        // Docked again, so the dock the last trip left is not this recharge's to hold any more (#268). Back on
        // the station left, the release changes nothing: DockingStation.canRelease is false for the robot's
        // dock, and a claim the robot held before this latch took one (its home) is never given back by it.
        // Docked on another station, the one left goes free.
        leftDock.release();
        if (dock.providesPower()) {
            // Still charging.
            waitingOnIdleCharger = false;
            idleWaitTicks = 0;
            return;
        }
        if (dock.isIdleCharger()) {
            // The pipe under this charger is switched off (a limiter at its off level, #264): wait rather than
            // fail the recharge and work on until the robot shuts down for good, but look for a live charger
            // that has appeared every IDLE_RETRY_TICKS. The search is a sweep of the registry that moves
            // nothing and costs nothing, so it runs however low the robot is (#267); what the charge decides
            // is the trip, per station, inside the search — before anything undocks the robot. A retry that
            // finds nothing affordable does not move the robot, and the idle fallback that follows picks the
            // station it sits on at once (AIRobotSearchStation). A retry that finds one undocks the robot to
            // fly there, and the dock left stays claimed for the robot until the trip ends (#268); if that
            // trip fails, on the spot or part of the way, the idle fallback has that dock to come back to (or a
            // nearer idle one), which is why the trip is made only on charge that covers getting back.
            waitingOnIdleCharger = true;
            if (++idleWaitTicks >= IDLE_RETRY_TICKS) {
                idleWaitTicks = 0;
                searchForLiveCharger(true);
            }
            return;
        }
        // A dock that can neither charge nor be waited on (an RF station closed by config): the robot is sitting
        // on a station that exists but cannot be used now, which is exactly what stationUnavailable says.
        stationUnavailable = true;
        setSuccess(false);
        terminate();
    }

    /** Gives back the claim on the dock a trip left behind: {@code end()} runs on both terminate and abort, so a
     *  recharge that fails or is aborted never keeps it (#268). Usually a no-op for a docked robot, since
     *  update() released it already; not when the recharge ends on the charge threshold before that release. */
    @Override
    public void end() {
        leftDock.release();
    }

    /** Sends the robot to the nearest live charger, and on a failed flight to the next-nearest one (not 7.1.x's
     *  nearest only: a goto is capped at ~96 blocks, so a robot that wandered further than that from the nearest
     *  one would shut down with another in reach). A robot that leaves an idle charger to look is safe where
     *  it is, so it tries the nearest only ({@code tryEveryStation} false), and (#267) only one it can afford
     *  the trip to: a flight undocks the robot and drains it, and the main AI shuts a robot down for good the
     *  moment it is flat off a dock. A robot not on an idle charger has nothing safe to stay on, so it tries
     *  every live station with no affordability rule. */
    private void searchForLiveCharger(boolean fromIdleCharger) {
        idleSearch = false;
        affordabilityGated = fromIdleCharger;
        // The dock this trip leaves, if it leaves one: remembered before anything undocks the robot.
        DockingStation left = fromIdleCharger ? robot.getDockingStation() : null;
        IStationFilter live = fromIdleCharger
                ? station -> station.providesPower() && canAffordTripTo(station)
                : POWERED;
        startDelegateAI(new AIRobotSearchAndGotoStation(robot, live, null, !fromIdleCharger));
        // startDelegateAI runs the delegate chain's start() before it returns, and AIRobotGotoBlock.start()
        // undocks the robot, so the dock it left is free right now. Nothing runs between that undock and this
        // line, so no other robot can get in; the claim holds the dock for this robot until the trip is over
        // (#268). The undock guard is what keeps a test's mock robot (never an undocking one) away from the
        // station claimer's cast to the entity.
        if (left != null && robot.getDockingStation() == null && left.index() != null && left.side() != null) {
            leftDock.claim(new StationIndex(left));
        }
    }

    /** Whether the robot's charge covers a trip to {@code station}: a path search that finds nothing, the flight
     *  out, and the flight back to the idle charger it leaves. A station past the reach of a flight is no trip at
     *  all: that flight undocks the robot, fails at once and leaves the idle fallback to dock it again. */
    private boolean canAffordTripTo(DockingStation station) {
        // Measured to the cell the flight is flown to, one out from the station's face.
        BlockPos approach = AIRobotGotoStation.approachCell(station.getPos(), station.side(), false);
        return AIRobotGotoBlock.withinFlightReach(robot.blockPosition(), approach)
                && robot.getPower() >= affordableTripPower(robot.position(), station.getPos());
    }

    /** The least charge a trip from {@code from} to a charger at {@code to} is made on: {@link
     *  #FAILED_SEARCH_POWER} for a path search that finds nothing, and {@link #ROUND_TRIP_POWER_PER_BLOCK} a
     *  block of straight-line distance for the flights out and back. At the full reach of a goto (~96 blocks)
     *  that is about 1,020 MJ; next to the robot it is about 308. A longer winding route, or a flight given up
     *  part of the way (which has paid for the search that found the way out and pays for one back, a few MJ
     *  each in open air), can still cost more: that is the risk every low robot's recharge flight runs. */
    static long affordableTripPower(Vec3 from, BlockPos to) {
        // The same three deltas AIRobotSearchStation ranks stations by.
        double dx = from.x - to.getX();
        double dy = from.y - to.getY();
        double dz = from.z - to.getZ();
        return (long) (FAILED_SEARCH_POWER + ROUND_TRIP_POWER_PER_BLOCK * Math.sqrt(dx * dx + dy * dy + dz * dz));
    }

    @Override
    public void delegateAIEnded(AIRobot ai) {
        if (ai instanceof AIRobotSearchAndGotoStation) {
            if (!ai.success()) {
                if (!idleSearch) {
                    // No live charger to fly to: an idle charger is somewhere to wait rather than a
                    // reason to work on and die (#264). A robot still docked on one is picked at once and stays
                    // exactly where it is; one that a failed retry undocked flies back to the nearest.
                    idleSearch = true;
                    // Kept across the idle search: a live charger that exists but was busy, out of reach or
                    // (#267) too far to afford the trip to is still the reason, should the idle search find
                    // nothing either. The gated search's own answer asks its affordability rule and calls such
                    // a charger "none", so the plain POWERED filter is the one asked here.
                    stationUnavailable = affordabilityGated
                            ? AIRobotSearchStation.anyTaker(robot, POWERED, null, false)
                            : StationOutcome.unavailable(ai);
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
