/*
 * Copyright (c) 2026 the BuildCraftUnofficial contributors
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.transport.pipe.flow;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import buildcraft.api.core.EnumPipePart;
import buildcraft.api.properties.BuildCraftProperties;
import buildcraft.api.statements.IAction;
import buildcraft.api.statements.IStatementParameter;
import buildcraft.api.transport.pipe.PipeEventActionActivate;

import buildcraft.core.BCCoreBlocks;
import buildcraft.core.tile.TileEngineCreative;
import buildcraft.core.tile.TilePowerConsumerTester;

import buildcraft.lib.test.EntityArenaUtil;

import buildcraft.platform.transfer.BCTransaction;

import buildcraft.transport.BCTransportBlocks;
import buildcraft.transport.BCTransportItems;
import buildcraft.transport.BCTransportStatements;
import buildcraft.transport.tile.TilePipeHolder;

/** End-to-end test for the power-pipe flow chain.
 *
 *  <p>The "gaps in the energy stream" regression that prompted this test was rooted
 *  in the client-side renderer's geometry math; the geometry helper is unit-tested
 *  directly in {@code PipeFlowRendererPowerGeometryTester}, which is the actual
 *  regression catcher. This game test exists as the server-side bookend — pinning
 *  that the engine→wood-diamond→diamond→tester transfer chain itself still works,
 *  so a future change to {@link PipeFlowPower#onTick()} or one of the hand-offs
 *  (engine→pipe / pipe→pipe / pipe→tile) can't silently break power transport
 *  without anyone noticing.
 *
 *  <p>Sink is a {@link TilePowerConsumerTester}; it
 *  beats a bounded sink (e.g. Dynamo MJ) because the dynamo's MAX_MJ battery fills
 *  in ~4 ticks at 256 MJ/t and the chain stops, making the assertion race-sensitive
 *  to pipe tick ordering. */
public class PipeFlowPowerTester {

    /** Both chain polls' two budgets, which must not share a clock: {@code EntityArenaUtil.CELL_READY_TICKS} for the
     *  arena cell's chunks to start ticking (asynchronous, so the machine's, not the engine's), then
     *  {@code CHAIN_WORK_TICKS} for the redstone poll, the engine's warm-up and the chain's hand-offs after that. A
     *  poll's budget is the sum of the two, read as such by {@code GameTestPollBudgetTester}; the manifest's
     *  {@code max_ticks} stays above it. */
    private static final int CHAIN_WORK_TICKS = 140;

    /** Creative engine at max output → wood diamond power pipe → diamond power pipe
     *  → power tester. Verifies that, within {@code CHAIN_WORK_TICKS} of the cell ticking (the redstone poll +
     *  engine warm-up + 2-tick query-chain propagation), the tester has received
     *  at least one tick of power. */
    public static void testEngineThroughDiamondPipesPowersTester(GameTestHelper helper) {
        BlockPos redstonePos    = new BlockPos(2, 1, 2);
        BlockPos enginePos      = new BlockPos(2, 2, 2);
        BlockPos woodPipePos    = new BlockPos(2, 3, 2);
        BlockPos diamondPipePos = new BlockPos(2, 4, 2);
        BlockPos testerPos      = new BlockPos(2, 5, 2);

        // The chain is a single column, but the framework forces only the structure's chunk and the column can sit in
        // the neighbouring one: nothing in it (the engine, the pipes, the tester) ticks until that chunk does.
        EntityArenaUtil.forceLoadCell(helper);
        helper.setBlock(testerPos, BCCoreBlocks.POWER_TESTER.get());
        TilePipeHolder diamondPipe = placePowerPipe(helper, diamondPipePos, BCTransportItems.PIPE_DIAMOND_POWER.get());
        TilePipeHolder woodPipe    = placePowerPipe(helper, woodPipePos,    BCTransportItems.PIPE_DIAMOND_WOOD_POWER.get());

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

        // Connection bookkeeping isn't established by setBlock+onPlacedBy alone — the
        // normal place-pipe-with-item flow relies on the neighbour-changed cascade
        // that follows a player-placement to drive Pipe.markForUpdate(). Trigger it
        // explicitly so the pipes pick up their neighbours on the first tick.
        woodPipe.getPipe().markForUpdate();
        diamondPipe.getPipe().markForUpdate();

        // Poll every tick until the tester has received SOME power, on observed state and never a tick count: pipe BE
        // ticking starts a variable number of ticks in, so a single-shot delayed assertion is flaky. The work budget
        // starts only once the cell is ticking, so a slow chunk promotion is not charged to the engine, and a cell
        // that never ticks fails as the machine's.
        EntityArenaUtil.tickUntil(helper, EntityArenaUtil.CELL_READY_TICKS + CHAIN_WORK_TICKS,
                EntityArenaUtil.whenCellTicking(helper, EntityArenaUtil.CELL_READY_TICKS, CHAIN_WORK_TICKS, () -> {
                    //? if >=1.21.10 {
                    TilePowerConsumerTester tester = helper.getBlockEntity(testerPos, TilePowerConsumerTester.class);
                    //?} else {
                    /*TilePowerConsumerTester tester = helper.getBlockEntity(testerPos);*/
                    //?}
                    return readTesterTotal(tester) > 0;
                }, () -> "the power tester has not received MJ through the engine→pipe chain, the diamond pipe reads "
                        + describeFlow("diamond", (PipeFlowPower) diamondPipe.getPipe().getFlow(), diamondPipe)),
                helper::succeed,
                "power never flowed through the engine→pipe chain into the tester");
    }

    /** Regression guard for the "MJ flow invisible in straight kinesis runs" bug
     *  (investigation 2026-06-17). A straight pipe at steady state holds a constant,
     *  non-zero {@code displayPower} server-side, but it only re-syncs to the client via a
     *  {@code NET_POWER_AMOUNTS} delta when that value CHANGES (the {@code didChange} gate) —
     *  which never happens once steady. So the client's only chance to see the value is the
     *  initial update-tag, which on first-track/relog is applied through the
     *  {@link PipeFlowPower#PipeFlowPower(buildcraft.api.transport.pipe.IPipe, net.minecraft.nbt.CompoundTag)}
     *  CONSTRUCTOR (TilePipeHolder.readData → new Pipe → loadFlow), NOT {@code readFromNbt}.
     *  Before the fix the constructor dropped displayPower, leaving steady straight pipes
     *  rendered invisibly while jittering junctions (continuous deltas) stayed visible.
     *
     *  <p>This drives a real engine→wood→stone→tester chain to steady state, then simulates
     *  the client first-sync reconstruction and asserts the rebuilt pipe preserves the
     *  server's displayPower. */
    public static void testPowerDisplaySurvivesClientResync(GameTestHelper helper) {
        BlockPos redstonePos = new BlockPos(2, 1, 2);
        BlockPos enginePos   = new BlockPos(2, 2, 2);
        BlockPos woodPos     = new BlockPos(2, 3, 2);
        BlockPos stonePos    = new BlockPos(2, 4, 2);
        BlockPos testerPos   = new BlockPos(2, 5, 2);

        // The chain is a single column, but the framework forces only the structure's chunk and the column can sit in
        // the neighbouring one: nothing in it (the engine, the pipes, the tester) ticks until that chunk does.
        EntityArenaUtil.forceLoadCell(helper);
        helper.setBlock(testerPos, BCCoreBlocks.POWER_TESTER.get());
        TilePipeHolder stone = placePowerPipe(helper, stonePos, BCTransportItems.PIPE_STONE_POWER.get());
        TilePipeHolder wood  = placePowerPipe(helper, woodPos,  BCTransportItems.PIPE_WOOD_POWER.get());

        BlockState engineState = BCCoreBlocks.ENGINE_CREATIVE.get().defaultBlockState()
                .setValue(BuildCraftProperties.BLOCK_FACING_6, Direction.UP);
        helper.setBlock(enginePos, engineState);
        helper.setBlock(redstonePos, Blocks.REDSTONE_BLOCK);

        //? if >=1.21.10 {
        TileEngineCreative engine = helper.getBlockEntity(enginePos, TileEngineCreative.class);
        //?} else {
        /*TileEngineCreative engine = helper.getBlockEntity(enginePos);*/
        //?}
        engine.currentOutputIndex = 3; // 8 MJ/t — matches the user's 160 MJ/s combustion engine

        wood.getPipe().markForUpdate();
        stone.getPipe().markForUpdate();

        // Two phases on observed state, never a tick count: wait until the chain is carrying power (the work budget
        // starts only once the cell is ticking, so a slow chunk promotion is not charged to the engine), then check
        // the property once. The check used to sit inside the wait, where a failure just retried until the watchdog.
        EntityArenaUtil.tickUntil(helper, EntityArenaUtil.CELL_READY_TICKS + CHAIN_WORK_TICKS,
                EntityArenaUtil.whenCellTicking(helper, EntityArenaUtil.CELL_READY_TICKS, CHAIN_WORK_TICKS, () -> {
                    //? if >=1.21.10 {
                    TilePowerConsumerTester tester = helper.getBlockEntity(testerPos, TilePowerConsumerTester.class);
                    //?} else {
                    /*TilePowerConsumerTester tester = helper.getBlockEntity(testerPos);*/
                    //?}
                    PipeFlowPower stoneFlow = (PipeFlowPower) stone.getPipe().getFlow();
                    return readTesterTotal(tester) > 0 && stoneFlow.getSection(Direction.UP).displayPower > 0;
                }, () -> "power not flowing through the engine→wood→stone→tester chain, the stone pipe reads "
                        + describeFlow("stone", (PipeFlowPower) stone.getPipe().getFlow(), stone)),
                () -> {
                    PipeFlowPower stoneFlow = (PipeFlowPower) stone.getPipe().getFlow();
                    int serverDp = stoneFlow.getSection(Direction.UP).displayPower;

                    // Reproduce the client first-sync/relog rebuild: writeToNbt (as the update tag does),
                    // then reconstruct through the constructor (new Pipe → loadFlow → PipeFlowPower::new).
                    net.minecraft.nbt.CompoundTag flowNbt = stoneFlow.writeToNbt();
                    PipeFlowPower rebuilt = new PipeFlowPower(stone.getPipe(), flowNbt);
                    int clientDp = rebuilt.getSection(Direction.UP).displayPower;

                    helper.assertTrue(clientDp == serverDp,
                            "client first-sync must preserve displayPower (else steady straight pipes render"
                            + " invisibly): serverDp=" + serverDp + " clientDp=" + clientDp);
                    helper.succeed();
                },
                "power never flowed through the engine→wood→stone→tester chain");
    }

    /** #261: a limiter pipe switched off (the iron and diamond kinesis and RF pipes at their last setting) carries
     *  nothing. It used to stop only asking the pipe before it for power: what it still held it handed on, and what
     *  a pipe pushed at it on an earlier request it took. The 1.12.2 flows have the same gap, so this is a fix the
     *  original lacks. It still records what is asked of it, by a pipe or by the machine beside it: a gate's Power
     *  Requested trigger reads that, and such a gate may be what switches the limiter back on.
     *  Rig, once per unit: an iron limiter with a stone pipe south of it (the pipe that asks) and one east of it
     *  (the pipe before it, which it asks in turn), and for MJ a power tester (a machine that always wants power)
     *  north of it. No block ticks; the limiter's flow is ticked by hand, holding power on its north side that the
     *  south pipe asked for. */
    public static void testLimiterSwitchedOffCarriesNothing(GameTestHelper helper) {
        limiterSwitchedOffCarriesNothing(helper, "MJ", BCTransportItems.PIPE_IRON_POWER.get(),
                BCTransportItems.PIPE_STONE_POWER.get(), BCTransportStatements.ACTION_IRON_POWER_LIMIT[0],
                new BlockPos(1, 2, 1), true);
        limiterSwitchedOffCarriesNothing(helper, "RF", BCTransportItems.PIPE_IRON_RF.get(),
                BCTransportItems.PIPE_STONE_RF.get(), BCTransportStatements.ACTION_IRON_RF_LIMIT[0],
                new BlockPos(3, 2, 1), false);
        helper.succeed();
    }

    private static void limiterSwitchedOffCarriesNothing(GameTestHelper helper, String unit, Item limiterItem,
            Item nextItem, IAction switchOff, BlockPos limiterPos, boolean machineNorth) {
        final long amount = 4;
        if (machineNorth) {
            helper.setBlock(limiterPos.north(), BCCoreBlocks.POWER_TESTER.get());
        }
        TilePipeHolder limiterTile = placePowerPipe(helper, limiterPos, limiterItem);
        TilePipeHolder nextTile = placePowerPipe(helper, limiterPos.south(), nextItem);
        TilePipeHolder beforeTile = placePowerPipe(helper, limiterPos.east(), nextItem);
        limiterTile.getPipe().refreshConnections();
        nextTile.getPipe().refreshConnections();
        beforeTile.getPipe().refreshConnections();
        AbstractPipeFlowPower before = (AbstractPipeFlowPower) beforeTile.getPipe().getFlow();
        before.reconfigure();
        AbstractPipeFlowPower.Section asked = before.getSection(Direction.WEST);
        AbstractPipeFlowPower limiter = (AbstractPipeFlowPower) limiterTile.getPipe().getFlow();
        AbstractPipeFlowPower next = (AbstractPipeFlowPower) nextTile.getPipe().getFlow();
        limiter.reconfigure();
        next.reconfigure();

        long passedOn = handOn(limiter, next, amount);
        helper.assertTrue(passedOn == amount, unit + " fixture: a limiter that is on must hand the " + amount
                + " it holds to the pipe that asked; it handed on " + passedOn);
        helper.assertTrue(asked.nextPowerQuery > 0,
                unit + " fixture: a limiter that is on must ask the pipe before it for what is asked of it");
        asked.nextPowerQuery = 0;
        // ... and that tick recorded the machine's demand too: only what the off tick records may count below.
        limiter.getSection(Direction.NORTH).nextPowerQuery = 0;

        // The gate's "off" action, as GateLogic fires it: the limiter reconfigures its flow itself.
        limiterTile.fireEvent(new PipeEventActionActivate(limiterTile, switchOff, new IStatementParameter[0],
                EnumPipePart.CENTER));
        helper.assertTrue(limiter.disabled, unit + " fixture: the off action must reach the flow");

        passedOn = handOn(limiter, next, amount);
        helper.assertTrue(passedOn == 0,
                unit + ": a limiter switched off must hand nothing on; the next pipe got " + passedOn);
        helper.assertTrue(asked.nextPowerQuery == 0, unit + ": a limiter switched off must not ask the pipe before it"
                + " for power; it asked for " + asked.nextPowerQuery);
        helper.assertTrue(limiter.getSection(Direction.NORTH).internalPower == amount,
                unit + ": what it held when switched off stays in it; it holds "
                        + limiter.getSection(Direction.NORTH).internalPower);

        if (machineNorth) {
            // That tick asked the machine what it wants, as every tick does.
            helper.assertTrue(limiter.getSection(Direction.NORTH).nextPowerQuery > 0,
                    unit + ": a limiter switched off must still record what the machine beside it wants, for the"
                            + " Power Requested trigger; it recorded nothing (or never connected to the machine)");
        }

        long turnedAway = limiter.getSection(Direction.SOUTH).receivePowerInternal(amount);
        helper.assertTrue(turnedAway == amount, unit + ": a limiter switched off must take nothing a pipe pushes at it;"
                + " it turned away " + turnedAway + " of " + amount);

        limiter.requestPower(Direction.SOUTH, amount);
        helper.assertTrue(limiter.getSection(Direction.SOUTH).nextPowerQuery == amount,
                unit + ": a limiter switched off must still record the " + amount + " asked of it, for the Power"
                        + " Requested trigger; it recorded " + limiter.getSection(Direction.SOUTH).nextPowerQuery);

        // No limiter pipe takes power from a machine today, but switching off is open to any pipe behaviour: one
        // that does take from machines must refuse them as well.
        limiter.isReceiver = true;
        long taken;
        if (limiter instanceof PipeFlowRedstoneFlux rf) {
            try (BCTransaction tx = BCTransaction.openRoot()) {
                taken = rf.getSection(Direction.SOUTH).insert((int) amount, tx);
                tx.commit();
            }
        } else {
            PipeFlowPower.Section section = ((PipeFlowPower) limiter).getSection(Direction.SOUTH);
            taken = amount - section.receivePower(amount, false);
            helper.assertTrue(section.receivePower(amount, true) == amount,
                    unit + ": nor may it say it would take any when a machine asks first");
        }
        helper.assertTrue(taken == 0, unit + ": a pipe switched off must take nothing from a machine; it took " + taken);
    }

    /** Gives {@code from}'s north side {@code amount} to hold and its south side a request for as much, runs its
     *  tick, and returns what reached the north side of {@code to}, the pipe south of it. */
    private static long handOn(AbstractPipeFlowPower from, AbstractPipeFlowPower to, long amount) {
        from.stepSections();
        to.stepSections();
        from.getSection(Direction.NORTH).internalPower = amount;
        from.getSection(Direction.SOUTH).powerQuery = amount;
        AbstractPipeFlowPower.Section into = to.getSection(Direction.NORTH);
        long before = into.internalNextPower;
        from.onTick();
        return into.internalNextPower - before;
    }

    private static TilePipeHolder placePowerPipe(GameTestHelper helper, BlockPos pos, Item pipeItem) {
        helper.setBlock(pos, BCTransportBlocks.PIPE_HOLDER.get());
        //? if >=1.21.10 {
        TilePipeHolder tile = helper.getBlockEntity(pos, TilePipeHolder.class);
        //?} else {
        /*TilePipeHolder tile = helper.getBlockEntity(pos);*/
        //?}
        tile.onPlacedBy(null, new ItemStack(pipeItem));
        return tile;
    }

    /** Sniffs the tester's debug output for a non-zero "Total received" line — avoids
     *  needing a package-private accessor on the tester just for tests. Returns 1
     *  if any power has arrived, 0 otherwise. */
    private static long readTesterTotal(TilePowerConsumerTester tester) {
        java.util.List<String> left = new java.util.ArrayList<>();
        java.util.List<String> right = new java.util.ArrayList<>();
        tester.getDebugInfo(left, right, Direction.UP);
        for (String line : left) {
            if (line.startsWith("Total received") && !line.contains(" 0 ")) return 1;
        }
        return 0;
    }

    private static String describeFlow(String label, PipeFlowPower flow, TilePipeHolder holder) {
        StringBuilder sb = new StringBuilder(label).append("[");
        for (Direction d : Direction.values()) {
            PipeFlowPower.Section s = flow.getSection(d);
            sb.append(d).append(":dp=").append(s.displayPower)
              .append(",inp=").append(s.internalPower)
              .append(",pq=").append(s.powerQuery)
              .append(",ct=").append(holder.getPipe().getConnectedType(d))
              .append(" ");
        }
        sb.append("]");
        return sb.toString();
    }
}
