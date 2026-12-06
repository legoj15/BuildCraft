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
 *  it cannot reach is passed over for the next-nearest one, and a dock that stops providing power while the robot
 *  sits on it (a limiter switched off under it, #264) ends the recharge as a failure, unless the battery has
 *  already reached the threshold. */
public class AIRobotRecharge extends AIRobot implements StationOutcome {

    public AIRobotRecharge(IRobotAccess iRobot) {
        super(iRobot);
    }

    @Override
    public void start() {
        robot.releaseResources();
        robot.setDeltaMovement(Vec3.ZERO);

        // Every powered station in order of distance, not 7.1.x's nearest only: a goto is capped at ~96 blocks, so a
        // robot that wandered further than that from the nearest one would shut down with another in reach.
        startDelegateAI(new AIRobotSearchAndGotoStation(robot, POWERED, null, true));
    }

    /** The stations a robot can charge at. */
    static final IStationFilter POWERED = DockingStation::providesPower;

    private boolean stationUnavailable;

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
        // The station the robot is docked at may stop providing power while it waits there (a limiter switched off
        // under it): charging would never finish, so report the recharge failed and let AIRobotMain back off and
        // search again. This only runs once no delegate holds the robot (AIRobot.cycle calls update() on an AI
        // with no delegate), so it cannot fire while the search-and-goto is still flying there.
        if (dock != null && !dock.providesPower()) {
            setSuccess(false);
            terminate();
        }
    }

    @Override
    public void delegateAIEnded(AIRobot ai) {
        if (ai instanceof AIRobotSearchAndGotoStation) {
            if (!ai.success()) {
                stationUnavailable = StationOutcome.unavailable(ai);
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
