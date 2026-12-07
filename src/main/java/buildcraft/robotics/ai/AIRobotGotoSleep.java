/**
 * Copyright (c) 2011-2017, SpaceToad and the BuildCraft Team
 * http://www.mod-buildcraft.com
 * <p/>
 * BuildCraft is distributed under the terms of the Minecraft Mod Public
 * License 1.0, or MMPL. Please check the contents of the license located in
 * http://www.mod-buildcraft.com/MMPL-1.0.txt
 */
package buildcraft.robotics.ai;

import buildcraft.api.robots.AIRobot;
import buildcraft.api.robots.DockingStation;
import buildcraft.api.robots.IRobotAccess;
import buildcraft.robotics.entity.RobotSleepReason;

/** Returns the robot to its linked station and puts it to sleep — the "parked home" behaviour every board
 *  falls back to when there is nothing to do. Releases all resource locks first (the robot is going away).
 *
 *  <p>Not 7.1.x, which slept wherever it was when home could not be reached: a robot that cannot get home docks at
 *  the nearest powered station it CAN reach, trying them in order of distance, and sleeps there, so a robot that
 *  wandered out of its home's reach (a goto is capped at ~96 blocks) is not left to drain its battery in mid-air.
 *  Failing that, it tries a switched-off charger ({@link DockingStation#isIdleCharger}, #264, #268) and sleeps
 *  there, where it is charged once the pipe is switched back on. With no station in reach - or no home at all -
 *  it still sleeps where it is.
 *
 *  <p>Also not 7.1.x: every sleep says why ({@link RobotSleepReason}), for the Robot Goggles label. There is
 *  deliberately no constructor without one, so a board cannot go to sleep for no stated reason - which also means this
 *  class has no {@code (IRobotAccess)} constructor and is not in the AI registry ({@code RobotManager} insists on that
 *  constructor for the NBT load). It never needed to be: it is not {@link #canLoadFromNBT NBT-loadable}, so a saved
 *  robot never carries it, and the reloaded board simply decides again and sleeps for the same reason. */
public class AIRobotGotoSleep extends AIRobot {

    private final RobotSleepReason reason;

    /** Whether the running search-and-goto is the idle-charger fallback rather than the powered-station one. The
     *  two delegates are the same class, so this is the only way to tell which one ended. */
    private boolean idleFallbackTried;

    public AIRobotGotoSleep(IRobotAccess iRobot, RobotSleepReason reason) {
        super(iRobot);
        this.reason = reason;
    }

    /** Why the board sent the robot to sleep. */
    public RobotSleepReason getReason() {
        return reason;
    }

    @Override
    public void start() {
        robot.releaseResources();
        startDelegateAI(new AIRobotGotoStation(robot, robot.getLinkedStation()));
    }

    @Override
    public void delegateAIEnded(AIRobot ai) {
        if (ai instanceof AIRobotGotoStation) {
            DockingStation home = robot.getLinkedStation();
            if (ai.success() || home == null) {
                // Home, or a robot with no home (a summoned one), which keeps 7.1.x's sleep-in-place.
                startDelegateAI(new AIRobotSleep(robot));
            } else {
                AIRobotSearchAndGotoStation fallback =
                        new AIRobotSearchAndGotoStation(robot, AIRobotRecharge.POWERED, null, true);
                fallback.exclude(home); // already tried
                startDelegateAI(fallback);
            }
        } else if (ai instanceof AIRobotSearchAndGotoStation) {
            if (!ai.success() && !idleFallbackTried) {
                // No powered station in reach either: a switched-off charger (#264, #268) is the last station
                // to try - sleeping docked on one, the robot is charged the moment the pipe is switched back
                // on, rather than draining its battery in mid-air.
                idleFallbackTried = true;
                AIRobotSearchAndGotoStation fallback =
                        new AIRobotSearchAndGotoStation(robot, AIRobotRecharge.IDLE, null, true);
                fallback.exclude(robot.getLinkedStation()); // already tried
                startDelegateAI(fallback);
            } else {
                startDelegateAI(new AIRobotSleep(robot));
            }
        } else if (ai instanceof AIRobotSleep) {
            terminate();
        }
    }
}
