/*
 * Copyright (c) 2026 the BuildCraftUnofficial contributors
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.robotics;

import java.util.List;

import io.netty.buffer.Unpooled;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
//? if >=1.21.10 {
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
//?} else {
/*import net.minecraft.nbt.CompoundTag;*/
//?}

import buildcraft.api.boards.RedstoneBoardRobot;
import buildcraft.api.core.EnumPipePart;
import buildcraft.api.core.IZone;
import buildcraft.api.mj.IMjReceiver;
import buildcraft.api.mj.MjAPI;
import buildcraft.api.mj.MjBattery;
import buildcraft.api.robots.DockingStation;
import buildcraft.api.robots.EntityRobotBase;
import buildcraft.api.robots.IRobotRegistry;
import buildcraft.api.robots.RobotManager;
import buildcraft.api.properties.BuildCraftProperties;
import buildcraft.api.statements.IAction;
import buildcraft.api.statements.IStatementParameter;
import buildcraft.api.transport.pipe.PipeEventActionActivate;
import buildcraft.core.BCCoreBlocks;
import buildcraft.core.tile.TileEngineCreative;
import buildcraft.lib.BCLibConfig;
import buildcraft.lib.misc.CapUtil;
import buildcraft.lib.mj.MjBatteryReceiver;
import buildcraft.lib.test.EntityArenaUtil;
import buildcraft.lib.test.FeHandlerAccess;
import buildcraft.transport.BCTransportBlocks;
import buildcraft.transport.BCTransportItems;
import buildcraft.transport.BCTransportStatements;
import buildcraft.api.transport.IInjectable;
import buildcraft.transport.tile.TilePipeHolder;

/**
 * GameTests for the Ph2 docking-station pluggable, covering exactly the scope todos.md asked for:
 * pluggable placement -> auto-register/remove, {@link RobotUtils#getStations} discovery through a real
 * pipe, the reservation lifecycle ({@code take}/{@code release}, standing in for "undock -> release" —
 * physical dock/undock movement is Ph3's {@code EntityRobot}, not tested here), the MJ-charge handoff
 * gated on actually-docked (not merely reserved), and an item-pipe handoff smoke test.
 *
 * <p>{@link RobotRegistry} is a per-level {@code SavedData} singleton shared by every concurrently
 * running arena in this batch — every assertion below is keyed to THIS test's own {@code (pos, side)},
 * never to {@code getStations().size()} or any other whole-registry state (see {@code MarkerTester} for
 * the same discipline applied via a private {@code test_environment} where a keyed lookup isn't enough).
 *
 * <p><b>Two rules about WHERE these tests build, both learned the hard way.</b> The game-test framework lays
 * arenas out on a grid: with the {@code minecraft:empty} structure they are 6 blocks apart in X and 7 in Z,
 * and the framework force-loads only the chunk(s) the (1x1x1) structure itself occupies. So:
 * <ul>
 * <li><b>Every test force-loads its whole arena cell</b> ({@link EntityArenaUtil#forceLoadCell}).
 *     A pipe placed even a few blocks from the arena origin can land in a neighbouring chunk, and a block
 *     entity in an unloaded chunk never ticks — which for this suite means {@code RobotStationPluggable.onTick}
 *     never runs, no {@code DockingStation} is ever registered, and the test NPEs on a null station. That was
 *     the exact failure mode of {@link #testRenderStateSurvivesNetworkRoundTrip} once a later batch of tests
 *     re-packed the grid: its pipe sat 17 blocks out, in a chunk that until then had happened to be kept
 *     loaded by a neighbouring arena.</li>
 * <li><b>...and then waits for its station instead of guessing a tick</b>
 *     ({@link #whenStationRegistered}). Force-loading gets the chunk ticking <em>eventually</em>, not
 *     immediately -- see {@link EntityArenaUtil#forceLoadEntityArena} for the measured spread -- so the wait for the
 *     station is budgeted from the cell ticking ({@link EntityArenaUtil#whenCellTicking}), not from the test's first
 *     tick. Every test below therefore polls for its own station rather than hard-coding
 *     {@code runAfterDelay(2)}.</li>
 * <li><b>Every relative position stays inside the 6x7 cell</b> (x in 1..2, z in 1..6 here). Anything further
 *     out lands in ANOTHER test's arena, where it is neither cleared between runs nor safe from being
 *     overwritten in the same tick.</li>
 * </ul>
 */
public class RobotStationPluggableTester {

    /** The work budgets of the two charge polls, each counted from the arena cell ticking: a poll's own budget adds
     *  {@code EntityArenaUtil.CELL_READY_TICKS} (read as such by {@code GameTestPollBudgetTester}), and each
     *  manifest's {@code max_ticks} stays above that sum. The MJ budget covers the station's registration on the
     *  pipe's first tick, the engine's warm-up and the power flow's request/transfer handshake; the RF one the
     *  registration, one injected packet and its conversion. */
    private static final int KINESIS_CHARGE_WORK_TICKS = 390;
    private static final int RF_CHARGE_WORK_TICKS = 150;

    /** The work budget of {@link #whenStationRegistered} and of the FE-gate test's five-station poll, counted from the
     *  arena cell ticking like the two above (each poll's own budget adds {@code EntityArenaUtil.CELL_READY_TICKS},
     *  and each manifest's {@code max_ticks} stays above that sum): a station registers on its pipe's first tick, and
     *  that starts only once the pipe's chunk ticks, which the framework does not wait for beyond the structure's. */
    private static final int STATION_WORK_TICKS = 40;
    private static final int FE_GATE_WORK_TICKS = 60;

    private static TilePipeHolder placeItemPipe(GameTestHelper helper, BlockPos relPos) {
        EntityArenaUtil.forceLoadCell(helper);
        helper.setBlock(relPos, BCTransportBlocks.PIPE_HOLDER.get());
        //? if >=1.21.10 {
        TilePipeHolder tile = helper.getBlockEntity(relPos, TilePipeHolder.class);
        //?} else {
        /*TilePipeHolder tile = helper.getBlockEntity(relPos);*/
        //?}
        tile.onPlacedBy(null, new ItemStack(BCTransportItems.PIPE_WOOD_ITEM.get()));
        return tile;
    }

    private static RobotStationPluggable install(TilePipeHolder tile, Direction side) {
        RobotStationPluggable plug = new RobotStationPluggable(BCRoboticsPlugs.robotStation, tile, side);
        tile.replacePluggable(side, plug);
        return plug;
    }

    /** Runs {@code body} on the first tick at which this pipe face's {@link DockingStationPipe} is actually in
     *  the {@link RobotRegistry}, instead of at a hard-coded tick.
     *
     * <p>{@link RobotStationPluggable#onTick()} is the ONLY place a station is ever registered (modern
     * {@code PipePluggable} has no {@code validate()} hook to piggyback on), and a block entity only ticks
     * once its chunk has been promoted to {@code BLOCK_TICKING} -- which happens a variable number of ticks
     * after {@link EntityArenaUtil#forceLoadEntityArena} asks for it, not synchronously. Waiting a fixed two
     * ticks was therefore a coin flip, and its losing side is not even a clean failure:
     * {@code getRenderState()} falls back to the never-synced {@code NONE}, and a station lookup hands the
     * next line a null to dereference. The production behaviour is correct, just not instantaneous.
     *
     * <p>The caller has placed its pipe through {@link #placeItemPipe} or {@link #placePowerPipe}, which force the
     * whole cell, so the budget starts once the cell ticks (a poll counted from the test's first tick charges the
     * chunk promotion, which is the machine's, to the station). */
    private static void whenStationRegistered(GameTestHelper helper, BlockPos absPos, Direction side,
                                              Runnable body) {
        EntityArenaUtil.tickUntil(helper, EntityArenaUtil.CELL_READY_TICKS + STATION_WORK_TICKS,
                EntityArenaUtil.whenCellTicking(helper, EntityArenaUtil.CELL_READY_TICKS, STATION_WORK_TICKS,
                        () -> RobotManager.registryProvider.getRegistry(helper.getLevel())
                                .getStation(absPos, side) != null),
                body,
                "RobotStationPluggable.onTick() never registered a DockingStation for the " + side
                        + " face of " + absPos + " -- its pipe's chunk never started block-ticking");
    }

    private static TilePipeHolder placePowerPipe(GameTestHelper helper, BlockPos relPos, net.minecraft.world.item.Item pipeItem) {
        EntityArenaUtil.forceLoadCell(helper);
        helper.setBlock(relPos, BCTransportBlocks.PIPE_HOLDER.get());
        //? if >=1.21.10 {
        TilePipeHolder tile = helper.getBlockEntity(relPos, TilePipeHolder.class);
        //?} else {
        /*TilePipeHolder tile = helper.getBlockEntity(relPos);*/
        //?}
        tile.onPlacedBy(null, new ItemStack(pipeItem));
        return tile;
    }

    // ---------- Placement auto-registers / removal auto-deregisters ----------

    public static void testPlacingRobotStationRegistersInRobotRegistry(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(1, 2, 1);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        install(tile, Direction.UP);

        BlockPos absPos = helper.absolutePos(relPos);
        whenStationRegistered(helper, absPos, Direction.UP, () -> {
            IRobotRegistry registry = RobotManager.registryProvider.getRegistry(helper.getLevel());
            DockingStation station = registry.getStation(absPos, Direction.UP);
            helper.assertTrue(station instanceof DockingStationPipe, "onTick() must lazily register a DockingStationPipe");
            helper.succeed();
        });
    }

    public static void testRemovingPipeDeregistersStation(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(1, 2, 2);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        install(tile, Direction.DOWN);

        BlockPos absPos = helper.absolutePos(relPos);
        ServerLevel level = helper.getLevel();
        whenStationRegistered(helper, absPos, Direction.DOWN, () -> {
            IRobotRegistry registry = RobotManager.registryProvider.getRegistry(level);
            helper.assertTrue(registry.getStation(absPos, Direction.DOWN) != null, "precondition: registered");

            // The player-break path: playerWillDestroy -> TilePipeHolder.dropPipeItems -> onRemove().
            // The non-player path is pinned separately by
            // nonPlayerPipeRemovalDeregistersStation below.
            net.minecraft.world.entity.player.Player player =
                    helper.makeMockPlayer(net.minecraft.world.level.GameType.SURVIVAL);
            net.minecraft.world.level.block.state.BlockState state = level.getBlockState(absPos);
            state.getBlock().playerWillDestroy(level, absPos, state, player);
            level.removeBlock(absPos, false);

            helper.assertTrue(registry.getStation(absPos, Direction.DOWN) == null,
                    "playerWillDestroy must deregister the station synchronously (onRemove -> removeStation)");
            helper.succeed();
        });
    }

    /** A pipe removed by anything OTHER than a player's hand — {@code /setblock … air}, a piston, an
     *  explosion, another mod's tool — must deregister its stations too.
     *
     *  <p>Observed in-game on 26.2: {@code /setblock} under a docked robot left the station registered,
     *  and the robot went on sitting at an air block "docked" at a station that no longer had a pipe.
     *  The player break went through {@code RobotStationPluggable.onRemove}; nothing on the non-player
     *  path did.
     *
     *  <p>Also pins the 7.1.x guard in {@code DockingStationPipe.take/takeAsMain}: a station whose pipe
     *  is gone refuses to be taken (and deregisters itself on the way out), so a robot cannot reserve a
     *  station that no longer exists. */
    public static void nonPlayerPipeRemovalDeregistersStation(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(3, 2, 2);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        install(tile, Direction.UP);

        BlockPos absPos = helper.absolutePos(relPos);
        ServerLevel level = helper.getLevel();
        whenStationRegistered(helper, absPos, Direction.UP, () -> {
            IRobotRegistry registry = RobotManager.registryProvider.getRegistry(level);
            DockingStationPipe station = (DockingStationPipe) registry.getStation(absPos, Direction.UP);
            helper.assertTrue(station != null, "precondition: registered");

            TestRobot robot = new TestRobot(level);
            station.takeAsMain(robot);
            robot.dock(station);

            // No player, no playerWillDestroy — exactly what /setblock and a piston do.
            helper.setBlock(relPos, Blocks.AIR);

            helper.assertTrue(registry.getStation(absPos, Direction.UP) == null,
                    "a non-player pipe removal must deregister the station — otherwise it lingers as a "
                            + "ghost at an air block and robots keep flying to it");
            helper.assertFalse(station.take(new TestRobot(level)),
                    "a station whose pipe is gone must refuse to be taken (7.1.x's getPipe() == null "
                            + "guard in DockingStationPipe.take)");
            helper.succeed();
        });
    }

    // ---------- RobotUtils discovery through a real IPipeHolder ----------

    public static void testRobotUtilsDiscoversStationThroughPipeHolder(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(1, 2, 3);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        install(tile, Direction.NORTH);
        BlockPos absPos = helper.absolutePos(relPos);

        whenStationRegistered(helper, absPos, Direction.NORTH, () -> {
            List<DockingStation> found = RobotUtils.getStations(tile);
            helper.assertTrue(found.size() == 1, "RobotUtils must discover exactly the one station on this pipe");
            helper.assertTrue(found.get(0) instanceof DockingStationPipe, "the discovered station must be a DockingStationPipe");
            helper.succeed();
        });
    }

    // ---------- Reservation lifecycle (take / takeAsMain / release) ----------

    public static void testReleaseFreesStationForReclaim(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(1, 2, 4);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        install(tile, Direction.SOUTH);
        BlockPos absPos = helper.absolutePos(relPos);

        whenStationRegistered(helper, absPos, Direction.SOUTH, () -> {
            DockingStationPipe station =
                    (DockingStationPipe) RobotManager.registryProvider.getRegistry(helper.getLevel())
                            .getStation(absPos, Direction.SOUTH);
            TestRobot robotA = new TestRobot(helper.getLevel());
            TestRobot robotB = new TestRobot(helper.getLevel());

            helper.assertTrue(station.take(robotA), "first reservation succeeds");
            helper.assertFalse(station.take(robotB), "a reserved station rejects a second claimant");

            station.release(robotA);

            helper.assertFalse(station.isTaken(), "release clears the reservation");
            helper.assertTrue(station.canRelease(), "a released, non-main station can release again harmlessly");
            helper.assertTrue(station.take(robotB), "freed station can be reclaimed by another robot");
            helper.succeed();
        });
    }

    public static void testRenderStateTransitionsAvailableReservedLinked(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(1, 2, 5);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        RobotStationPluggable plug = install(tile, Direction.EAST);
        BlockPos absPos = helper.absolutePos(relPos);

        whenStationRegistered(helper, absPos, Direction.EAST, () -> {
            helper.assertTrue(plug.getRenderState() == RobotStationPluggable.RobotStationState.AVAILABLE,
                    // Name the observed value and whether THIS pluggable instance is still the installed
                    // one: the two ways this can read wrong are a station that is somehow already taken,
                    // and an orphaned copy whose onTick() never runs (its station stays null, so
                    // getRenderState() silently falls back to the never-synced NONE).
                    "a freshly registered, untaken station renders as available; was "
                            + plug.getRenderState() + " (station=" + plug.getStation()
                            + ", still the installed pluggable=" + (tile.getPluggable(Direction.EAST) == plug)
                            + ")");

            DockingStationPipe station = (DockingStationPipe) RobotManager.registryProvider
                    .getRegistry(helper.getLevel()).getStation(absPos, Direction.EAST);
            TestRobot robot = new TestRobot(helper.getLevel());

            station.take(robot);
            helper.assertTrue(plug.getRenderState() == RobotStationPluggable.RobotStationState.RESERVED,
                    "take() (not as main) renders as reserved");

            station.release(robot);
            station.takeAsMain(robot);
            helper.assertTrue(plug.getRenderState() == RobotStationPluggable.RobotStationState.LINKED,
                    "takeAsMain() renders as linked");
            helper.succeed();
        });
    }

    // ---------- MJ charge handoff: docked only, lossless ----------

    public static void testDockedRobotChargesLosslesslyFromMjReceiver(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(1, 2, 6);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        RobotStationPluggable plug = install(tile, Direction.WEST);
        BlockPos absPos = helper.absolutePos(relPos);

        whenStationRegistered(helper, absPos, Direction.WEST, () -> {
            DockingStationPipe station = (DockingStationPipe) RobotManager.registryProvider
                    .getRegistry(helper.getLevel()).getStation(absPos, Direction.WEST);
            TestRobot robot = new TestRobot(helper.getLevel());
            station.takeAsMain(robot);
            robot.dock(station);

            IMjReceiver receiver = plug.getCapability(MjAPI.CAP_RECEIVER);
            helper.assertTrue(receiver != null, "a docked robot's station must expose an MJ receiver");

            long toSend = 1000L * MjAPI.MJ;
            long excess = receiver.receivePower(toSend, false);

            helper.assertTrue(excess == 0, "well under battery capacity: nothing should be rejected");
            helper.assertTrue(robot.getBattery().getStored() == toSend,
                    "the docked robot's battery must receive the FULL amount — pipes are lossless, and so is this handoff");
            helper.succeed();
        });
    }

    public static void testReservedButNotDockedRobotDoesNotCharge(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(2, 2, 1);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        RobotStationPluggable plug = install(tile, Direction.UP);
        BlockPos absPos = helper.absolutePos(relPos);

        whenStationRegistered(helper, absPos, Direction.UP, () -> {
            DockingStationPipe station = (DockingStationPipe) RobotManager.registryProvider
                    .getRegistry(helper.getLevel()).getStation(absPos, Direction.UP);
            TestRobot robot = new TestRobot(helper.getLevel());
            // Reserved as main (robotTaking() != null) but never actually docked (getDockingStation()
            // stays null) — 7.1.x's receiveEnergy() gate, and this port's dockedRobot(), require both.
            station.takeAsMain(robot);

            IMjReceiver receiver = plug.getCapability(MjAPI.CAP_RECEIVER);
            helper.assertTrue(receiver == null, "reserving without docking must NOT expose a charger");
            helper.succeed();
        });
    }

    /** The end-to-end bookend the two tests above deliberately do not cover: they call
     *  {@code plug.getCapability(...)} directly, which proves the battery hand-off but says nothing
     *  about whether a kinesis pipe can actually FIND the station. That delivery path is
     *  {@code PipeFlowPower.getReceiver} -> {@code TilePipeHolder.getCapabilityFromPipe} ->
     *  {@code plug.getInternalCapability}, and it is additionally gated on the station's face being a
     *  {@code ConnectedType.TILE} connection — which {@code Pipe.updateConnections} skips for any
     *  {@code isBlocking()} pluggable. Both halves have to be right or a docked robot never charges,
     *  and Ph4's {@code AIRobotRecharge} depends entirely on this working. */
    public static void testKinesisPipeChargesDockedRobot(GameTestHelper helper) {
        BlockPos redstonePos = new BlockPos(2, 1, 5);
        BlockPos enginePos = new BlockPos(2, 2, 5);
        BlockPos woodPipePos = new BlockPos(2, 3, 5);
        BlockPos pipePos = new BlockPos(2, 4, 5);

        // The rig is a column at x=2, z=5, but the framework forces only the structure's chunk and a 6x7 cell
        // straddles a chunk border in about 57% of runs: nothing in the column (engine, pipes, station) ticks until
        // its chunk does. Force the whole cell first, and gate the poll below on it ticking.
        EntityArenaUtil.forceLoadCell(helper);

        // Engine -> WOOD kinesis -> stone kinesis -> station. The wood pipe is load-bearing, not
        // decoration: only wood/diaWood kinesis pipes accept power from an engine, so an engine
        // feeding a stone pipe directly transfers nothing at all.
        TilePipeHolder pipe = placePowerPipe(helper, pipePos, BCTransportItems.PIPE_STONE_POWER.get());
        TilePipeHolder woodPipe = placePowerPipe(helper, woodPipePos, BCTransportItems.PIPE_WOOD_POWER.get());
        RobotStationPluggable plug = install(pipe, Direction.WEST);

        BlockState engineState = BCCoreBlocks.ENGINE_CREATIVE.get().defaultBlockState()
                .setValue(BuildCraftProperties.BLOCK_FACING_6, Direction.UP);
        helper.setBlock(enginePos, engineState);
        helper.setBlock(redstonePos, Blocks.REDSTONE_BLOCK);

        //? if >=1.21.10 {
        TileEngineCreative engine = helper.getBlockEntity(enginePos, TileEngineCreative.class);
        //?} else {
        /*TileEngineCreative engine = helper.getBlockEntity(enginePos);*/
        //?}
        engine.currentOutputIndex = TileEngineCreative.OUTPUTS.length - 1; // 256 MJ/t

        // Same reason as PipeFlowPowerTester: setBlock + onPlacedBy skips the neighbour-changed
        // cascade a real placement triggers, so connections are never computed without this.
        woodPipe.getPipe().markForUpdate();
        pipe.getPipe().markForUpdate();

        BlockPos absPipePos = helper.absolutePos(pipePos);
        // ONE gated poll, not whenStationRegistered with a poll nested in its body: the station registers on the
        // pipe's first tick, so waiting for it is part of the work budget that starts once the cell ticks. The
        // robot is created on the first poll that finds the station (it is never added to the level, so there is
        // nothing to discard). Poll rather than assert once: engine warm-up plus the power flow's 2-tick
        // request/transfer handshake means the first delivery lands a variable number of ticks out, exactly as in
        // PipeFlowPowerTester.
        TestRobot[] robot = { null };
        EntityArenaUtil.tickUntil(helper, EntityArenaUtil.CELL_READY_TICKS + KINESIS_CHARGE_WORK_TICKS,
                EntityArenaUtil.whenCellTicking(helper, EntityArenaUtil.CELL_READY_TICKS, KINESIS_CHARGE_WORK_TICKS,
                        () -> {
                            if (robot[0] == null) {
                                DockingStationPipe station = (DockingStationPipe) RobotManager.registryProvider
                                        .getRegistry(helper.getLevel()).getStation(absPipePos, Direction.WEST);
                                if (station == null) {
                                    return false;
                                }
                                robot[0] = new TestRobot(helper.getLevel());
                                station.takeAsMain(robot[0]);
                                robot[0].dock(station);
                                helper.assertTrue(robot[0].getBattery().getStored() == 0,
                                        "fixture must start drained");
                                return false;
                            }
                            return robot[0].getBattery().getStored() > 0;
                        },
                        () -> "station registered: " + (robot[0] != null) + ", docked robot's battery: "
                                + (robot[0] == null ? "n/a" : robot[0].getBattery().getStored())),
                helper::succeed,
                "a robot docked on a station attached to a powered kinesis pipe has received no MJ — "
                        + "the pipe cannot see the station as a power destination");
    }

    /** The client never runs {@link RobotStationPluggable#onTick()} (it early-returns off-server), so
     *  its copy of the pluggable has no {@code DockingStation} and can only learn the indicator colour
     *  from the network. This pins that the state actually rides the payload: a fresh pluggable rebuilt
     *  from the buffer — with no station attached, exactly like the client's — must still report LINKED.
     *  Without the sync it reports NONE and {@code PlugRobotStationRenderer} draws nothing at all. */
    public static void testRenderStateSurvivesNetworkRoundTrip(GameTestHelper helper) {
        // Distinct from testRenderStateTransitions...'s (1,2,5): the RobotRegistry is a per-level
        // SavedData keyed by (pos, side), and arena cells can be re-used between batches.
        BlockPos relPos = new BlockPos(2, 2, 3);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        RobotStationPluggable server = install(tile, Direction.NORTH);
        BlockPos absPos = helper.absolutePos(relPos);

        whenStationRegistered(helper, absPos, Direction.NORTH, () -> {
            DockingStationPipe station = (DockingStationPipe) RobotManager.registryProvider
                    .getRegistry(helper.getLevel()).getStation(absPos, Direction.NORTH);
            station.takeAsMain(new TestRobot(helper.getLevel()));
            helper.assertTrue(server.getRenderState() == RobotStationPluggable.RobotStationState.LINKED,
                    "server-side precondition: a main-station claim reads LINKED");

            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            server.writeCreationPayload(buf);

            RobotStationPluggable client =
                    new RobotStationPluggable(BCRoboticsPlugs.robotStation, tile, Direction.NORTH, buf);
            helper.assertTrue(client.getStation() == null,
                    "fixture precondition: the rebuilt pluggable has no station, like the client's");
            helper.assertTrue(client.getRenderState() == RobotStationPluggable.RobotStationState.LINKED,
                    "render state must survive the network round-trip — otherwise the client always "
                            + "reads NONE and the available/reserved/linked indicator never renders");
            helper.succeed();
        });
    }

    // ---------- Item pipe handoff smoke ----------

    public static void testItemOutputInjectsIntoPipeNetwork(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(2, 2, 2);
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        install(tile, Direction.DOWN);
        BlockPos absPos = helper.absolutePos(relPos);

        whenStationRegistered(helper, absPos, Direction.DOWN, () -> {
            DockingStationPipe station = (DockingStationPipe) RobotManager.registryProvider
                    .getRegistry(helper.getLevel()).getStation(absPos, Direction.DOWN);

            Object output = station.getItemOutput();
            helper.assertTrue(output instanceof IInjectable,
                    "an item pipe's station must expose its item output as an IInjectable");

            // The output must accept items through injectItem itself, on this LONE pipe with no
            // neighbours: a docked robot is a valid item source by virtue of being docked, so the
            // station's injectable must not inherit PipeFlowItems.canInjectItems (= isConnected(from)),
            // which would refuse everything here. 7.1.x used a synthetic station-side IInjectable whose
            // canInjectItems returned true unconditionally; if this test fails, AIRobotUnload can never
            // fire at a dead-end dock.
            IInjectable injectable = (IInjectable) output;
            ItemStack leftover = injectable.injectItem(new ItemStack(Items.EMERALD, 4), true,
                    Direction.DOWN.getOpposite(), null, 0.04);
            helper.assertTrue(leftover.isEmpty(),
                    "the station output must accept the whole stack on a lone pipe, left over: " + leftover);
            helper.succeed();
        });
    }

    // ---------- Placement BY A PLAYER (not programmatically) ----------

    /**
     * A player right-clicking a bare pipe face with the {@code robot_station} item must leave a
     * {@link RobotStationPluggable} on that face, register its {@link DockingStationPipe}, and consume one
     * item — the only route by which the station ever enters a survival world.
     *
     * <p><b>Why this test exists at all.</b> Every other test in this file (and in
     * {@code ItemRobotPlacementTester}) installs the pluggable programmatically via
     * {@link #install(TilePipeHolder, Direction)}, which constructs {@code RobotStationPluggable} directly and
     * hands it to {@code replacePluggable}. That bypasses the entire item path, so a whole suite could be —
     * and was — green while the item was inert in every player's hand: {@code ItemPluggableSimple.onPlace}
     * returns null when its {@code PluggableDefinition} carries no {@code creator}, and
     * {@code BlockPipeHolder.useItemOn} then silently falls through with no pluggable, no sound and no
     * message. Nothing short of driving the real block-interaction entry point can see that.
     *
     * <p>{@code BlockState.useItemOn(stack, level, player, hand, hitResult)} is the exact method
     * {@code ServerPlayerGameMode} calls first for a right-click on a block; it is public with the same
     * parameter order on all five nodes and only its return type moved
     * ({@code ItemInteractionResult} -> {@code InteractionResult}), so calling it as a statement needs no
     * directive.
     */
    public static void testPlayerPlacesRobotStationByHand(GameTestHelper helper) {
        BlockPos relPos = new BlockPos(2, 2, 4);
        Direction side = Direction.UP;
        TilePipeHolder tile = placeItemPipe(helper, relPos);
        BlockPos absPos = helper.absolutePos(relPos);

        helper.assertTrue(tile.getPluggable(side) == null,
                "precondition: the pipe's " + side + " face starts bare");

        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        ItemStack stack = new ItemStack(BCRoboticsItems.ROBOT_STATION.get(), 2);
        player.setItemInHand(InteractionHand.MAIN_HAND, stack);

        // Aim at the centre of the clicked face. With no pipe connections there are no arms for
        // BlockPipeHolder.resolveTargetFace to prefer, so the hit's own direction is the face that receives
        // the pluggable — the same resolution a real click on a lone pipe gets.
        Vec3 hit = new Vec3(
                absPos.getX() + 0.5 + side.getStepX() * 0.5,
                absPos.getY() + 0.5 + side.getStepY() * 0.5,
                absPos.getZ() + 0.5 + side.getStepZ() * 0.5);
        helper.getLevel().getBlockState(absPos)
                .useItemOn(stack, helper.getLevel(), player, InteractionHand.MAIN_HAND,
                        new BlockHitResult(hit, side, absPos, false));

        helper.assertTrue(tile.getPluggable(side) instanceof RobotStationPluggable,
                "right-clicking a bare pipe face with the robot station item must leave a "
                        + "RobotStationPluggable on that face — found " + tile.getPluggable(side));
        helper.assertTrue(player.getItemInHand(InteractionHand.MAIN_HAND).getCount() == 1,
                "a survival placement must consume exactly one robot station, "
                        + player.getItemInHand(InteractionHand.MAIN_HAND).getCount() + " left of 2");

        // ...and the hand-placed pluggable has to behave like an installed one, i.e. register its station.
        whenStationRegistered(helper, absPos, side, () -> {
            DockingStation station = RobotManager.registryProvider.getRegistry(helper.getLevel())
                    .getStation(absPos, side);
            helper.assertTrue(station instanceof DockingStationPipe,
                    "a hand-placed station must register a DockingStationPipe like any other, got " + station);
            helper.succeed();
        });
    }

    // ---------- Forge-Energy (RF kinesis): converted into the robot battery at the configured ratio ----------

    /** The RF twin of {@link #testKinesisPipeChargesDockedRobot}. An RF kinesis pipe carries FE, not MJ, so the
     *  MJ-only station never charged a robot docked on it ({@code PipeFlowRedstoneFlux} asks the station for
     *  an FE handler and got nothing). With autoconversion on, the station now exposes one that converts into
     *  the robot's charge receiver at {@code mjRfConversionAmount}.
     *
     *  <p>Rig: a test-driven FE source pushes a single known packet into the free face of a wood RF pipe whose
     *  other face carries the station. The ratio is set to the config maximum (0.2 MJ per RF, 5 RF per MJ) so a
     *  default-ratio mix-up cannot pass: 50 FE must land as exactly 10 MJ, no more (lossless) and no less. */
    public static void testRfKinesisPipeChargesDockedRobotAtConfiguredRatio(GameTestHelper helper) {
        RfStationTestSupport.ConfigScope scope = new RfStationTestSupport.ConfigScope(
                BCLibConfig.PowerMode.MJ_AUTOCONVERT_RF, 0.2, false);
        try {
            BlockPos pipePos = new BlockPos(2, 2, 5);
            // The framework forces only the structure's chunk, and the pipe at z=5 can sit in the neighbouring one:
            // its tick (which registers the station and moves the FE) starts only when that chunk ticks. Force the
            // cell, and let the poll's work budget start once it does.
            EntityArenaUtil.forceLoadCell(helper);
            TilePipeHolder pipe = placePowerPipe(helper, pipePos, BCTransportItems.PIPE_WOOD_RF.get());
            install(pipe, Direction.WEST);
            pipe.getPipe().markForUpdate();
            BlockPos absPipePos = helper.absolutePos(pipePos);

            final int feSent = 50;
            final long mjPerRf = MjAPI.MJ / 5;
            final long expectedMj = feSent * mjPerRf;

            TestRobot[] robot = { null };
            boolean[] injected = { false };
            scope.succeedWhen(helper, EntityArenaUtil.CELL_READY_TICKS + RF_CHARGE_WORK_TICKS,
                    EntityArenaUtil.whenCellTicking(helper, EntityArenaUtil.CELL_READY_TICKS, RF_CHARGE_WORK_TICKS, () -> {
                DockingStation station = RobotManager.registryProvider.getRegistry(helper.getLevel())
                        .getStation(absPipePos, Direction.WEST);
                if (station == null) {
                    return false;
                }
                if (robot[0] == null) {
                    robot[0] = new TestRobot(helper.getLevel());
                    station.takeAsMain(robot[0]);
                    robot[0].dock(station);
                    helper.assertTrue(MjAPI.getRfConversion().mjPerRf == mjPerRf,
                            "fixture: the config ratio must resolve to 5 RF per MJ, got "
                                    + MjAPI.getRfConversion().mjPerRf + " micro-MJ per RF");
                    helper.assertTrue(robot[0].getBattery().getStored() == 0, "fixture must start drained");
                    return false;
                }
                if (!injected[0]) {
                    // The pipe's own first tick (which sizes its buffer) can land after the station's, so a
                    // zero-accepted push just means "not configured yet" -- retry next tick.
                    Object source = RfStationTestSupport.pipeEnergyHandler(pipe, Direction.EAST);
                    helper.assertTrue(source != null, "an RF kinesis pipe must expose its FE handler");
                    int accepted = FeHandlerAccess.insert(source, feSent, true);
                    if (accepted > 0) {
                        helper.assertTrue(accepted == feSent,
                                "the wood RF pipe should swallow a " + feSent + " FE packet whole, took "
                                        + accepted);
                        injected[0] = true;
                    }
                    return false;
                }
                long stored = robot[0].getBattery().getStored();
                helper.assertTrue(stored <= expectedMj, "the conversion must be lossless and exact: " + feSent
                        + " FE at 5 RF/MJ is " + expectedMj + " micro-MJ, but the robot holds " + stored);
                if (stored == expectedMj) {
                    RfStationTestSupport.removeStation(helper, absPipePos, Direction.WEST);
                    return true;
                }
                return false;
            }, () -> "station registered: " + (robot[0] != null) + ", FE packet injected: " + injected[0]
                    + ", docked robot's battery: " + (robot[0] == null ? "n/a" : robot[0].getBattery().getStored())
                    + " of " + expectedMj + " micro-MJ expected"),
                    "a robot docked on a station attached to an RF kinesis pipe never received the " + feSent
                    + " FE it was sent as " + expectedMj + " micro-MJ -- the pipe cannot see the station as a "
                    + "Forge-Energy destination");
        } catch (Throwable thrown) {
            scope.close();
            throw thrown;
        }
    }

    /** Every gate on the FE path, plus the "nothing else changed" controls. The FE surface follows the same
     *  rules as every other BC machine: nothing under {@code MJ_ONLY} (its contract is that machines take MJ
     *  exclusively), nothing when {@code disableRfPipe} turns the RF pipes off, and -- like the MJ path -- only
     *  for a robot actually docked, not merely reserving. {@code providesPower()} is what makes
     *  {@code AIRobotRecharge}/{@code AIRobotMain} treat the station as a charger, so it must be true for an RF
     *  station exactly when that station can really deliver (never a charger that cannot charge, or a robot
     *  would fly to it and starve), and must not move for MJ or item stations. A limiter pipe at its off level is
     *  not a charger either, in both units, but an idle charger a robot with no live one waits on, and it switches
     *  back to being a charger the moment it is turned on (#264). */
    public static void testRfStationForgeEnergyIsGatedLikeEveryMachine(GameTestHelper helper) {
        BlockPos rfPos = new BlockPos(1, 2, 2);
        BlockPos mjPos = new BlockPos(3, 2, 2);
        BlockPos itemPos = new BlockPos(5, 2, 2);
        // #264's rig, one row over in the same cell: the two limiter pipes, whose off level is a gate action.
        BlockPos mjLimiterPos = new BlockPos(1, 2, 3);
        BlockPos rfLimiterPos = new BlockPos(3, 2, 3);
        TilePipeHolder rfPipe = placePowerPipe(helper, rfPos, BCTransportItems.PIPE_WOOD_RF.get());
        TilePipeHolder mjPipe = placePowerPipe(helper, mjPos, BCTransportItems.PIPE_STONE_POWER.get());
        TilePipeHolder itemPipe = placeItemPipe(helper, itemPos);
        TilePipeHolder mjLimiterPipe = placePowerPipe(helper, mjLimiterPos, BCTransportItems.PIPE_IRON_POWER.get());
        TilePipeHolder rfLimiterPipe = placePowerPipe(helper, rfLimiterPos, BCTransportItems.PIPE_IRON_RF.get());
        RobotStationPluggable rfPlug = install(rfPipe, Direction.UP);
        RobotStationPluggable mjPlug = install(mjPipe, Direction.UP);
        RobotStationPluggable itemPlug = install(itemPipe, Direction.UP);
        install(mjLimiterPipe, Direction.UP);
        RobotStationPluggable rfLimiterPlug = install(rfLimiterPipe, Direction.UP);
        BlockPos rfAbs = helper.absolutePos(rfPos);
        BlockPos mjAbs = helper.absolutePos(mjPos);
        BlockPos itemAbs = helper.absolutePos(itemPos);
        BlockPos mjLimiterAbs = helper.absolutePos(mjLimiterPos);
        BlockPos rfLimiterAbs = helper.absolutePos(rfLimiterPos);

        EntityArenaUtil.tickUntil(helper, EntityArenaUtil.CELL_READY_TICKS + FE_GATE_WORK_TICKS,
                EntityArenaUtil.whenCellTicking(helper, EntityArenaUtil.CELL_READY_TICKS, FE_GATE_WORK_TICKS,
                        () -> {
                            IRobotRegistry registry = RobotManager.registryProvider.getRegistry(helper.getLevel());
                            return registry.getStation(rfAbs, Direction.UP) != null
                                    && registry.getStation(mjAbs, Direction.UP) != null
                                    && registry.getStation(itemAbs, Direction.UP) != null
                                    && registry.getStation(mjLimiterAbs, Direction.UP) != null
                                    && registry.getStation(rfLimiterAbs, Direction.UP) != null;
                        }),
                () -> {
                    IRobotRegistry registry = RobotManager.registryProvider.getRegistry(helper.getLevel());
                    DockingStationPipe rfStation = (DockingStationPipe) registry.getStation(rfAbs, Direction.UP);
                    DockingStationPipe mjStation = (DockingStationPipe) registry.getStation(mjAbs, Direction.UP);
                    DockingStationPipe itemStation = (DockingStationPipe) registry.getStation(itemAbs, Direction.UP);
                    DockingStationPipe mjLimiterStation =
                            (DockingStationPipe) registry.getStation(mjLimiterAbs, Direction.UP);
                    DockingStationPipe rfLimiterStation =
                            (DockingStationPipe) registry.getStation(rfLimiterAbs, Direction.UP);
                    TestRobot robot = new TestRobot(helper.getLevel());
                    rfStation.takeAsMain(robot);
                    robot.dock(rfStation);

                    RfStationTestSupport.ConfigScope scope = new RfStationTestSupport.ConfigScope(
                            BCLibConfig.PowerMode.MJ_ONLY, 0.1, false);
                    try {
                        // MJ_ONLY: no FE surface, and the station is not a charger.
                        helper.assertTrue(rfPlug.getInternalCapability(CapUtil.CAP_ENERGY) == null,
                                "MJ_ONLY: a docked RF station must not expose Forge Energy");
                        helper.assertTrue(!rfStation.providesPower(),
                                "MJ_ONLY: an RF station cannot charge, so it must not advertise power");

                        // disableRfPipe: the whole RF pipe feature is off.
                        scope.apply(BCLibConfig.PowerMode.MJ_AUTOCONVERT_RF, 0.1, true);
                        helper.assertTrue(rfPlug.getInternalCapability(CapUtil.CAP_ENERGY) == null,
                                "disableRfPipe: a docked RF station must not expose Forge Energy");
                        helper.assertTrue(!rfStation.providesPower(),
                                "disableRfPipe: an RF station must not advertise power");

                        // Enabled + docked: the converting handler.
                        scope.apply(BCLibConfig.PowerMode.MJ_AUTOCONVERT_RF, 0.1, false);
                        helper.assertTrue(rfStation.providesPower(),
                                "an RF kinesis station must advertise power so AIRobotRecharge targets it");
                        Object fe = rfPlug.getInternalCapability(CapUtil.CAP_ENERGY);
                        helper.assertTrue(fe != null, "autoconvert + docked: the RF station must expose Forge Energy");
                        long mjPerRf = MjAPI.getRfConversion().mjPerRf;
                        helper.assertTrue(mjPerRf == MjAPI.MJ / 10, "fixture: default ratio is 10 RF per MJ");
                        long capacityFe = FeHandlerAccess.capacity(fe);
                        helper.assertTrue(capacityFe == robot.getBattery().getCapacity() / mjPerRf,
                                "the handler's capacity is the robot's, in FE: " + capacityFe);

                        int simulated = FeHandlerAccess.insert(fe, 100, false);
                        helper.assertTrue(simulated == 100, "a simulated 100 FE insert must report 100, got "
                                + simulated);
                        helper.assertTrue(robot.getBattery().getStored() == 0,
                                "a simulated (rolled-back) insert must not charge the robot");
                        int committed = FeHandlerAccess.insert(fe, 100, true);
                        helper.assertTrue(committed == 100, "a committed 100 FE insert must report 100, got "
                                + committed);
                        helper.assertTrue(robot.getBattery().getStored() == 100 * mjPerRf,
                                "100 FE at 10 RF/MJ is exactly 10 MJ, the robot holds "
                                        + robot.getBattery().getStored());
                        helper.assertTrue(FeHandlerAccess.stored(fe) == 100,
                                "the handler must read the robot's charge back in FE");
                        helper.assertTrue(FeHandlerAccess.extract(fe, 50) == 0,
                                "the robot is not an FE source: nothing may be extracted");

                        // Reserved but not docked: no charge path, but the station still advertises power.
                        robot.undock();
                        helper.assertTrue(rfPlug.getInternalCapability(CapUtil.CAP_ENERGY) == null,
                                "reserved-but-undocked: no Forge Energy surface (same gate as the MJ path)");
                        helper.assertTrue(rfStation.providesPower(),
                                "an RF station advertises power whether or not a robot is parked on it");

                        // Controls: nothing moved for MJ kinesis or item pipes.
                        TestRobot mjRobot = new TestRobot(helper.getLevel());
                        mjStation.takeAsMain(mjRobot);
                        mjRobot.dock(mjStation);
                        helper.assertTrue(mjPlug.getInternalCapability(CapUtil.CAP_ENERGY) == null,
                                "an MJ kinesis station must never expose Forge Energy");
                        helper.assertTrue(mjPlug.getInternalCapability(MjAPI.CAP_RECEIVER) != null,
                                "an MJ kinesis station still exposes its MJ receiver");
                        helper.assertTrue(mjStation.providesPower(), "an MJ kinesis station still provides power");
                        helper.assertTrue(itemPlug.getInternalCapability(CapUtil.CAP_ENERGY) == null,
                                "an item-pipe station must never expose Forge Energy");
                        helper.assertTrue(!itemStation.providesPower(), "an item-pipe station provides no power");
                        helper.assertTrue(!itemStation.isIdleCharger(),
                                "an item-pipe station is never a charger, not even an idle one");

                        // #264: a limiter pipe at its off level is not a charger (providesPower() is what
                        // AIRobotRecharge searches on), but it IS an idle charger: a robot with no live charger
                        // waits on it (isIdleCharger) instead of working on until it shuts down for good, and
                        // charges the moment the pipe comes back on. The FE surface of a docked robot stays open
                        // while off, like the MJ one: the off flow pushes nothing through it, but it still reads
                        // the robot's demand there, and the Power Requested trigger on that may be what switches
                        // the pipe back on.
                        TestRobot rfLimiterRobot = new TestRobot(helper.getLevel());
                        rfLimiterStation.takeAsMain(rfLimiterRobot);
                        rfLimiterRobot.dock(rfLimiterStation);
                        helper.assertTrue(mjLimiterStation.providesPower(),
                                "an iron kinesis limiter at its on level is a charger");
                        helper.assertTrue(!mjLimiterStation.isIdleCharger(),
                                "at its on level the kinesis limiter is a live charger, not an idle one");
                        helper.assertTrue(rfLimiterStation.providesPower(),
                                "an iron RF limiter at its on level is a charger");
                        helper.assertTrue(!rfLimiterStation.isIdleCharger(),
                                "at its on level the RF limiter is a live charger, not an idle one");
                        helper.assertTrue(rfLimiterPlug.getInternalCapability(CapUtil.CAP_ENERGY) != null,
                                "and a robot docked on it gets the converting Forge Energy surface");

                        setLimiterLevel(mjLimiterPipe, BCTransportStatements.ACTION_IRON_POWER_LIMIT[0]);
                        setLimiterLevel(rfLimiterPipe, BCTransportStatements.ACTION_IRON_RF_LIMIT[0]);
                        helper.assertTrue(!mjLimiterStation.providesPower(),
                                "an iron kinesis limiter switched to its off level is not a charger");
                        helper.assertTrue(mjLimiterStation.isIdleCharger(),
                                "switched off, the kinesis limiter is an idle charger: a robot with no live one waits on it");
                        helper.assertTrue(!rfLimiterStation.providesPower(),
                                "an iron RF limiter switched to its off level is not a charger");
                        helper.assertTrue(rfLimiterStation.isIdleCharger(),
                                "switched off, the RF limiter is an idle charger too");
                        helper.assertTrue(rfLimiterPlug.getInternalCapability(CapUtil.CAP_ENERGY) != null,
                                "but the docked robot's Forge Energy surface stays, so its demand is still read");

                        setLimiterLevel(mjLimiterPipe,
                                BCTransportStatements.ACTION_IRON_POWER_LIMIT[
                                        BCTransportStatements.ACTION_IRON_POWER_LIMIT.length - 1]);
                        setLimiterLevel(rfLimiterPipe,
                                BCTransportStatements.ACTION_IRON_RF_LIMIT[
                                        BCTransportStatements.ACTION_IRON_RF_LIMIT.length - 1]);
                        helper.assertTrue(mjLimiterStation.providesPower(),
                                "switched back on, the kinesis limiter is a charger again");
                        helper.assertTrue(!mjLimiterStation.isIdleCharger(),
                                "and a live charger only, no longer an idle one");
                        helper.assertTrue(rfLimiterStation.providesPower(),
                                "switched back on, the RF limiter is a charger again");
                        helper.assertTrue(!rfLimiterStation.isIdleCharger(),
                                "and a live charger only, no longer an idle one");

                        // The gate is read live: back to MJ_ONLY with a docked robot closes it again.
                        robot.dock(rfStation);
                        scope.apply(BCLibConfig.PowerMode.MJ_ONLY, 0.1, false);
                        helper.assertTrue(rfPlug.getInternalCapability(CapUtil.CAP_ENERGY) == null,
                                "flipping back to MJ_ONLY must close the Forge Energy surface again");
                    } finally {
                        scope.close();
                        RfStationTestSupport.removeStation(helper, rfAbs, Direction.UP);
                        RfStationTestSupport.removeStation(helper, mjAbs, Direction.UP);
                        RfStationTestSupport.removeStation(helper, itemAbs, Direction.UP);
                        RfStationTestSupport.removeStation(helper, mjLimiterAbs, Direction.UP);
                        RfStationTestSupport.removeStation(helper, rfLimiterAbs, Direction.UP);
                    }
                    helper.succeed();
                },
                "the RF / MJ / item / limiter stations never registered");
    }

    /** Sets a limiter pipe's level the way a gate's action does: {@code PipeEventActionActivate} makes the behaviour
     *  reconfigure its flow itself, so the pipe's answer is immediate (the off level is index 0 of the limit list,
     *  the full rate the last -- the list runs from the lowest limit up). */
    private static void setLimiterLevel(TilePipeHolder pipe, IAction action) {
        pipe.fireEvent(new PipeEventActionActivate(pipe, action, new IStatementParameter[0], EnumPipePart.CENTER));
    }

    /** Minimal concrete {@link EntityRobotBase} for tests — a real {@link MjBattery} and dock-state
     *  bookkeeping, everything else stubbed. Reusable fixture for Ph3's future entity tests too. */
    static class TestRobot extends EntityRobotBase {
        // Must NOT default to NULL_ROBOT_ID: DockingStation#take/takeAsMain store getRobotId() verbatim
        // as the station's robotTakingId, so a sentinel-ID robot would make isTaken() read false right
        // after taking. Real robots get their ID from RobotRegistry#registerRobot; these tests bypass
        // registration entirely (going straight through the station), so each instance self-assigns one.
        private static long nextTestId = 1;

        private final MjBattery battery = new MjBattery(1_000_000L * MjAPI.MJ);
        /** A plain battery receiver, not {@code EntityRobot}'s latching one: {@code getChargeReceiver} is
         *  abstract on {@code EntityRobotBase} (typing it against {@code IMjReceiver} is what keeps
         *  {@code buildcraft.api} free of any {@code buildcraft.lib} import), and this fixture has no sleep
         *  indicator to keep awake. It is still an {@code IMjReadable} by inheritance, which is what the
         *  {@code TriggerPower} path needs. */
        private final MjBatteryReceiver chargeReceiver = new MjBatteryReceiver(battery);
        private long robotId = nextTestId++;
        private DockingStation dockingStation;
        private DockingStation mainStation;

        TestRobot(Level level) {
            // EntityRobotBase sits on bare Entity now, so it needs a real registered EntityType rather than
            // the old hard-coded vanilla placeholder. Reusing the robot's own type keeps the fixture's
            // dimensions and tracking identical to the entity these tests stand in for.
            super(BCRoboticsEntities.ROBOT.get(), level);
        }

        @Override
        public ItemStack getHeldItem() {
            return ItemStack.EMPTY;
        }

        @Override
        public int getInventorySize() {
            return 0;
        }

        @Override
        public ItemStack getInventoryStack(int slot) {
            return ItemStack.EMPTY;
        }

        @Override
        public void setInventoryStack(int slot, ItemStack stack) {
        }

        @Override
        public void setItemInUse(ItemStack stack) {
        }

        @Override
        public void setItemActive(boolean b) {
        }

        @Override
        public boolean isMoving() {
            return false;
        }

        @Override
        public DockingStation getLinkedStation() {
            return mainStation;
        }

        @Override
        public RedstoneBoardRobot getBoard() {
            return null;
        }

        @Override
        public void aimItemAt(float yaw, float pitch) {
        }

        @Override
        public void aimItemAt(BlockPos pos) {
        }

        @Override
        public float getAimYaw() {
            return 0;
        }

        @Override
        public float getAimPitch() {
            return 0;
        }

        @Override
        public MjBattery getBattery() {
            return battery;
        }

        @Override
        public IMjReceiver getChargeReceiver() {
            return chargeReceiver;
        }

        @Override
        public DockingStation getDockingStation() {
            return dockingStation;
        }

        @Override
        public void dock(DockingStation station) {
            this.dockingStation = station;
        }

        @Override
        public void undock() {
            this.dockingStation = null;
        }

        @Override
        public IZone getZoneToWork() {
            return null;
        }

        @Override
        public IZone getZoneToLoadUnload() {
            return null;
        }

        @Override
        public boolean containsItems() {
            return false;
        }

        @Override
        public boolean hasFreeSlot() {
            return true;
        }

        /** Inert transactor — this fixture carries no real cargo; the picker/carrier transfer AIs get their
         *  integration coverage through EntityRobot-backed game tests instead. */
        @Override
        public buildcraft.api.inventory.IItemTransactor getTransactor() {
            return new buildcraft.api.inventory.IItemTransactor() {
                @Override
                public net.minecraft.world.item.ItemStack insert(net.minecraft.world.item.ItemStack stack,
                        boolean allOrNone, boolean simulate) {
                    return stack;
                }

                @Override
                public net.minecraft.world.item.ItemStack extract(buildcraft.api.core.IStackFilter filter,
                        int min, int max, boolean simulate) {
                    return net.minecraft.world.item.ItemStack.EMPTY;
                }
            };
        }

        @Override
        public void unreachableEntityDetected(net.minecraft.world.entity.Entity entity) {
        }

        @Override
        public boolean isKnownUnreachable(net.minecraft.world.entity.Entity entity) {
            return false;
        }

        @Override
        public long getRobotId() {
            return robotId;
        }

        @Override
        public void setUniqueRobotId(long robotId) {
            this.robotId = robotId;
        }

        @Override
        public IRobotRegistry getRegistry() {
            return RobotManager.registryProvider.getRegistry(level());
        }

        @Override
        public void releaseResources() {
            getRegistry().releaseResources(this);
        }

        @Override
        public ItemStack receiveItem(net.minecraft.world.level.block.entity.BlockEntity tile, ItemStack stack) {
            return stack;
        }

        @Override
        public void setMainStation(DockingStation station) {
            this.mainStation = station;
        }

        // EntityRobotBase implements IFluidHandlerAdv — none of these tests touch fluid transfer, so
        // every method here is an inert stub.
        @Override
        public int getTanks() {
            return 0;
        }

        @Override
        public buildcraft.api.fluids.BCFluidStack getFluidInTank(int tank) {
            return buildcraft.api.fluids.BCFluidStack.EMPTY;
        }

        @Override
        public int getTankCapacity(int tank) {
            return 0;
        }

        @Override
        public int fill(buildcraft.api.fluids.BCFluidStack resource, boolean simulate) {
            return 0;
        }

        @Override
        public buildcraft.api.fluids.BCFluidStack drain(buildcraft.api.fluids.BCFluidStack resource, boolean simulate) {
            return buildcraft.api.fluids.BCFluidStack.EMPTY;
        }

        @Override
        public buildcraft.api.fluids.BCFluidStack drain(int maxDrain, boolean simulate) {
            return buildcraft.api.fluids.BCFluidStack.EMPTY;
        }

        @Override
        public buildcraft.api.fluids.BCFluidStack drain(buildcraft.api.core.IFluidFilter filter, int maxDrain,
                boolean simulate) {
            return buildcraft.api.fluids.BCFluidStack.EMPTY;
        }

        //? if >=1.21.10 {
        @Override
        public boolean hurtServer(ServerLevel level, DamageSource source, float damage) {
            return false;
        }
        //?}

        @Override
        protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
            // Bare Entity seeds its own synched-data entries before this hook runs and EntityRobotBase's
            // own body is empty, so this fixture defines nothing and calls nothing. (Under the old
            // LivingEntity base a super call was mandatory here — its fixed slots, health and flags among
            // them, were otherwise left undefined and the entity threw "has not defined synched data
            // value N" at spawn.)
        }

        // Bare Entity declares BOTH of these protected abstract on every node, so both branches are
        // required. (Under the old LivingEntity base the 1.21.1 branch was omitted, because LivingEntity
        // there already supplied concrete PUBLIC CompoundTag overrides that a protected re-declaration
        // would have illegally narrowed.)
        //? if >=1.21.10 {
        @Override
        protected void readAdditionalSaveData(ValueInput input) {
        }

        @Override
        protected void addAdditionalSaveData(ValueOutput output) {
        }
        //?} else {
        /*@Override
        protected void readAdditionalSaveData(CompoundTag input) {
        }

        @Override
        protected void addAdditionalSaveData(CompoundTag output) {
        }*/
        //?}
    }
}
