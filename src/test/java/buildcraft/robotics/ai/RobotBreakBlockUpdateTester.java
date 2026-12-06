/*
 * Copyright (c) 2026 the BuildCraftUnofficial contributors
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics.ai;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import com.mojang.authlib.GameProfile;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.VineBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import buildcraft.api.mj.MjAPI;
import buildcraft.lib.misc.BlockUtil;
import buildcraft.lib.test.EntityArenaUtil;
import buildcraft.robotics.BCRoboticsEntities;
import buildcraft.robotics.BlockClaims;
import buildcraft.robotics.ZonePinnedRobot;
import buildcraft.robotics.boards.BoardRobotLumberjack;
import buildcraft.robotics.boards.BoardRobotLumberjackNBT;
import buildcraft.robotics.entity.EntityRobot;
import buildcraft.robotics.entity.RobotStatus;

/**
 * Regression coverage for the user-reported "lumberjack robots leave behind unsupported vines" bug.
 * <p>
 * A robot's break is {@link AIRobotBreak} → the leased fake player's {@code ServerPlayerGameMode.destroyBlock}
 * (the shared {@link BlockUtil#breakBlockAndGetDrops} → {@code Level.destroyBlock(pos, false)} while
 * {@code minePlayerProtected} is on, and for the Quarry and Mining Well). Vines (and every other
 * support-driven block — torches, ladders, rails, redstone...) only pop when the removal reaches them as a
 * neighbour/shape update, so these tests pin that the removal routes keep flag-3 semantics: after the tree is
 * chopped, nothing unsupported may be left hanging.
 */
public class RobotBreakBlockUpdateTester {

    private static void assertTrue(boolean cond, String msg) {
        if (!cond) throw new IllegalStateException(msg);
    }

    /** One log with a vine clinging to its side; chopping the log must pop the vine. */
    public static void testBreakPopsDirectlyAttachedVine(GameTestHelper helper) {
        try {
            ServerLevel level = (ServerLevel) helper.getLevel();
            BlockPos logPos = helper.absolutePos(new BlockPos(2, 2, 2));
            BlockPos vinePos = logPos.south();
            level.setBlock(logPos, Blocks.OAK_LOG.defaultBlockState(), 3);
            level.setBlock(vinePos, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
            assertTrue(level.getBlockState(vinePos).is(Blocks.VINE), "precondition: vine placed");

            Optional<List<ItemStack>> result = BlockUtil.breakBlockAndGetDrops(
                level, logPos, new ItemStack(Items.DIAMOND_AXE), (GameProfile) null);

            assertTrue(result.isPresent(), "log break must succeed");
            assertTrue(level.getBlockState(logPos).isAir(), "log position must be air after break");
            assertTrue(level.getBlockState(vinePos).isAir(),
                    "vine clinging to a broken log must pop (neighbour update must fire)");
            helper.succeed();
        } catch (Throwable t) {
            helper.fail(t.getMessage() == null ? t.toString() : t.getMessage());
        }
    }

    /**
     * The jungle-tree shape: a two-tall trunk, each segment with a vine column beside it (every
     * vine clings to the trunk, and each also "hangs" from the vine above). The lumberjack chops
     * the whole trunk, so every support is gone — the whole vine column must cascade down through
     * the chained shape updates, not just the vine next to the last chopped log.
     */
    public static void testFullChopCascadesVineColumn(GameTestHelper helper) {
        try {
            ServerLevel level = (ServerLevel) helper.getLevel();
            BlockPos logBottom = helper.absolutePos(new BlockPos(2, 2, 2));
            BlockPos logTop = logBottom.above();
            BlockPos vineBottom = logBottom.south();
            BlockPos vineTop = logTop.south();
            level.setBlock(logBottom, Blocks.OAK_LOG.defaultBlockState(), 3);
            level.setBlock(logTop, Blocks.OAK_LOG.defaultBlockState(), 3);
            level.setBlock(vineBottom, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
            level.setBlock(vineTop, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
            assertTrue(level.getBlockState(vineBottom).is(Blocks.VINE), "precondition: lower vine placed");
            assertTrue(level.getBlockState(vineTop).is(Blocks.VINE), "precondition: upper vine placed");

            Optional<List<ItemStack>> bottom = BlockUtil.breakBlockAndGetDrops(
                level, logBottom, new ItemStack(Items.DIAMOND_AXE), (GameProfile) null);
            Optional<List<ItemStack>> top = BlockUtil.breakBlockAndGetDrops(
                level, logTop, new ItemStack(Items.DIAMOND_AXE), (GameProfile) null);

            assertTrue(bottom.isPresent() && top.isPresent(), "both log breaks must succeed");
            assertTrue(level.getBlockState(logBottom).isAir() && level.getBlockState(logTop).isAir(),
                    "trunk must be gone");
            assertTrue(level.getBlockState(vineTop).isAir(),
                    "top vine must pop once its trunk segment is chopped");
            assertTrue(level.getBlockState(vineBottom).isAir(),
                    "lower vine must cascade — it was hanging only from the top vine");
            helper.succeed();
        } catch (Throwable t) {
            helper.fail(t.getMessage() == null ? t.toString() : t.getMessage());
        }
    }

    /**
     * The Quarry and Mining Well remove blocks with {@code Level.removeBlock(pos, false)} rather
     * than the BlockUtil helper ("could be widespread" — pin both removal routes). Same vine
     * scenario: removing a supported block must pop what clings to it.
     */
    public static void testRemoveBlockPopsAttachedVine(GameTestHelper helper) {
        try {
            ServerLevel level = (ServerLevel) helper.getLevel();
            BlockPos logPos = helper.absolutePos(new BlockPos(2, 2, 2));
            BlockPos vinePos = logPos.south();
            level.setBlock(logPos, Blocks.OAK_LOG.defaultBlockState(), 3);
            level.setBlock(vinePos, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);

            level.removeBlock(logPos, false);

            assertTrue(level.getBlockState(logPos).isAir(), "log position must be air after removeBlock");
            assertTrue(level.getBlockState(vinePos).isAir(),
                    "vine must pop when its support is removed via Level.removeBlock");
            helper.succeed();
        } catch (Throwable t) {
            helper.fail(t.getMessage() == null ? t.toString() : t.getMessage());
        }
    }

    /** Charge above the {@code AIRobotMain} ladder's shutdown floor (same seeding as the picker/carrier
     *  E2Es), enough for a three-log chop at the 1.1 MJ-per-break + per-tick costs. */
    private static final long SEEDED_CHARGE = 5000L * MjAPI.MJ;

    /** The canopy test's poll, in two budgets that must not share a clock. The arena cell's chunks are promoted to
     *  entity-ticking asynchronously, so how long that takes is the machine's (a straddling cell's far half came up
     *  20 ticks late on an idle 26.3, and later under {@code fullTestSuite}'s six servers), while the robot's own
     *  work takes ~90 ticks once the cell ticks. {@link EntityArenaUtil#CELL_READY_TICKS} is the wait for the cell,
     *  {@link #CANOPY_WORK_TICKS} what the chop-and-decay lifecycle gets after that; {@link #CANOPY_POLL_TICKS} is
     *  their sum (the poll's budget, a sum of constants the poll-budget guard resolves) and stays under the
     *  manifest's {@code max_ticks}. */
    private static final int CANOPY_WORK_TICKS = 450;
    private static final int CANOPY_POLL_TICKS = EntityArenaUtil.CELL_READY_TICKS + CANOPY_WORK_TICKS;

    /** The work budget of the bare-trunk chop, counted from the arena cell ticking like the canopy test's: the poll's own
     *  budget adds {@code EntityArenaUtil.CELL_READY_TICKS} (read as such by {@code GameTestPollBudgetTester}), and the
     *  manifest's {@code max_ticks} stays above that sum. */
    private static final int CHOP_WORK_TICKS = 900;

    /**
     * The user report end to end: a REAL lumberjack robot (live {@code AIRobotMain} tree — search,
     * fly, equip check, {@link AIRobotBreak}) sent against a vined tree. Once every log is gone, no
     * vine may be left floating: each vine's support chain ends at a log, and the log that closes the
     * chain must cascade its whole column down through the neighbour updates fired by the break.
     *
     * <p>Tree: a three-tall oak trunk; side vines on every segment (the classic jungle/swamp hang),
     * a vine clinging to the trunk's other side at the top, and a hanging segment below the bottom
     * vine that is supported by nothing but the vine above it — the longest cascade in the batch.
     */
    public static void testLumberjackRobotChopsTreeAndDropsItsVines(GameTestHelper helper) {
        ServerLevel level = (ServerLevel) helper.getLevel();
        BlockPos robotRel = new BlockPos(4, 3, 3);
        // The whole cell, not just the robot's chunk: the trunk at x=2 can sit in the chunk next door.
        EntityArenaUtil.forceLoadCell(helper);

        BlockPos logBottom = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos logMid = logBottom.above();
        BlockPos logTop = logMid.above();
        BlockPos vineBottomSide = helper.absolutePos(new BlockPos(2, 2, 3));
        BlockPos vineMidSide = helper.absolutePos(new BlockPos(2, 3, 3));
        BlockPos vineTopSide = helper.absolutePos(new BlockPos(2, 4, 3));
        BlockPos vineTopOtherSide = helper.absolutePos(new BlockPos(1, 4, 2));
        BlockPos vineHangingSegment = helper.absolutePos(new BlockPos(2, 1, 3));

        level.setBlock(logBottom, Blocks.OAK_LOG.defaultBlockState(), 3);
        level.setBlock(logMid, Blocks.OAK_LOG.defaultBlockState(), 3);
        level.setBlock(logTop, Blocks.OAK_LOG.defaultBlockState(), 3);
        level.setBlock(vineBottomSide, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
        level.setBlock(vineMidSide, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
        level.setBlock(vineTopSide, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
        level.setBlock(vineTopOtherSide, Blocks.VINE.defaultBlockState().setValue(VineBlock.EAST, true), 3);

        List<BlockPos> vines = List.of(vineBottomSide, vineMidSide, vineTopSide, vineTopOtherSide,
                vineHangingSegment);

        // Hanging below vineBottomSide: its north neighbour is air; it survives only via the
        // above-vine rule, so it pops last in the cascade.
        level.setBlock(vineHangingSegment, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
        // Precondition: every vine must still be standing BEFORE the robot starts — a vine lost to a
        // placement-time update would let the cascade assertion pass without exercising the chop.
        for (BlockPos vine : vines) {
            helper.assertTrue(level.getBlockState(vine).is(Blocks.VINE),
                    "precondition: vine at " + vine + " must survive placement");
        }

        // Zone-pinned: the log search covers the dimension otherwise, and a sibling arena's tree is a target.
        EntityRobot robot = new ZonePinnedRobot(helper, BoardRobotLumberjackNBT.INSTANCE);
        Vec3 pos = Vec3.atCenterOf(helper.absolutePos(robotRel));
        robot.setPos(pos.x, pos.y, pos.z);
        robot.getBattery().addPower(SEEDED_CHARGE, false);
        // Pre-equipped: the fetch-and-equip leg needs a supply station, which this arena has none of.
        robot.setItemInUse(new ItemStack(Items.DIAMOND_AXE));
        level.addFreshEntity(robot);

        EntityArenaUtil.tickUntil(helper, EntityArenaUtil.CELL_READY_TICKS + CHOP_WORK_TICKS,
                EntityArenaUtil.whenCellTicking(helper, EntityArenaUtil.CELL_READY_TICKS, CHOP_WORK_TICKS,
                        // No log, not air: the same gate as the canopy test (#263). This tree has no leaves, so a vine
                        // grown into a vacated cell hangs on a log and falls with it: an air gate here was only ever late.
                        () -> !level.getBlockState(logBottom).is(BlockTags.LOGS)
                                && !level.getBlockState(logMid).is(BlockTags.LOGS)
                                && !level.getBlockState(logTop).is(BlockTags.LOGS)),
                () -> {
                    StringBuilder remaining = null;
                    for (BlockPos vine : vines) {
                        if (!level.getBlockState(vine).isAir()) {
                            if (remaining == null) remaining = new StringBuilder();
                            remaining.append(vine).append(" ");
                        }
                    }
                    helper.assertTrue(remaining == null,
                            "the lumberjack chopped the whole trunk but left unsupported vines at: "
                                    + remaining);
                    helper.succeed();
                },
                "the lumberjack robot never finished chopping the three-log trunk",
                () -> cleanUpLumberjack(helper, robot));
    }

    /**
     * The full real-world lifecycle the bare-trunk E2E deliberately skipped: a tree WITH a canopy.
     * A natural jungle/swamp tree grows vines on the trunk AND long hanging strands anchored to
     * canopy leaves, and the lumberjack (a log-only board) never breaks leaves — so at chop time the
     * leaf-anchored strands legitimately remain. This test pins that they still do not outlive their
     * anchors: the decaying canopy (driven through its vanilla random-tick handler) must take every
     * strand down with it. If a vine survives both a chopped trunk and a decayed canopy, it is truly
     * unsupported and that is the reported bug.
     *
     * <p>Tree: three-tall trunk, a two-layer leaf canopy (natural, i.e. non-persistent), one skirt
     * leaf per side at mid-height, three trunk-side vines, a three-vine strand anchored to the west
     * skirt leaf, and a two-vine strand anchored to the east skirt leaf.
     */
    public static void testLumberjackCanopyTreeVinesFallWithLeafDecay(GameTestHelper helper) {
        ServerLevel level = (ServerLevel) helper.getLevel();
        BlockPos robotRel = new BlockPos(4, 3, 4);
        // The whole cell, not just the robot's chunk: the tree and its vines can sit in the chunk next door.
        EntityArenaUtil.forceLoadCell(helper);
        // The west strand's bottom vine sits in the framework's barrier corner: a random tick grew it a face onto the
        // barrier beside it, and it then outlived the decayed canopy (one run in about 300).
        EntityArenaUtil.clearOriginBarriers(helper);

        BlockState leaf = Blocks.OAK_LEAVES.defaultBlockState()
                .setValue(LeavesBlock.DISTANCE, 1)
                .setValue(LeavesBlock.PERSISTENT, false);
        BlockPos logBottom = helper.absolutePos(new BlockPos(2, 2, 2));
        BlockPos logMid = logBottom.above();
        BlockPos logTop = logMid.above();

        level.setBlock(logBottom, Blocks.OAK_LOG.defaultBlockState(), 3);
        level.setBlock(logMid, Blocks.OAK_LOG.defaultBlockState(), 3);
        level.setBlock(logTop, Blocks.OAK_LOG.defaultBlockState(), 3);
        // Canopy ring around the top log, then a 3x3 cap, then two skirt leaves at mid-height.
        for (BlockPos p : List.of(new BlockPos(1, 4, 1), new BlockPos(1, 4, 2), new BlockPos(1, 4, 3),
                new BlockPos(2, 4, 1), new BlockPos(2, 4, 3),
                new BlockPos(3, 4, 1), new BlockPos(3, 4, 2), new BlockPos(3, 4, 3),
                new BlockPos(1, 5, 1), new BlockPos(1, 5, 2), new BlockPos(1, 5, 3),
                new BlockPos(2, 5, 1), new BlockPos(2, 5, 2), new BlockPos(2, 5, 3),
                new BlockPos(3, 5, 1), new BlockPos(3, 5, 2), new BlockPos(3, 5, 3),
                new BlockPos(1, 3, 2), new BlockPos(3, 3, 2))) {
            level.setBlock(helper.absolutePos(p), leaf, 3);
        }

        // Trunk-side vines (anchor: the log beside them).
        List<BlockPos> trunkVines = List.of(
                helper.absolutePos(new BlockPos(2, 2, 3)),
                helper.absolutePos(new BlockPos(2, 3, 3)),
                helper.absolutePos(new BlockPos(2, 4, 3)));
        // West strand: three vines hanging off the west skirt leaf, the lower two supported by
        // nothing but the vine above them.
        List<BlockPos> westStrand = List.of(
                helper.absolutePos(new BlockPos(1, 3, 1)),
                helper.absolutePos(new BlockPos(1, 2, 1)),
                helper.absolutePos(new BlockPos(1, 1, 1)));
        // East strand: two vines off the east skirt leaf.
        List<BlockPos> eastStrand = List.of(
                helper.absolutePos(new BlockPos(3, 3, 3)),
                helper.absolutePos(new BlockPos(3, 2, 3)));

        for (BlockPos v : trunkVines) {
            level.setBlock(v, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
        }
        level.setBlock(westStrand.get(0), Blocks.VINE.defaultBlockState().setValue(VineBlock.SOUTH, true), 3);
        for (BlockPos v : westStrand.subList(1, 3)) {
            level.setBlock(v, Blocks.VINE.defaultBlockState().setValue(VineBlock.SOUTH, true), 3);
        }
        for (BlockPos v : eastStrand) {
            level.setBlock(v, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
        }

        List<BlockPos> allVines = List.of(
                trunkVines.get(0), trunkVines.get(1), trunkVines.get(2),
                westStrand.get(0), westStrand.get(1), westStrand.get(2),
                eastStrand.get(0), eastStrand.get(1));
        for (BlockPos v : allVines) {
            helper.assertTrue(level.getBlockState(v).is(Blocks.VINE),
                    "precondition: vine at " + v + " must survive placement");
        }
        for (BlockPos log : List.of(logBottom, logMid, logTop)) {
            // The chop gate below reads "no log here", which a log that never got placed would satisfy too.
            helper.assertTrue(level.getBlockState(log).is(BlockTags.LOGS), "precondition: a log must stand at " + log);
        }

        EntityRobot robot = new ZonePinnedRobot(helper, BoardRobotLumberjackNBT.INSTANCE);
        Vec3 pos = Vec3.atCenterOf(helper.absolutePos(robotRel));
        robot.setPos(pos.x, pos.y, pos.z);
        robot.getBattery().addPower(SEEDED_CHARGE, false);
        robot.setItemInUse(new ItemStack(Items.DIAMOND_AXE));
        level.addFreshEntity(robot);

        // The whole lifecycle in one poll: the chop is done when no log stands in the trunk, and the canopy's
        // aftermath is done when no leaf remains. Each poll drives one manual leaf-decay wave through
        // the public BlockState.randomTick delegate (the natural random-tick path, just not left to
        // chance) — decaying leaves must pop their anchored strands the same way decaying logs do.
        BlockPos regionMin = helper.absolutePos(new BlockPos(0, 0, 0));
        BlockPos regionMax = helper.absolutePos(new BlockPos(5, 6, 4));
        LumberjackTrace trace = new LumberjackTrace(level, helper.absolutePos(BlockPos.ZERO), robot,
                List.of(logBottom, logMid, logTop));
        EntityArenaUtil.tickUntil(helper, CANOPY_POLL_TICKS,
                EntityArenaUtil.whenCellTicking(helper, EntityArenaUtil.CELL_READY_TICKS, CANOPY_WORK_TICKS, () -> {
                    trace.observe();
                    // Chopped means no LOG stands in a trunk cell, not that the cells are air. Once the trunk vines are
                    // gone the strand vines may spread again (vanilla caps vines per area), and a random tick of one can
                    // grow a vine around the corner into a vacated cell, where it holds on to a skirt leaf (and may hang
                    // a cell lower from there). A wait for air there never ends, since this condition is what starts the
                    // leaves decaying (#263). Such a vine must still fall with its leaf: the last check below asks.
                    boolean chopped = !level.getBlockState(logBottom).is(BlockTags.LOGS)
                            && !level.getBlockState(logMid).is(BlockTags.LOGS)
                            && !level.getBlockState(logTop).is(BlockTags.LOGS);
                    if (!chopped) {
                        return false;
                    }
                    boolean anyLeaf = false;
                    for (BlockPos p : BlockPos.betweenClosed(regionMin, regionMax)) {
                        BlockState s = level.getBlockState(p);
                        if (s.getBlock() instanceof LeavesBlock) {
                            anyLeaf = true;
                            s.randomTick(level, p.immutable(), level.getRandom());
                        }
                    }
                    if (anyLeaf) {
                        return false;
                    }
                    // Gate the vines on observed state too: vines random-tick on their own (growing a face
                    // onto a leaf, or a strand downwards), so one can briefly hang on through a face it grew
                    // until the cascade from the last support reaches it. Asserting them on the same tick the
                    // last leaf went was timing-dependent (flaked once on 1.21.10, 2026-10-17).
                    for (BlockPos v : allVines) {
                        if (!level.getBlockState(v).isAir()) {
                            return false;
                        }
                    }
                    for (BlockPos trunk : List.of(logBottom, logMid, logTop)) {
                        if (!level.getBlockState(trunk).isAir()) {
                            return false;
                        }
                    }
                    return true;
                }, () -> canopyStall(level, robot, trace, regionMin, regionMax, allVines)),
                helper::succeed,
                "the lumberjack robot never finished the chop-and-decay lifecycle (trunk chopped, every leaf decayed and"
                        + " every vine fallen)",
                () -> cleanUpLumberjack(helper, robot));
    }

    /** Which stage of the canopy lifecycle never finished, and what the robot was doing then. */
    private static String canopyStall(ServerLevel level, EntityRobot robot, LumberjackTrace trace, BlockPos regionMin,
                                      BlockPos regionMax, List<BlockPos> vines) {
        StringBuilder out = new StringBuilder();
        out.append(trace.describe()).append("; ");
        for (BlockPos p : BlockPos.betweenClosed(regionMin, regionMax)) {
            BlockState s = level.getBlockState(p);
            if (s.getBlock() instanceof LeavesBlock) out.append("leaf left at ").append(p).append(' ').append(s).append("; ");
        }
        for (BlockPos v : vines) {
            if (!level.getBlockState(v).isAir()) {
                out.append("vine left at ").append(v).append(' ').append(level.getBlockState(v)).append("; ");
            }
        }
        List<String> left = new ArrayList<>();
        List<String> right = new ArrayList<>();
        robot.getDebugInfo(left, right, Direction.UP);
        out.append("robot removed=").append(robot.isRemoved()).append(' ').append(left).append(' ').append(right);
        return out.toString();
    }

    /**
     * What a lumberjack did to a trunk and when, for a stall message (issue #263: the canopy test once stalled with the
     * robot asleep and a trunk cell still occupied). {@link #observe} is called on every poll once the cell ticks. It
     * records the poll's game tick, counted from the robot's spawn, when it first sees the robot's status changed (what
     * it is doing, and why it sleeps, with its battery) or a trunk cell no longer holding a log, and what the cell holds
     * instead. {@link #describe} then says where the robot is and what each occupied trunk cell holds (offsets from the
     * arena origin). For a cell that still holds a log it says why the board does not take it: whether the board still
     * counts it a candidate, whether a robot holds it and whether this robot's search memory has it as unreachable; an
     * expected, unclaimed log that is neither noted unreachable nor a candidate is ruled out by the gate filter or the
     * refusal memory. {@link #describe} is for the stall only, after the robot's last useful tick: the candidate check
     * marks the board's skipped-refusal flags and the unreachable lookup drops expired notes, so it is not a read to
     * make mid-run.
     */
    private static final class LumberjackTrace {
        private final ServerLevel level;
        private final BlockPos origin;
        private final EntityRobot robot;
        private final List<BlockPos> logs;
        private final long spawnTick;
        private final List<String> events = new ArrayList<>();
        private final boolean[] gone;
        private RobotStatus lastStatus;

        LumberjackTrace(ServerLevel level, BlockPos origin, EntityRobot robot, List<BlockPos> logs) {
            this.level = level;
            this.origin = origin;
            this.robot = robot;
            this.logs = logs;
            this.spawnTick = level.getGameTime();
            this.gone = new boolean[logs.size()];
        }

        void observe() {
            long age = level.getGameTime() - spawnTick;
            RobotStatus status = robot.getStatus();
            if (!status.equals(lastStatus)) {
                events.add("t+" + age + " " + status + " battery " + MjAPI.formatMj(robot.getPower()) + " MJ");
                lastStatus = status;
            }
            for (int i = 0; i < logs.size(); i++) {
                BlockState state = level.getBlockState(logs.get(i));
                if (!gone[i] && !state.is(BlockTags.LOGS)) {
                    gone[i] = true;
                    events.add("t+" + age + " log " + offset(logs.get(i)) + " gone"
                            + (state.isAir() ? "" : ", the cell holds " + state));
                }
            }
        }

        String describe() {
            StringBuilder out = new StringBuilder();
            out.append("t+").append(level.getGameTime() - spawnTick).append(" robot at ").append(offset(robot.blockPosition()))
                    .append(" status ").append(robot.getStatus()).append(" events ").append(events).append("; ");
            BoardRobotLumberjack board = robot.getBoard() instanceof BoardRobotLumberjack b ? b : null;
            for (BlockPos log : logs) {
                BlockState state = level.getBlockState(log);
                if (state.isAir()) {
                    continue;
                }
                if (!state.is(BlockTags.LOGS)) {
                    out.append("trunk cell ").append(offset(log)).append(" holds ").append(state).append("; ");
                    continue;
                }
                out.append("log standing at ").append(offset(log));
                if (board == null) {
                    out.append(" (the robot's board is not a lumberjack's); ");
                    continue;
                }
                boolean expected = board.isExpectedBlock(level, log);
                boolean claimed = BlockClaims.isClaimed(robot.getRegistry(), log);
                boolean unreachable = robot.isKnownUnreachableBlock(log);
                boolean candidate = board.isSearchCandidate(level, log);
                out.append(" (board expects it ").append(expected).append(", claimed ").append(claimed)
                        .append(", noted unreachable ").append(unreachable).append(", search candidate ").append(candidate)
                        .append(expected && !claimed && !unreachable && !candidate ? ", so ruled out by the gate filter or the refusal memory" : "")
                        .append("); ");
            }
            return out.toString();
        }

        private String offset(BlockPos pos) {
            return pos.subtract(origin).toShortString();
        }
    }

    /** Every exit of a lumberjack test: the robot goes (it would keep scanning, or sleeping, past the test) and so
     *  do the logs, saplings and vines it dropped. The sweep is this arena cell exactly: the old one reached a block
     *  into the neighbouring cells and discarded THEIR drops. */
    private static void cleanUpLumberjack(GameTestHelper helper, EntityRobot robot) {
        EntityArenaUtil.discard(robot);
        for (net.minecraft.world.entity.item.ItemEntity drop : helper.getLevel().getEntitiesOfClass(
                net.minecraft.world.entity.item.ItemEntity.class, EntityArenaUtil.cellBounds(helper))) {
            drop.discard();
        }
    }

    /**
     * Pins the client-ghost repair at the diff level: {@code snapshotSupportsForResync} taken
     * before a break must, once the break has cascaded, report exactly the support-driven
     * positions whose state changed — the vine clinging to the log and the vine hanging beneath
     * it — so {@code resyncChangedBlocks} pushes each of them to clients explicitly. (That the
     * break path itself invokes this snapshot-and-resync pair is a one-line call inside
     * {@link BlockUtil#breakBlockAndGetDropsWithXp}; what the client does with the pushed states
     * is vanilla's chunk sync and is not observable from a server-side game test.)
     */
    public static void testResyncDiffCatchesCascadedVines(GameTestHelper helper) {
        try {
            ServerLevel level = (ServerLevel) helper.getLevel();
            BlockPos logPos = helper.absolutePos(new BlockPos(2, 2, 2));
            BlockPos vinePos = logPos.south();
            BlockPos vineBelow = vinePos.below();
            level.setBlock(logPos, Blocks.OAK_LOG.defaultBlockState(), 3);
            level.setBlock(vinePos, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);
            // hangs from vinePos by the above-vine rule only
            level.setBlock(vineBelow, Blocks.VINE.defaultBlockState().setValue(VineBlock.NORTH, true), 3);

            var before = BlockUtil.snapshotSupportsForResync(level, logPos);

            Optional<List<ItemStack>> result = BlockUtil.breakBlockAndGetDrops(
                level, logPos, new ItemStack(Items.DIAMOND_AXE), (GameProfile) null);
            assertTrue(result.isPresent(), "log break must succeed");
            assertTrue(level.getBlockState(vinePos).isAir() && level.getBlockState(vineBelow).isAir(),
                    "precondition for the diff check: the cascade popped both vines");

            List<BlockPos> resynced = BlockUtil.resyncChangedBlocks(level, before);
            assertTrue(resynced.contains(vinePos), "the vine beside the broken log must be resynced to clients");
            assertTrue(resynced.contains(vineBelow), "the cascaded vine below it must be resynced to clients");
            assertTrue(resynced.contains(logPos),
                    "the broken block itself must be re-pushed too — when vanilla's chunk-status gate "
                            + "skipped its removal sync (machines working far from players) this is the "
                            + "state that would otherwise ghost on the client");
            helper.succeed();
        } catch (Throwable t) {
            helper.fail(t.getMessage() == null ? t.toString() : t.getMessage());
        }
    }
}
