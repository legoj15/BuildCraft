/*
 * Copyright (c) 2017 SpaceToad and the BuildCraft team
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */
package buildcraft.transport.pipe.flow;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.item.ItemStack;

import buildcraft.platform.transfer.BCTransaction;
import buildcraft.transport.BCTransportBlocks;
import buildcraft.transport.BCTransportItems;
import buildcraft.transport.tile.TilePipeHolder;

/** Regression guard for FE pipes feeding bufferless pass-through receivers such as AE2's
 *  Energy Acceptor.
 *
 *  <p>The Energy Acceptor is an FE&#8594;AE converter with NO internal buffer: its
 *  {@code getCapacityAsLong()} and {@code getAmountAsLong()} both read 0, yet it accepts power
 *  via {@code insert} whenever the ME grid has demand. BuildCraft used to size a receiver's
 *  demand as {@code capacity - stored}, which is 0 for such a block, so the pipe never requested
 *  or sent power to it (while the ME Controller, with an 8000 AE buffer, worked). The fix sizes
 *  demand with a rolled-back simulated insert instead.
 *
 *  <p>This pins {@link PipeFlowRedstoneFlux#queryEnergyDemand}: it must report positive demand
 *  for a zero-capacity receiver that still accepts power, and zero for one that accepts nothing.
 *  Runs in the game-test runtime because the probe opens a platform transaction.
 *
 *  <p>The probe must also leave no trace: its insert is rolled back, and on 1.21.1 the pipe's F3 "OFFERED" counter
 *  (the power it was handed) does not count it either, since the classic receiveEnergy only counted a non-simulated
 *  insert. The transaction nodes have always counted every insert there, so the counter is pinned on 1.21.1 only. */
public class PipeFlowRedstoneFluxDemandTester {

    public static void testBufferlessReceiverReportsDemand(GameTestHelper helper) {
        buildcraft.platform.transfer.BCEnergyStorage hungry = new MockSink(64);
        buildcraft.platform.transfer.BCEnergyStorage full = new MockSink(0);

        int demand = PipeFlowRedstoneFlux.queryEnergyDemand(hungry, 100);
        helper.assertTrue(demand == 64,
            "Bufferless receiver (capacity 0) with grid demand must report its true demand via a "
                + "simulated insert; expected 64 but got " + demand);

        int none = PipeFlowRedstoneFlux.queryEnergyDemand(full, 100);
        helper.assertTrue(none == 0,
            "A receiver that accepts nothing must report zero demand; got " + none);

        helper.succeed();
    }

    /** Pins that a demand probe and an aborted insert leave a section's power as it was, and on 1.21.1 that
     *  {@code debugPowerOffered}, the figure behind the F3 overlay's "OFFERED" line, counts what a section really took
     *  (an insert that committed), not what it said it would take when a neighbour asked how much it wanted. Rig: one
     *  wood RF pipe (a receiver), asked for its demand like a neighbouring pipe would, then handed power for real. */
    public static void testDemandProbeRollsBack(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, BCTransportBlocks.PIPE_HOLDER.get());
        //? if >=1.21.10 {
        TilePipeHolder tile = helper.getBlockEntity(pos, TilePipeHolder.class);
        //?} else {
        /*TilePipeHolder tile = helper.getBlockEntity(pos);*/
        //?}
        tile.onPlacedBy(null, new ItemStack(BCTransportItems.PIPE_WOOD_RF.get()));
        PipeFlowRedstoneFlux flow = (PipeFlowRedstoneFlux) tile.getPipe().getFlow();
        flow.reconfigure();
        PipeFlowRedstoneFlux.Section section = flow.getSection(Direction.NORTH);

        int demand = PipeFlowRedstoneFlux.queryEnergyDemand(section, 50);
        helper.assertTrue(demand == 50, "fixture: a fresh wood RF pipe must offer to take 50 FE, said " + demand);
        //? if <1.21.10 {
        /*helper.assertTrue(section.debugPowerOffered == 0,
            "a demand probe is rolled back, so it must not count as power offered; the counter reads "
                + section.debugPowerOffered);*/
        //?}
        helper.assertTrue(section.internalNextPower == 0,
            "the probe's insert must be rolled back; the section holds " + section.internalNextPower);

        try (BCTransaction tx = BCTransaction.openRoot()) {
            helper.assertTrue(section.insert(30, tx) == 30, "the real insert must be accepted whole");
            tx.commit();
        }
        //? if <1.21.10 {
        /*helper.assertTrue(section.debugPowerOffered == 30,
            "a committed insert counts once; the counter reads " + section.debugPowerOffered);*/
        //?}
        helper.assertTrue(section.internalNextPower == 30, "and it stays: " + section.internalNextPower);

        try (BCTransaction tx = BCTransaction.openRoot()) {
            section.insert(20, tx);
            // aborted: the power goes back (and on 1.21.1 its count)
        }
        helper.assertTrue(section.internalNextPower == 30,
            "an aborted insert's power goes back; the section holds " + section.internalNextPower);
        //? if <1.21.10 {
        /*helper.assertTrue(section.debugPowerOffered == 30,
            "an aborted insert counts nothing; the counter reads " + section.debugPowerOffered);*/
        //?}

        helper.succeed();
    }

    /** #260: an RF pipe fed at its full rate must take the full rate every tick whichever block ticks first. A section
     *  holds last tick's power until the pipe's own tick sends it on; when the source (or the pipe before it) ticks
     *  first, that power is still there when the next offer comes. Counting it against the rate halved the throughput
     *  of any source offering more than half of it, alternating full and short ticks (the flicker). What a section may
     *  take stays bounded: one tick's rate per tick, and two ticks' worth in all when nothing drains it.
     *  Rig: one wood RF pipe; {@code step()} on every section stands in for the tick boundary, the pipe never ticks. */
    public static void testFullRateWhicheverTicksFirst(GameTestHelper helper) {
        BlockPos pos = new BlockPos(2, 2, 2);
        helper.setBlock(pos, BCTransportBlocks.PIPE_HOLDER.get());
        //? if >=1.21.10 {
        TilePipeHolder tile = helper.getBlockEntity(pos, TilePipeHolder.class);
        //?} else {
        /*TilePipeHolder tile = helper.getBlockEntity(pos);*/
        //?}
        tile.onPlacedBy(null, new ItemStack(BCTransportItems.PIPE_WOOD_RF.get()));
        PipeFlowRedstoneFlux flow = (PipeFlowRedstoneFlux) tile.getPipe().getFlow();
        flow.reconfigure();
        int rate = (int) flow.maxPower;
        PipeFlowRedstoneFlux.Section fromSource = flow.getSection(Direction.NORTH);
        PipeFlowRedstoneFlux.Section fromPipe = flow.getSection(Direction.SOUTH);

        helper.assertTrue(insert(fromSource, rate) == rate, "fixture: an empty pipe takes its full rate");
        helper.assertTrue(fromPipe.receivePowerInternal(rate) == 0, "fixture: an empty section takes a pipe's full rate");
        flow.sections.values().forEach(AbstractPipeFlowPower.Section::step);

        // Last tick's power has not been sent on yet: the source ticked before the pipe.
        int second = insert(fromSource, rate);
        helper.assertTrue(second == rate,
            "with last tick's " + rate + " FE not yet sent on, the source must still get the full " + rate
                + " FE in; it got " + second);
        long left = fromPipe.receivePowerInternal(rate);
        helper.assertTrue(left == 0,
            "the same holds from the pipe before it; " + left + " of " + rate + " FE was turned away");

        helper.assertTrue(insert(fromSource, rate) == 0, "a second offer in the same tick is over the rate");
        helper.assertTrue(fromPipe.receivePowerInternal(rate) == rate, "a second push in the same tick is over the rate");

        flow.sections.values().forEach(AbstractPipeFlowPower.Section::step);
        // Nothing drained: two ticks' worth is waiting, and that is the most a section holds.
        helper.assertTrue(insert(fromSource, rate) == 0, "a section holding two ticks' worth takes no more");
        helper.assertTrue(fromPipe.receivePowerInternal(rate) == rate, "nor from a pipe");

        // ... and when its consumer comes back, the pipe still hands over no more than its rate in one tick.
        buildcraft.platform.transfer.BCEnergyStorage bottomless = new MockSink(Integer.MAX_VALUE);
        long held = 2L * rate;
        long kept = PipeFlowRedstoneFlux.offerToReceiver(bottomless, held, rate);
        helper.assertTrue(kept == held - rate,
            "a pipe holding " + held + " FE must hand a machine " + rate + " FE in a tick and keep the rest; it kept "
                + kept);

        helper.succeed();
    }

    private static int insert(PipeFlowRedstoneFlux.Section section, int amount) {
        try (BCTransaction tx = BCTransaction.openRoot()) {
            int accepted = section.insert(amount, tx);
            tx.commit();
            return accepted;
        }
    }

    /** Mimics AE2's bufferless Energy Acceptor: zero capacity/amount, but accepts up to
     *  {@code accepts} energy per insert (its grid's current demand). */
    private static final class MockSink implements buildcraft.platform.transfer.BCEnergyStorage {
        private final int accepts;

        MockSink(int accepts) {
            this.accepts = accepts;
        }

        @Override
        public int insert(int amount, buildcraft.platform.transfer.BCTransactionContext tx) {
            return Math.min(amount, accepts);
        }

        @Override
        public int extract(int amount, buildcraft.platform.transfer.BCTransactionContext tx) {
            return 0;
        }

        @Override
        public long getAmountAsLong() {
            return 0;
        }

        @Override
        public long getCapacityAsLong() {
            return 0;
        }
    }
}
