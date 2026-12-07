/*
 * Copyright (c) 2026 the BuildCraftUnofficial contributors
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not
 * distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/
 */

package buildcraft;

import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

import net.minecraft.gametest.framework.GameTestHelper;

import buildcraft.integration.pipes.PipeRoutingTest;
import buildcraft.lib.test.TestOnlyBlocks;

/**
 * Every BuildCraft game test, registered the same way on every loader. A loader hook calls {@link #register} during
 * mod construction: {@code platform.neoforge.NeoForgeGameTestHooks} from {@code FMLConstructModEvent} on NeoForge,
 * {@code platform.fabric.BCFabricGameTestEntrypoint} from the game-test mod's initializer on Fabric,
 * {@code platform.forge.ForgeGameTestHooks} (an automatic mod-bus subscriber on {@code FMLConstructModEvent}) on Forge.
 * 1.21.1 predates the dynamic {@code TEST_FUNCTION} registry, so its NeoForge hook feeds {@link #registerAll} into
 * {@code GameTestRegistry} instead (see that hook).
 *
 * <p>A test the Fabric node cannot run sits in a {@code //? if neoforge} arm of {@link #registerAll} with its reason
 * (it names neither Fabric nor Forge, so Forge leaves it out too: a client class on a dedicated server is refused there
 * as well). A test only the Forge node cannot run sits in a {@code //? if neoforge || fabric} arm under a
 * {@code // Not on Forge: <reason>} line. Both builds drop the manifests of the tests they do not register (bc.fabric,
 * bc.forge, {@code FabricGameTests}).
 */
public class BuildCraftGameTests {

    private static final String NAMESPACE = "buildcraftunofficial";

    private BuildCraftGameTests() {}

    //? if >=1.21.10 {
    /**
     * Registers the test-only blocks (in a game-test run only: {@code gameTestRun}) and every game test, through
     * BuildCraft's registrar on {@code Registries.TEST_FUNCTION}. Call it once, during mod construction.
     */
    public static void register(boolean gameTestRun) {
        if (gameTestRun) {
            TestOnlyBlocks.register();
        }
        buildcraft.platform.registry.BCRegistrar<Consumer<GameTestHelper>> functions =
                buildcraft.platform.registry.BCRegistrar.create(net.minecraft.core.registries.Registries.TEST_FUNCTION, NAMESPACE);
        // GameTestTrace.wrap is the test itself unless -Dbuildcraft.gameTestTrace is set.
        registerAll((id, sup) -> functions.register(path(id), buildcraft.lib.test.GameTestTrace.wrap(id, sup)));
        functions.subscribe();
    }
    //?}

    /** The path of a test id, which must be in BuildCraft's namespace. */
    public static String path(String id) {
        if (!id.startsWith(NAMESPACE + ":")) {
            throw new IllegalArgumentException("Game test id outside " + NAMESPACE + ": " + id);
        }
        return id.substring(NAMESPACE.length() + 1);
    }

    /** Single source of truth for every game-test registration. Every node and loader calls this; only the
     *  registrar differs (the registry through BuildCraft's registrar, or 1.21.1's GameTestRegistry reflection). */
    public static void registerAll(BiConsumer<String, Supplier<Consumer<GameTestHelper>>> reg) {
        // Pipes
        reg.accept("buildcraftunofficial:pipe_routing_test_simple", () -> PipeRoutingTest::testSimplePipeExtraction);
        reg.accept("buildcraftunofficial:pipe_records_owner_on_placement", () -> buildcraft.transport.PipeOwnerTester::testPipeRecordsOwnerOnPlacement);
        reg.accept("buildcraftunofficial:pipe_set_owner_agrees_with_get_owner", () -> buildcraft.transport.PipeOwnerTester::testSetOwnerAndGetOwnerAgreeAndPersist);

        // Painted pipe connectivity — pins canColoursConnect's null/equal-colour rules
        // across the full paint pipeline (direct setColour, paintbrush event, NBT round-trip).
        reg.accept("buildcraftunofficial:painted_pipe_unpainted_void_fluid_connects", () -> buildcraft.transport.pipe.PaintedPipeConnectionTester::testUnpaintedVoidFluidPipeConnects);
        reg.accept("buildcraftunofficial:painted_pipe_pink_void_connects_to_unpainted", () -> buildcraft.transport.pipe.PaintedPipeConnectionTester::testPinkPaintedVoidFluidPipeStillConnectsToUnpaintedNeighbour);
        reg.accept("buildcraftunofficial:painted_pipe_paintbrush_pink_void_connects", () -> buildcraft.transport.pipe.PaintedPipeConnectionTester::testPaintbrushPaintedVoidFluidPipeStillConnects);
        reg.accept("buildcraftunofficial:painted_pipe_nbt_roundtrip_preserves", () -> buildcraft.transport.pipe.PaintedPipeConnectionTester::testNbtRoundTripPreservesColourAndConnections);
        reg.accept("buildcraftunofficial:painted_pipe_two_pink_connect", () -> buildcraft.transport.pipe.PaintedPipeConnectionTester::testTwoPinkFluidPipesConnect);
        reg.accept("buildcraftunofficial:painted_pipe_different_colours_do_not_connect", () -> buildcraft.transport.pipe.PaintedPipeConnectionTester::testDifferentColouredFluidPipesDoNotConnect);
        reg.accept("buildcraftunofficial:painted_pipe_no_fluid_stuck_toward_different_colour", () -> buildcraft.transport.pipe.PaintedPipeConnectionTester::testNoFluidStuckTowardDifferentColouredNeighbour);
        // Block-entity-less capability neighbours (#37): cauldrons as small tanks for fluid pipes, composters for item pipes.
        reg.accept("buildcraftunofficial:pipe_fluid_fills_cauldron", () -> buildcraft.transport.pipe.CauldronPipeTester::testPipeFillsCauldron);
        reg.accept("buildcraftunofficial:pipe_wood_fluid_drains_cauldron", () -> buildcraft.transport.pipe.CauldronPipeTester::testWoodPipeDrainsCauldron);
        reg.accept("buildcraftunofficial:pipe_wood_fluid_keeps_its_fluid", () -> buildcraft.transport.pipe.CauldronPipeTester::testWoodPipeKeepsItsFluid);
        reg.accept("buildcraftunofficial:pipe_item_feeds_composter", () -> buildcraft.transport.pipe.CauldronPipeTester::testItemPipeFeedsComposter);
        // ...and a gate on such a pipe reads them through the same capabilities (#64).
        reg.accept("buildcraftunofficial:gate_reads_cauldron_fluid", () -> buildcraft.transport.pipe.CauldronPipeTester::testGateReadsCauldronFluid);
        reg.accept("buildcraftunofficial:gate_reads_composter_inventory", () -> buildcraft.transport.pipe.CauldronPipeTester::testGateReadsComposterInventory);

        // Wire connectivity predicate gating the logic_transportation advancement
        reg.accept("buildcraftunofficial:wire_connectivity_isolated", () -> buildcraft.transport.block.PipeWireConnectivityTester::testIsolatedWireNotConnected);
        reg.accept("buildcraftunofficial:wire_connectivity_in_cube_same_colour", () -> buildcraft.transport.block.PipeWireConnectivityTester::testInCubeSameColourConnected);
        reg.accept("buildcraftunofficial:wire_connectivity_in_cube_different_colour", () -> buildcraft.transport.block.PipeWireConnectivityTester::testInCubeDifferentColourNotConnected);
        reg.accept("buildcraftunofficial:wire_connectivity_cross_tile_same_colour", () -> buildcraft.transport.block.PipeWireConnectivityTester::testCrossTileSameColourConnected);
        reg.accept("buildcraftunofficial:wire_connectivity_cross_tile_needs_a_link", () -> buildcraft.transport.block.PipeWireConnectivityTester::testCrossTileNeedsAWireLink);
        reg.accept("buildcraftunofficial:wire_link_drops_when_neighbour_removed", () -> buildcraft.transport.block.PipeWireConnectivityTester::testCrossTileLinkDropsWhenNeighbourRemoved);
        reg.accept("buildcraftunofficial:wire_system_follows_unconnected_link", () -> buildcraft.transport.block.PipeWireConnectivityTester::testWireSystemFollowsUnconnectedLink);
        reg.accept("buildcraftunofficial:wire_system_follows_connection", () -> buildcraft.transport.block.PipeWireConnectivityTester::testWireSystemFollowsConnection);
        reg.accept("buildcraftunofficial:wire_system_follows_nbt_write", () -> buildcraft.transport.block.PipeWireConnectivityTester::testWireSystemFollowsNbtWrite);
        reg.accept("buildcraftunofficial:wire_system_missing_wire_dropped_on_load", () -> buildcraft.transport.block.PipeWireConnectivityTester::testLoadDropsSystemNamingMissingWire);
        reg.accept("buildcraftunofficial:wire_load_rejoins_stranded_wire", () -> buildcraft.transport.block.PipeWireConnectivityTester::testLoadRejoinsStrandedWire);
        reg.accept("buildcraftunofficial:wire_chunk_load_rejoins_wire", () -> buildcraft.transport.block.PipeWireChunkLoadTester::testChunkLoadRejoinsWire);
        reg.accept("buildcraftunofficial:wire_system_cut_by_power_adaptor", () -> buildcraft.transport.block.PipeWireConnectivityTester::testWireSystemCutByPowerAdaptor);

        // Per-player wire-colour tracking gating the colorful_electrician advancement
        reg.accept("buildcraftunofficial:wire_colours_fresh_attachment_empty", () -> buildcraft.transport.WireColoursPlacedTester::testFreshAttachmentEmpty);
        reg.accept("buildcraftunofficial:wire_colours_mark_placed_first_sighting_only", () -> buildcraft.transport.WireColoursPlacedTester::testMarkPlacedReturnsTrueOnlyOnFirstSighting);
        reg.accept("buildcraftunofficial:wire_colours_complete_only_after_all_sixteen", () -> buildcraft.transport.WireColoursPlacedTester::testCompleteOnlyAfterAllSixteenColours);

        // Per-player pluggable-kind tracking gating the all_plugged_up advancement
        reg.accept("buildcraftunofficial:pluggables_placed_fresh_attachment_empty", () -> buildcraft.transport.PluggablesPlacedTester::testFreshAttachmentEmpty);
        reg.accept("buildcraftunofficial:pluggables_placed_mark_placed_first_sighting_only", () -> buildcraft.transport.PluggablesPlacedTester::testMarkPlacedReturnsTrueOnlyOnFirstSighting);
        reg.accept("buildcraftunofficial:pluggables_placed_complete_only_after_all_eight", () -> buildcraft.transport.PluggablesPlacedTester::testCompleteOnlyAfterAllEightKinds);

        // Placement-preview AABB contract — IItemPluggable.getPlacementBoundingBox(side) must
        // match the pluggable's actual getBoundingBox(side) for every non-default-sized item,
        // otherwise the outline lies about where the pluggable will land.
        reg.accept("buildcraftunofficial:placement_preview_blocker_matches", () -> buildcraft.transport.client.render.PipePlacementHighlightTester::testBlockerPreviewMatchesPlacedBox);
        reg.accept("buildcraftunofficial:placement_preview_power_adaptor_matches", () -> buildcraft.transport.client.render.PipePlacementHighlightTester::testPowerAdaptorPreviewMatchesPlacedBox);
        reg.accept("buildcraftunofficial:placement_preview_lens_matches", () -> buildcraft.transport.client.render.PipePlacementHighlightTester::testLensPreviewMatchesPlacedBox);
        reg.accept("buildcraftunofficial:placement_preview_facade_matches", () -> buildcraft.transport.client.render.PipePlacementHighlightTester::testFacadePreviewMatchesPlacedBox);
        reg.accept("buildcraftunofficial:placement_preview_robot_station_matches", () -> buildcraft.transport.client.render.PipePlacementHighlightTester::testRobotStationPreviewMatchesPlacedBox);

        // Per-player oil/fuel production tracking gating the refine_and_redefine advancement
        reg.accept("buildcraftunofficial:refine_and_redefine_fresh_attachment_empty", () -> buildcraft.factory.OilAndFuelProductionTester::testFreshAttachmentEmpty);
        reg.accept("buildcraftunofficial:refine_and_redefine_clamps_at_target", () -> buildcraft.factory.OilAndFuelProductionTester::testRecordProductionClampsAtTarget);
        reg.accept("buildcraftunofficial:refine_and_redefine_ignores_unknown_and_non_positive", () -> buildcraft.factory.OilAndFuelProductionTester::testRecordProductionIgnoresUnknownAndNonPositive);
        reg.accept("buildcraftunofficial:refine_and_redefine_completion_edge_once", () -> buildcraft.factory.OilAndFuelProductionTester::testCompletionEdgeFiresExactlyOnce);

        // Power pipe flow chain — engine→wood diamond→diamond→tester end-to-end.
        // The renderer-side regression (visible gaps) is geometry math, pinned
        // directly by PipeFlowRendererPowerGeometryTester.
        reg.accept("buildcraftunofficial:power_pipe_engine_to_tester", () -> buildcraft.transport.pipe.flow.PipeFlowPowerTester::testEngineThroughDiamondPipesPowersTester);
        reg.accept("buildcraftunofficial:power_display_survives_client_resync", () -> buildcraft.transport.pipe.flow.PipeFlowPowerTester::testPowerDisplaySurvivesClientResync);
        // A limiter pipe switched off hands nothing on and takes nothing in, yet still records demand (#261), MJ and RF.
        reg.accept("buildcraftunofficial:power_limiter_switched_off_carries_nothing", () -> buildcraft.transport.pipe.flow.PipeFlowPowerTester::testLimiterSwitchedOffCarriesNothing);

        // Pipe cargo must keep item components (enchantments/custom name/damage) across save-reload —
        // the in-transit ItemStack used to round-trip through a lossy id+count helper.
        reg.accept("buildcraftunofficial:pipe_cargo_preserves_components", () -> buildcraft.transport.pipe.flow.TravellingItemNbtTester::testCargoPreservesComponentsAcrossSaveLoad);
        reg.accept("buildcraftunofficial:pipe_cargo_survives_placed_pipe_roundtrip", () -> buildcraft.transport.pipe.flow.TravellingItemNbtTester::testCargoSurvivesPlacedPipeNbtRoundTrip);

        // FE pipes must size a receiver's demand by a simulated insert, not buffer headroom —
        // otherwise bufferless pass-through sinks (AE2's Energy Acceptor) are never fed.
        reg.accept("buildcraftunofficial:fe_pipe_bufferless_receiver_demand", () -> buildcraft.transport.pipe.flow.PipeFlowRedstoneFluxDemandTester::testBufferlessReceiverReportsDemand);
        // ... and the probe leaves no trace: its insert rolls back (and on 1.21.1 the F3 OFFERED counter skips it).
        reg.accept("buildcraftunofficial:fe_pipe_demand_probe_rolls_back", () -> buildcraft.transport.pipe.flow.PipeFlowRedstoneFluxDemandTester::testDemandProbeRollsBack);
        // ... and a pipe fed at its full rate takes it every tick whichever block ticks first (#260: halved, flickered).
        reg.accept("buildcraftunofficial:fe_pipe_full_rate_whichever_ticks_first", () -> buildcraft.transport.pipe.flow.PipeFlowRedstoneFluxDemandTester::testFullRateWhicheverTicksFirst);

        // Transport Storage
        reg.accept("buildcraftunofficial:filtered_buffer_drops", () -> buildcraft.transport.FilteredBufferTester::testFilteredBufferDrops);

        // Custom crafting recipes (1.12.2 parity): pipe paint/bleach + facade hollow-swap
        reg.accept("buildcraftunofficial:pipe_paint_recolour", () -> buildcraft.transport.PipePaintRecipeTester::testRecolour);
        reg.accept("buildcraftunofficial:pipe_paint_count_matches_slots", () -> buildcraft.transport.PipePaintRecipeTester::testCountMatchesPipeSlots);
        reg.accept("buildcraftunofficial:pipe_paint_bleach", () -> buildcraft.transport.PipePaintRecipeTester::testBleach);
        reg.accept("buildcraftunofficial:pipe_paint_mixed_types_rejected", () -> buildcraft.transport.PipePaintRecipeTester::testMixedPipeTypesRejected);
        reg.accept("buildcraftunofficial:pipe_paint_rejects_clean_brush", () -> buildcraft.transport.PipePaintRecipeTester::testRejectsCleanBrush);
        reg.accept("buildcraftunofficial:pipe_paint_rejects_undercharged_brush", () -> buildcraft.transport.PipePaintRecipeTester::testRejectsUnderchargedBrush);
        reg.accept("buildcraftunofficial:facade_swap_toggles_hollow", () -> buildcraft.silicon.FacadeSwapRecipeTester::testSwapTogglesHollow);
        reg.accept("buildcraftunofficial:facade_swap_rejects_two", () -> buildcraft.silicon.FacadeSwapRecipeTester::testRejectsTwoFacades);
        reg.accept("buildcraftunofficial:dyed_pipe_symmetric_stone", () -> buildcraft.transport.DyedPipeRecipeTester::testSymmetricStonePipe);
        reg.accept("buildcraftunofficial:dyed_pipe_asymmetric_diamond_wood", () -> buildcraft.transport.DyedPipeRecipeTester::testAsymmetricDiamondWoodBothOrientations);
        reg.accept("buildcraftunofficial:dyed_pipe_colourless_glass_rejected", () -> buildcraft.transport.DyedPipeRecipeTester::testColourlessGlassRejected);
        // Guards the hand-maintained DyedPipeRecipe material table against drifting out of sync with the
        // base pipe recipes (every dyed row must accept the same materials as its base [mat,glass,mat] recipe).
        reg.accept("buildcraftunofficial:dyed_pipe_table_matches_base", () -> buildcraft.transport.DyedPipeTableDriftTester::testTableMatchesBaseRecipes);
        // Recipe-book cleanup: every pipe downgrade recipe (fluid/kinesis->item, FE->kinesis) is special (hidden
        // from the book) yet still matches; pipe-sealant producers share one group so the book collapses them.
        reg.accept("buildcraftunofficial:pipe_downgrades_hidden", () -> buildcraft.transport.HiddenShapelessRecipeTester::testPipeDowngradesHidden);
        reg.accept("buildcraftunofficial:pipe_sealant_recipes_grouped", () -> buildcraft.transport.HiddenShapelessRecipeTester::testPipeSealantRecipesGrouped);
        // The disableRfPipe config gates the RF/Forge-Energy recipes (RF pipes, RF engine, MJ dynamo) via the
        // buildcraftunofficial:rf_enabled condition: each gated recipe is loaded iff RF is enabled.
        reg.accept("buildcraftunofficial:rf_recipes_gated_by_config", () -> buildcraft.transport.RfRecipeGatingTester::testRfRecipesGatedByConfig);
        // Recipe-content sync round-trip — guards the login crash from StreamCodec.unit(instance) on
        // these stateless CustomRecipes (encode compared a fresh datapack recipe to a captured instance
        // by identity → "Can't encode" → dropped the joining player during recipe sync).
        reg.accept("buildcraftunofficial:recipe_sync_dyed_pipe_roundtrip", () -> buildcraft.RecipeSyncStreamCodecTester::testDyedPipeSyncRoundTrip);
        reg.accept("buildcraftunofficial:recipe_sync_pipe_paint_roundtrip", () -> buildcraft.RecipeSyncStreamCodecTester::testPipePaintSyncRoundTrip);
        reg.accept("buildcraftunofficial:recipe_sync_facade_swap_roundtrip", () -> buildcraft.RecipeSyncStreamCodecTester::testFacadeSwapSyncRoundTrip);

        // Fluids
        reg.accept("buildcraftunofficial:oil_water_interaction", () -> buildcraft.energy.OilWaterInteractionTest::testOilOverWater);
        reg.accept("buildcraftunofficial:oil_spread_skips_same_fluid", () -> buildcraft.energy.OilWaterInteractionTest::testOilSpreadSkipsSameFluidNeighbour);
        reg.accept("buildcraftunofficial:oil_source_over_own_fluid_keeps_forced_spread", () -> buildcraft.energy.OilWaterInteractionTest::testOilSourceOverOwnFluidKeepsForcedSpread);
        reg.accept("buildcraftunofficial:oil_bobbing_physics", () -> buildcraft.energy.FluidPhysicsTest::testOilBobbing);
        reg.accept("buildcraftunofficial:energy_fluid_motion_scale_water_like", () -> buildcraft.energy.FluidPhysicsTest::energyFluidsMotionScaleIsWaterLike);
        reg.accept("buildcraftunofficial:crude_oil_is_not_water_like", () -> buildcraft.energy.FluidPhysicsTest::crudeOilIsNotWaterLike);
        reg.accept("buildcraftunofficial:crude_oil_mob_wades_and_sinks", () -> buildcraft.energy.FluidPhysicsTest::crudeOilLetsMobsWadeAndSink);
        reg.accept("buildcraftunofficial:crude_oil_floats_items", () -> buildcraft.energy.FluidPhysicsTest::crudeOilFloatsItems);
        reg.accept("buildcraftunofficial:crude_oil_floats_ridden_horse", () -> buildcraft.energy.FluidPhysicsTest::crudeOilFloatsRiddenHorse); // Asserts on >=26.3 only; a bare pass on older lines.
        reg.accept("buildcraftunofficial:crude_oil_floats_boats", () -> buildcraft.energy.FluidPhysicsTest::crudeOilFloatsBoats);
        reg.accept("buildcraftunofficial:sticky_oil_slows_boats", () -> buildcraft.energy.FluidPhysicsTest::stickyOilSlowsBoats);
        reg.accept("buildcraftunofficial:crude_oil_current_pushes_items", () -> buildcraft.energy.FluidPhysicsTest::crudeOilCurrentPushesItems);
        reg.accept("buildcraftunofficial:oil_burns_with_vanilla_fire", () -> buildcraft.energy.FluidFireTester::testOilBurnsWithVanillaFire);
        reg.accept("buildcraftunofficial:gas_detonates_and_chain_is_bounded", () -> buildcraft.energy.FluidFireTester::testGasDetonatesAndChainIsBounded);
        reg.accept("buildcraftunofficial:tank_of_gas_detonates", () -> buildcraft.energy.ContainedFluidDetonationTester::testTankOfGasDetonates);

        // Inventory Transactors
        reg.accept("buildcraftunofficial:item_transactor_simple_moving", () -> buildcraft.lib.inventory.ItemTransactorTester::testSimpleMoving);
        reg.accept("buildcraftunofficial:item_transactor_limited_inventory", () -> buildcraft.lib.inventory.ItemTransactorTester::testLimitedInventory);
        reg.accept("buildcraftunofficial:item_handler_simple_component_round_trip", () -> buildcraft.lib.inventory.ItemTransactorTester::testComponentRoundTrip);
        reg.accept("buildcraftunofficial:item_handler_simple_legacy_id_count_fallback", () -> buildcraft.lib.inventory.ItemTransactorTester::testLegacyIdCountFallback);
        // BuildCraft's chunk tickets are its own: releasing one leaves a chunk someone else forced still forced.
        reg.accept("buildcraftunofficial:chunk_ticket_release_keeps_other_forced_chunk", () -> buildcraft.lib.misc.ChunkTicketSharingTester::releaseKeepsAnotherOwnersForcedChunk);
        reg.accept("buildcraftunofficial:fake_player_provider_reuses_instance", () -> buildcraft.lib.misc.FakePlayerUtilTester::testReusesInstance);
        reg.accept("buildcraftunofficial:fake_player_provider_resets_state", () -> buildcraft.lib.misc.FakePlayerUtilTester::testResetsState);
        reg.accept("buildcraftunofficial:fake_player_provider_positions_player", () -> buildcraft.lib.misc.FakePlayerUtilTester::testPositionsPlayer);
        reg.accept("buildcraftunofficial:fake_player_lease_isolates_nested_fetches", () -> buildcraft.lib.misc.FakePlayerUtilTester::testLeaseIsolatesNestedFetches);
        reg.accept("buildcraftunofficial:fake_player_cache_drops_unloaded_level", () -> buildcraft.lib.misc.FakePlayerUtilTester::testUnloadDropsLevelPlayers);
        reg.accept("buildcraftunofficial:fake_player_owner_session_change_evicts", () -> buildcraft.lib.misc.FakePlayerUtilTester::testOwnerSessionChangeEvicts);
        reg.accept("buildcraftunofficial:fake_player_scrub_is_silent", () -> buildcraft.lib.misc.FakePlayerUtilTester::testScrubIsSilent);
        reg.accept("buildcraftunofficial:fake_player_api_separate_from_leases", () -> buildcraft.lib.misc.FakePlayerUtilTester::testApiPlayerIsSeparateFromLeases);
        reg.accept("buildcraftunofficial:fake_player_leaked_lease_released", () -> buildcraft.lib.misc.FakePlayerUtilTester::testLeakedLeaseIsReleased);
        reg.accept("buildcraftunofficial:fake_player_leaked_lease_swept_at_tick_start", () -> buildcraft.lib.misc.FakePlayerUtilTester::testLeakedLeaseIsSweptWhenATickStarts);
        reg.accept("buildcraftunofficial:fake_player_resets_living_state", () -> buildcraft.lib.misc.FakePlayerUtilTester::testResetsLivingState);
        reg.accept("buildcraftunofficial:fake_player_advancements_reach_owner", () -> buildcraft.lib.misc.AdvancementUtilFakePlayerTester::fakePlayerAwardsReachTheOwner);
        reg.accept("buildcraftunofficial:fake_player_keeps_online_owners_tracker", () -> buildcraft.lib.misc.AdvancementUtilFakePlayerTester::machinePlayerLeavesTheOnlineOwnersTracker);
        reg.accept("buildcraftunofficial:machine_protection_probe_is_not_block_update", () -> buildcraft.lib.misc.MachineProtectionTester::probeIsNotABlockUpdate);
        reg.accept("buildcraftunofficial:machine_protection_probe_shows_empty_main_hand", () -> buildcraft.lib.misc.MachineProtectionTester::probeShowsListenersAnEmptyMainHand);
        reg.accept("buildcraftunofficial:machine_protection_place_probe_is_not_block_update", () -> buildcraft.lib.misc.MachineProtectionTester::placeProbeIsNotABlockUpdate);
        reg.accept("buildcraftunofficial:builder_claim_filler_asks_and_parks", () -> buildcraft.builders.snapshot.BuilderClaimTester::fillerAsksLikeAPlayerAndParksRefusedCells);
        reg.accept("buildcraftunofficial:builder_claim_blueprint_asks_and_parks", () -> buildcraft.builders.snapshot.BuilderClaimTester::blueprintBuilderAsksBeforePlacingAndParksRefusedCells);
        reg.accept("buildcraftunofficial:builder_claim_blueprint_entity_parks_busy", () -> buildcraft.builders.snapshot.BuilderClaimTester::blueprintBuilderParksRefusedEntityAndStaysBusy);
        // A machine a Builder builds belongs to the Builder's owner (none, for a Builder nobody owns), never to the
        // owner its blueprint was scanned from: the built tag carries no owner and the Builder sets its own on it.
        reg.accept("buildcraftunofficial:blueprint_builder_owns_what_it_builds", () -> buildcraft.builders.snapshot.BlueprintBuiltOwnerTester::blueprintBuilderOwnsWhatItBuilds);
        reg.accept("buildcraftunofficial:blueprint_builder_without_owner_builds_unowned_machine", () -> buildcraft.builders.snapshot.BlueprintBuiltOwnerTester::unownedBlueprintBuilderBuildsAnUnownedMachine);
        // A stalled Builder names the cells it is skipping (and why), and a bedrock block no longer stalls every placement.
        reg.accept("buildcraftunofficial:builder_stall_floating_torch_cant_stand", () -> buildcraft.builders.snapshot.BuilderStallTester::blueprintBuilderReportsAFloatingTorchAsCantStand);
        reg.accept("buildcraftunofficial:builder_stall_unbreakable_does_not_block_placing", () -> buildcraft.builders.snapshot.BuilderStallTester::blueprintBuilderPlacesAroundUnbreakableBlockAndReportsIt);
        reg.accept("buildcraftunofficial:builder_stall_list_red_first_counts_all", () -> buildcraft.builders.snapshot.BuilderStallTester::stalledListPutsRedFirstCountsEveryCellAndSkipsDependencyWaits);
        reg.accept("buildcraftunofficial:machine_protection_stripes_pipe_asks", () -> buildcraft.lib.misc.MachineProtectionTester::stripesPipeAsksBeforeBreaking);
        reg.accept("buildcraftunofficial:machine_protection_stripes_pipe_backs_off", () -> buildcraft.lib.misc.MachineProtectionTester::stripesPipeBacksOffFromARefusedBlock);
        reg.accept("buildcraftunofficial:machine_protection_stripes_pipe_asks_again_for_new_target", () -> buildcraft.lib.misc.MachineProtectionTester::stripesPipeAsksAgainForANewTarget);
        reg.accept("buildcraftunofficial:machine_protection_stripes_pipe_clears_crack_on_owner_change", () -> buildcraft.lib.misc.MachineProtectionTester::stripesPipeClearsItsCrackWhenTheOwnerChanges);
        reg.accept("buildcraftunofficial:machine_protection_stripes_pipe_clears_crack_when_repointed", () -> buildcraft.lib.misc.MachineProtectionTester::stripesPipeClearsItsCrackWhenRepointed);
        reg.accept("buildcraftunofficial:golden_robot_save_format", () -> buildcraft.robotics.entity.GoldenRobotSaveTester::robotSaveFormat);
        reg.accept("buildcraftunofficial:machine_protection_robots_ask",() -> buildcraft.lib.misc.MachineProtectionTester::robotsAskBeforeBreaking);
        reg.accept("buildcraftunofficial:machine_protection_robot_search_asks_chosen_only", () -> buildcraft.lib.misc.MachineProtectionTester::robotSearchAsksOnlyAboutTheChosenTarget);
        reg.accept("buildcraftunofficial:machine_protection_robot_search_remembers_refusals", () -> buildcraft.lib.misc.MachineProtectionTester::robotSearchSkipsRefusedTargetsAndRemembersThem);
        reg.accept("buildcraftunofficial:machine_protection_robot_search_refusals_belong_to_owner", () -> buildcraft.lib.misc.MachineProtectionTester::robotSearchRefusalsBelongToTheOwner);
        reg.accept("buildcraftunofficial:machine_protection_nameless_owner_asks_as_buildcraft", () -> buildcraft.lib.misc.MachineProtectionTester::namelessOwnerAsksAsBuildCraft);
        reg.accept("buildcraftunofficial:loader_parity_refused_two_cell_drops_nothing", () -> buildcraft.lib.misc.LoaderProtectionParityTester::refusedTwoCellPlacementDropsNothing);
        reg.accept("buildcraftunofficial:loader_parity_placement_ignores_world_border", () -> buildcraft.lib.misc.LoaderProtectionParityTester::machinePlacementIgnoresWorldBorder);
        reg.accept("buildcraftunofficial:loader_parity_block_entity_joins_after_block_ticks", () -> buildcraft.lib.misc.LoaderProtectionParityTester::blockEntityJoinsAfterBlockTicks);
        reg.accept("buildcraftunofficial:loader_parity_wrench_asks_claim_first", () -> buildcraft.lib.misc.LoaderProtectionParityTester::wrenchRotationAsksClaimFirst);
        reg.accept("buildcraftunofficial:loader_parity_click_ask_runs_no_use_first", () -> buildcraft.lib.misc.LoaderProtectionParityTester::machineClickAskRunsNoUseFirst);
        reg.accept("buildcraftunofficial:loader_parity_tube_probe_is_not_player_break", () -> buildcraft.lib.misc.LoaderProtectionParityTester::tubeProbeIsNotAPlayerBreak);
        reg.accept("buildcraftunofficial:loader_parity_provider_refuses_break", () -> buildcraft.lib.misc.LoaderProtectionParityTester::providerRefusesMachineBreak);
        reg.accept("buildcraftunofficial:loader_parity_provider_refuses_click", () -> buildcraft.lib.misc.LoaderProtectionParityTester::providerRefusesMachineClick);
        reg.accept("buildcraftunofficial:loader_parity_provider_refuses_item_use", () -> buildcraft.lib.misc.LoaderProtectionParityTester::providerRefusesMachineItemUse);
        reg.accept("buildcraftunofficial:robot_stripes_keeps_remainder", () -> buildcraft.robotics.ai.RobotStripesTester::stripesPlacesOnReservedCellAndKeepsRemainder);
        reg.accept("buildcraftunofficial:robot_stripes_keeps_used_stack_on_hand_swap", () -> buildcraft.robotics.ai.RobotStripesTester::stripesKeepsTheUsedStackWhenAHandlerSwapsTheHand);
        reg.accept("buildcraftunofficial:robot_stripes_keeps_swapped_hand_when_used_gone", () -> buildcraft.robotics.ai.RobotStripesTester::stripesKeepsASwappedHandStackWhenTheUsedOneIsGone);
        reg.accept("buildcraftunofficial:robot_stripes_reports_failure_for_unusable_item", () -> buildcraft.robotics.ai.RobotStripesTester::stripesReportsFailureForAnItemNoHandlerCanUse);
        reg.accept("buildcraftunofficial:robot_stripes_drops_product_of_air_use", () -> buildcraft.robotics.ai.RobotStripesTester::stripesDropsTheProductOfAnAirUse);
        reg.accept("buildcraftunofficial:robot_stripes_board_spills_item_it_gives_up_on", () -> buildcraft.robotics.boards.RobotStripesGiveUpTester::stripesBoardSpillsAnItemItGivesUpOn);
        reg.accept("buildcraftunofficial:robot_dispose_items_drops_cargo_when_no_station", () -> buildcraft.robotics.ai.RobotDisposeItemsTester::disposeItemsDropsCargoWhenNoStationWillTakeIt);
        reg.accept("buildcraftunofficial:robot_dispose_items_keeps_cargo_for_unloaded_station", () -> buildcraft.robotics.ai.RobotDisposeItemsTester::disposeItemsKeepsCargoForAStationInAnUnloadedChunk);
        reg.accept("buildcraftunofficial:robot_straight_move_snaps_onto_target", () -> buildcraft.robotics.ai.RobotStraightMoveSnapTester::straightMoveSnapsARealRobotOntoItsTarget);
        reg.accept("buildcraftunofficial:stripes_drop_places_one_returns_remainder", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testDropPlacesOneAndReturnsRemainder);
        reg.accept("buildcraftunofficial:stripes_hoe_asks_right_click_before_tilling", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testHoeAsksTheRightClickEventBeforeTilling);
        reg.accept("buildcraftunofficial:stripes_refused_click_ends_dispenser_fallthrough", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testRefusedClickEndsTheDispenserFallthrough);
        reg.accept("buildcraftunofficial:stripes_refused_soil_click_ends_seed_fallthrough", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testRefusedSoilClickEndsTheSeedFallthrough);
        reg.accept("buildcraftunofficial:stripes_refused_claim_stops_block_placement", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testRefusedClaimStopsAStripesPipePlacingABlock);
        reg.accept("buildcraftunofficial:stripes_fire_needs_placement_ask_at_target", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testFireNeedsThePlacementAskAtTheTarget);
        reg.accept("buildcraftunofficial:stripes_shears_ask_break_protection", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testShearsAskBreakProtectionBeforeCutting);
        reg.accept("buildcraftunofficial:stripes_refused_click_after_shears_pass_keeps_digging", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testRefusedClickAfterShearsPassDoesNotStopTheDig);
        reg.accept("buildcraftunofficial:stripes_air_use_asks_item_right_click", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testAirUseAsksTheItemRightClickEvent);
        reg.accept("buildcraftunofficial:stripes_air_use_bucket_asks_cells_it_touches", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testAirUseBucketAsksTheCellsItTouches);
        reg.accept("buildcraftunofficial:stripes_air_use_hands_product_back_down_pipe", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testAirUseHandsTheProductBackDownThePipe);
        reg.accept("buildcraftunofficial:stripes_refused_till_ends_hoe_handler", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testRefusedTillEndsTheHoeHandler);
        reg.accept("buildcraftunofficial:stripes_refused_entity_interaction_ends_dispatch", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesEntityClaimTester::testRefusedEntityInteractionEndsTheDispatch);
        reg.accept("buildcraftunofficial:stripes_other_players_refusal_keeps_dispatch", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testAnotherPlayersRefusalDoesNotEndTheDispatch);
        reg.accept("buildcraftunofficial:stripes_handler_may_change_registry_while_dispatched", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testHandlerMayChangeTheRegistryWhileItIsDispatched);
        reg.accept("buildcraftunofficial:stripes_alias_sweep_sends_once", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesDropTester::testAliasedStackIsSentBackOnce);
        reg.accept("buildcraftunofficial:stripes_breaks_minecart_after_attack_ask", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesMovesTester::testMinecartInFrontIsBrokenAfterAnAttackAsk);
        reg.accept("buildcraftunofficial:stripes_minecart_stuck_slot_keeps_cart", () -> buildcraft.transport.stripes.StripesHandlerMinecartDestroyTester::testSlotThatWillNotClearKeepsTheCartAndItsItem);
        reg.accept("buildcraftunofficial:stripes_minecart_no_pick_result_destroyed_its_own_way", () -> buildcraft.transport.stripes.StripesHandlerMinecartDestroyTester::testCartThatNamesNoItemIsDestroyedItsOwnWay);
        reg.accept("buildcraftunofficial:stripes_minecart_capability_only_cart_emptied", () -> buildcraft.transport.stripes.StripesHandlerMinecartDestroyTester::testCapabilityOnlyCartIsEmptiedBeforeItIsBroken);
        reg.accept("buildcraftunofficial:stripes_minecart_provider_refusal_keeps_cart", () -> buildcraft.transport.stripes.StripesHandlerMinecartDestroyTester::testProviderRefusalKeepsTheCart);
        // The living-entity item-storage fallback both loaders answer: an equine's chest inventory, any other living
        // entity's hands then armour, each slot taking only what the entity can equip there.
        reg.accept("buildcraftunofficial:entity_item_storage_living_fallback", () -> buildcraft.lib.test.EntityItemStorageTester::livingEntityItemStorageFallback);
        // The transaction contract of Platform.transfer() on every loader (BCTransactionTester pins the NeoForge engines
        // under JUnit; the Fabric node has none).
        reg.accept("buildcraftunofficial:transaction_nested_abort_leaves_no_stale_original", () -> buildcraft.platform.TransactionSeamTester::nestedOnlyAbortLeavesNoStaleOriginal);
        reg.accept("buildcraftunofficial:transaction_root_commit_callback_may_open_a_transaction", () -> buildcraft.platform.TransactionSeamTester::rootCommitCallbackMayOpenATransaction);
        reg.accept("buildcraftunofficial:transaction_refused_commit_leaves_transaction_open_for_close", () -> buildcraft.platform.TransactionSeamTester::refusedCommitLeavesTheTransactionOpenForClose);
        reg.accept("buildcraftunofficial:transaction_doubly_refused_root_leaves_no_stuck_callback_queue", () -> buildcraft.platform.TransactionSeamTester::doublyRefusedRootLeavesNoStuckCallbackQueue);
        // The adapters over Fabric's own storage types (FabricFluidStorages, FabricItemStorages); a NeoForge node has no
        // such adapter, so its body is empty there.
        reg.accept("buildcraftunofficial:fabric_foreign_storage_adapters", () -> buildcraft.platform.fabric.FabricAdapterTester::foreignStorageViews);
        reg.accept("buildcraftunofficial:stripes_item_pipe_extends_line", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesMovesTester::testItemPipeExtendsTheLine);
        reg.accept("buildcraftunofficial:stripes_void_pipe_retracts_line", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesMovesTester::testVoidPipeRetractsTheLine);
        reg.accept("buildcraftunofficial:stripes_void_pipe_retracts_sideways", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesMovesTester::testVoidPipeRetractsSideways);
        reg.accept("buildcraftunofficial:stripes_refused_extension_returns_stack", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesMovesTester::testRefusedExtensionSendsTheStackBack);
        reg.accept("buildcraftunofficial:stripes_refused_placement_returns_same_tick_stacks", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesMovesTester::testRefusedPlacementSendsBothSameTickStacksBack);
        reg.accept("buildcraftunofficial:stripes_lone_pipe_drops_what_it_cannot_send_back", () -> buildcraft.transport.pipe.behaviour.PipeBehaviourStripesMovesTester::testLoneStripesPipeDropsWhatItCannotSendBack);
        
        // Shape Patterns
        reg.accept("buildcraftunofficial:shape_pattern_tiny_template", () -> buildcraft.core.builders.patterns.ShapePatternsTester::testTinyTemplate);
        reg.accept("buildcraftunofficial:shape_pattern_sphere_equality", () -> buildcraft.core.builders.patterns.ShapePatternsTester::testSphereEquality);
        // List Matching
        reg.accept("buildcraftunofficial:list_tools_matching", () -> buildcraft.lib.list.ListTester::testTools);
        reg.accept("buildcraftunofficial:list_tags_matching", () -> buildcraft.lib.list.ListTester::testTags);
        reg.accept("buildcraftunofficial:list_armor_matching", () -> buildcraft.lib.list.ListTester::testArmor);
        reg.accept("buildcraftunofficial:list_fluid_matching", () -> buildcraft.lib.list.ListTester::testFluid);
        reg.accept("buildcraftunofficial:list_end_to_end_by_type", () -> buildcraft.lib.list.ListTester::testEndToEndByType);
        reg.accept("buildcraftunofficial:list_tags_single_segment_material_fallback", () -> buildcraft.lib.list.ListTester::testTagsSingleSegmentMaterialFallback);
        reg.accept("buildcraftunofficial:list_tags_ignore_tree_tutorial_tag", () -> buildcraft.lib.list.ListTester::testTagsIgnoreTreeTutorialTag);
        reg.accept("buildcraftunofficial:list_tags_normal_variant_not_material", () -> buildcraft.lib.list.ListTester::testTagsNormalVariantNotMaterial);
        reg.accept("buildcraftunofficial:list_end_to_end_both_flags_union", () -> buildcraft.lib.list.ListTester::testEndToEndBothFlagsUnion);
        reg.accept("buildcraftunofficial:list_precise_enchantment_round_trip", () -> buildcraft.lib.list.ListTester::testPreciseEnchantmentRoundTrip);
        
        // Block-base regression guard: every BlockBCTile_Neptune subclass must declare its own
        // getRenderShape -> RenderShape.MODEL, since BaseEntityBlock defaults it to INVISIBLE on the
        // 1.21.1 node only (dropped at 1.21.10) — see BlockBCTile_Neptune's javadoc.
        reg.accept("buildcraftunofficial:neptune_subclasses_declare_model_render_shape", () -> buildcraft.lib.block.BlockRenderShapeTester::testNeptuneSubclassesDeclareModelRenderShape);

        // Core Blocks
        reg.accept("buildcraftunofficial:fragile_shard_drain_only_container", () -> buildcraft.core.item.FragileShardContainerTester::testShardIsDrainOnlyConsumableContainer);
        reg.accept("buildcraftunofficial:creative_cursor_tank_exchange", () -> buildcraft.factory.CreativeCursorTankTester::testCreativeCursorExchangeGivesResultOnce);
        reg.accept("buildcraftunofficial:held_bucket_stack_tank_exchange", () -> buildcraft.factory.CreativeCursorTankTester::testHeldStackMovesOneContainer);
        reg.accept("buildcraftunofficial:core_spring_water", () -> buildcraft.core.block.SpringTester::testWaterSpring);
        reg.accept("buildcraftunofficial:core_spring_oil", () -> buildcraft.core.block.SpringTester::testOilSpring);
        reg.accept("buildcraftunofficial:core_spring_oil_attaches_tile", () -> buildcraft.core.block.SpringTester::testOilSpringAttachesTile);
        reg.accept("buildcraftunofficial:core_spring_oil_regenerates_through_water", () -> buildcraft.core.block.SpringTester::testOilSpringRegeneratesThroughWater);
        reg.accept("buildcraftunofficial:core_spring_oil_keeps_solid_above", () -> buildcraft.core.block.SpringTester::testOilSpringKeepsSolidBlockAbove);

        // Core Markers
        reg.accept("buildcraftunofficial:marker_orientation", () -> buildcraft.core.marker.MarkerTester::testMarkerOrientation);
        reg.accept("buildcraftunofficial:marker_volume_los", () -> buildcraft.core.marker.MarkerTester::testVolumeLineOfSight);
        reg.accept("buildcraftunofficial:marker_path_los", () -> buildcraft.core.marker.MarkerTester::testPathLineOfSight);
        reg.accept("buildcraftunofficial:marker_volume_triangulation_2d", () -> buildcraft.core.marker.MarkerTester::testVolumeTriangulation2D);
        reg.accept("buildcraftunofficial:marker_volume_triangulation_3d", () -> buildcraft.core.marker.MarkerTester::testVolumeTriangulation3D);
        // Join resync: what a joining client is sent, and that a player joining a level triggers it.
        reg.accept("buildcraftunofficial:marker_join_sync_replays_markers_and_connections", () -> buildcraft.core.marker.MarkerTester::testJoinSyncReplaysMarkersAndConnections);
        reg.accept("buildcraftunofficial:marker_join_event_resyncs_player", () -> buildcraft.lib.marker.MarkerJoinResyncTester::aPlayerJoiningALevelIsResynced);
        // Hermeticity of the marker tests themselves: leftovers from earlier batches must neither corrupt a connection nor survive MarkerArenaUtil.open.
        reg.accept("buildcraftunofficial:marker_leftovers_do_not_corrupt_connections", () -> buildcraft.core.marker.MarkerTester::testLeftoverMarkersDoNotCorruptConnections);
        reg.accept("buildcraftunofficial:marker_open_evicts_leftovers", () -> buildcraft.core.marker.MarkerTester::testOpenEvictsLeftoverMarkers);
        reg.accept("buildcraftunofficial:marker_session_cleans_up_on_failure", () -> buildcraft.core.marker.MarkerTester::testSessionCleansUpWhenBodyThrows);

        // Oil generation primitives (SurfacePool shape + defensive tree-clearing)
        reg.accept("buildcraftunofficial:oilgen_set_oil_skips_unloaded_chunk", () -> buildcraft.energy.generation.OilGenStructureTester::testSetOilSkipsUnloadedChunk);
        reg.accept("buildcraftunofficial:oilgen_set_oil_skips_block_entity", () -> buildcraft.energy.generation.OilGenStructureTester::testSetOilSkipsBlockEntity);
        reg.accept("buildcraftunofficial:oilgen_set_oil_skips_unloaded_neighbour", () -> buildcraft.energy.generation.OilGenStructureTester::testSetOilSkipsUnloadedHorizontalNeighbour);
        reg.accept("buildcraftunofficial:oilgen_surface_pool_floor_spares_arena_cells", () -> buildcraft.energy.generation.OilGenStructureTester::testPoolFloorSparesTheArenaCell);
        reg.accept("buildcraftunofficial:oilgen_surface_pool_clean_shape", () -> buildcraft.energy.generation.OilGenStructureTester::testSurfacePoolCleanShape);
        reg.accept("buildcraftunofficial:oilgen_surface_pool_clears_tall_tree_fully", () -> buildcraft.energy.generation.OilGenStructureTester::testSurfacePoolClearsTallTreeFully);
        reg.accept("buildcraftunofficial:oilgen_feature_attached_to_biomes", () -> buildcraft.energy.generation.OilGenStructureTester::testOilFeatureAttachedToBiomes);
        reg.accept("buildcraftunofficial:oilgen_nether_cavern_spout_stops_at_first_air", () -> buildcraft.energy.generation.OilGenStructureTester::testNetherCavernSpoutStopsAtFirstAirAndKeepsRoof);

        // Energy Engines
        reg.accept("buildcraftunofficial:engine_redstone_dry_run", () -> buildcraft.energy.EngineTester::testRedstoneEngineDryRunHeat);
        reg.accept("buildcraftunofficial:engine_redstone_safe_limit", () -> buildcraft.energy.EngineTester::testRedstoneEngineSafeLimit);
        reg.accept("buildcraftunofficial:engine_stirling_fuel", () -> buildcraft.energy.EngineTester::testStirlingEngineFuel);
        reg.accept("buildcraftunofficial:engine_stirling_lava_bucket", () -> buildcraft.energy.EngineTester::testStirlingEngineLavaBucketLeavesBucket);
        reg.accept("buildcraftunofficial:engine_stirling_releases_stored_power", () -> buildcraft.energy.EngineTester::testStirlingEngineReleasesStoredPowerWithoutFuel);
        reg.accept("buildcraftunofficial:engine_stirling_explosion", () -> buildcraft.energy.EngineTester::testStirlingEngineExplosion);
        reg.accept("buildcraftunofficial:engine_combustion_stable", () -> buildcraft.energy.EngineTester::testCombustionEngineStable);
        reg.accept("buildcraftunofficial:engine_overheat_no_explode_default", () -> buildcraft.energy.EngineTester::testStirlingEngineOverheatNoExplodeDefault);
        reg.accept("buildcraftunofficial:engine_overheat_explodes_when_configured", () -> buildcraft.energy.EngineTester::testStirlingEngineExplodesWhenConfigured);
        reg.accept("buildcraftunofficial:engine_clear_overheat_api", () -> buildcraft.energy.EngineTester::testEngineClearOverheatApi);
        reg.accept("buildcraftunofficial:engine_wrench_clear_overheat_wears_once", () -> buildcraft.energy.EngineTester::testWrenchClearOverheatWearsOnce);
        reg.accept("buildcraftunofficial:engine_has_alternate_receiver_isolated", () -> buildcraft.energy.EngineTester::testEngineHasAlternateReceiverIsolated);
        reg.accept("buildcraftunofficial:engine_redstone_no_fe_autoconvert", () -> buildcraft.energy.EngineTester::testRedstoneEngineDoesNotAutoconvertToFe);
        // Upstream 7.1.x tail sweep regression pins (autoworkbench #3307, comparator output).
        reg.accept("buildcraftunofficial:autoworkbench_resumes_after_input", () -> buildcraft.factory.UpstreamTailRegressionTester::testAutoWorkbenchResumesAfterInputArrives);
        reg.accept("buildcraftunofficial:tank_drives_comparator", () -> buildcraft.factory.UpstreamTailRegressionTester::testTankDrivesComparator);
        reg.accept("buildcraftunofficial:filtered_buffer_drives_comparator", () -> buildcraft.factory.UpstreamTailRegressionTester::testFilteredBufferDrivesComparator);
        reg.accept("buildcraftunofficial:requester_drives_comparator", () -> buildcraft.factory.UpstreamTailRegressionTester::testRequesterDrivesComparator);
        reg.accept("buildcraftunofficial:chute_drives_comparator", () -> buildcraft.factory.UpstreamTailRegressionTester::testChuteDrivesComparator);
        reg.accept("buildcraftunofficial:foreign_wrench_detection", () -> buildcraft.lib.misc.WrenchTagTester::testForeignWrenchDetection);
        reg.accept("buildcraftunofficial:foreign_wrench_rotates_engine", () -> buildcraft.lib.misc.WrenchTagTester::testForeignWrenchRotatesEngine);
        reg.accept("buildcraftunofficial:combustion_engine_coolant_accepts_ice", () -> buildcraft.energy.EngineTester::testCombustionEngineCoolantTankAcceptsIce);
        reg.accept("buildcraftunofficial:engine_combustion_overheat_coolant_recovery", () -> buildcraft.energy.EngineTester::testCombustionEngineOverheatCoolantRecovery);
        reg.accept("buildcraftunofficial:combustion_engine_cools_to_green_equilibrium", () -> buildcraft.energy.EngineTester::testCombustionEngineCoolsToGreenEquilibrium);
        reg.accept("buildcraftunofficial:combustion_engine_coolant_draw_per_tick_bounded", () -> buildcraft.energy.EngineTester::testCombustionEngineCoolantDrawPerTickBounded);

        // Engine fuel registry — data source for the JEI combustion-fuel/coolant categories
        reg.accept("buildcraftunofficial:fuel_registry_populated_for_jei", () -> buildcraft.energy.FuelRegistryTester::testFuelRegistryPopulatedForJei);

        // JEI "+" recipe-transfer move logic (Assembly Table / Distiller / Heat Exchanger)
        reg.accept("buildcraftunofficial:jei_transfer_moves_items", () -> buildcraft.lib.compat.jei.JeiTransferTester::testTransferMovesItems);
        reg.accept("buildcraftunofficial:jei_transfer_moves_bucket", () -> buildcraft.lib.compat.jei.JeiTransferTester::testTransferMovesBucket);
        reg.accept("buildcraftunofficial:jei_transfer_skips_missing", () -> buildcraft.lib.compat.jei.JeiTransferTester::testTransferSkipsMissing);
        reg.accept("buildcraftunofficial:jei_transfer_assembly_moves_component_ingredients", () -> buildcraft.silicon.container.AssemblyTableTransferTester::transferMovesComponentCarryingIngredients);
        reg.accept("buildcraftunofficial:jei_transfer_assembly_accepts_like_the_table", () -> buildcraft.silicon.container.AssemblyTableTransferTester::transferAcceptsIngredientsTheWayTheTableDoes);
        reg.accept("buildcraftunofficial:jei_transfer_assembly_only_moves_what_player_holds", () -> buildcraft.silicon.container.AssemblyTableTransferTester::transferOnlyMovesWhatThePlayerHolds);
        reg.accept("buildcraftunofficial:jei_transfer_assembly_honours_max_flag", () -> buildcraft.silicon.container.AssemblyTableTransferTester::transferHonoursTheMaxFlag);
        reg.accept("buildcraftunofficial:jei_transfer_assembly_ignores_unknown_recipe_or_output", () -> buildcraft.silicon.container.AssemblyTableTransferTester::transferIgnoresAnUnknownRecipeOrOutput);
        reg.accept("buildcraftunofficial:jei_transfer_assembly_facade_output", () -> buildcraft.silicon.container.AssemblyTableTransferTester::transferFacadeOutputMovesTheBlockItNeeds);

        // Energy Converter (Dynamo MJ + FE Engine)
        reg.accept("buildcraftunofficial:dynamo_upgrade_slot_filtering", () -> buildcraft.energy.EnergyConverterTester::testDynamoUpgradeSlotFiltering);
        reg.accept("buildcraftunofficial:engine_fe_upgrade_slot_filtering", () -> buildcraft.energy.EnergyConverterTester::testEngineFeUpgradeSlotFiltering);
        reg.accept("buildcraftunofficial:dynamo_upgrade_effectiveness", () -> buildcraft.energy.EnergyConverterTester::testDynamoUpgradeEffectiveness);
        reg.accept("buildcraftunofficial:engine_fe_upgrade_effectiveness", () -> buildcraft.energy.EnergyConverterTester::testEngineFeUpgradeEffectiveness);
        reg.accept("buildcraftunofficial:dynamo_gui_insertion", () -> buildcraft.energy.EnergyConverterTester::testDynamoUpgradeGUIInsertion);
        reg.accept("buildcraftunofficial:engine_fe_gui_insertion", () -> buildcraft.energy.EnergyConverterTester::testEngineFeUpgradeGUIInsertion);
        
        // GUI Headless Tests
        reg.accept("buildcraftunofficial:gui_test_dynamo_upgrade", () -> buildcraft.lib.test.gui.GuiTester::testDynamoUpgrade);
        reg.accept("buildcraftunofficial:gui_test_filler_ui", () -> buildcraft.lib.test.gui.GuiTester::testFillerUI);
        // Guide book recipe lookups off the server-synced cache (multiplayer recipe-panel fix)
        // Not on Fabric: loads client classes, which Fabric's dedicated game-test server refuses to load; the Fabric
        // client game test (BCFabricClientGameTest) runs it instead. Not on Forge either: its dedicated server refuses client
        // classes too, and there is no Forge client game test yet (docs/forge-port.md, F5).
        //? if neoforge {
        reg.accept("buildcraftunofficial:guide_recipe_lookup_synced_cache", () -> buildcraft.lib.test.guide.GuideRecipeLookupTester::testGuideRecipeLookupFromSyncedCache);
        //?}
        // Slot Tests
        reg.accept("buildcraftunofficial:slot_max_stack_size", () -> buildcraft.lib.gui.SlotBaseTester::testSlotMaxStackSize);

        // Filler Inventory Filtering
        reg.accept("buildcraftunofficial:filler_block_item_filter", () -> buildcraft.builders.FillerInventoryTester::testFillerBlockItemFilter);
        // The Filler's preview cubes: only cells still empty, farthest first, the nearest kept past the cap, scanned rarely.
        reg.accept("buildcraftunofficial:filler_preview_draws_only_empty_cells_farthest_first", () -> buildcraft.builders.FillerPreviewTester::previewDrawsOnlyWhatIsStillEmptyFarthestFirst);
        // A Filler left over from the Filler Planner days takes its Volume Box, pattern and invert flag over by ticking.
        reg.accept("buildcraftunofficial:filler_planner_save_migrates", () -> buildcraft.builders.tile.FillerPlannerMigrationTester::aFillerBesideAPlannerBoxTakesItOverByTicking);
        // A weakly fed Filler spends its power as it arrives: the work signal clients get must still read as working.
        reg.accept("buildcraftunofficial:filler_slow_feed_syncs_as_working", () -> buildcraft.builders.tile.FillerProgressTester::aSlowlyFedFillerSyncsAsWorkingAndAStarvedOneDoesNot);
        // A Filler switched back to On after idling re-reads its whole box first: a block lost meanwhile is rebuilt, queued work is kept.
        reg.accept("buildcraftunofficial:filler_loop_to_on_rebuilds_broken_block", () -> buildcraft.builders.snapshot.FillerRearmTester::loopFillerSwitchedToOnRebuildsABrokenBlock);
        reg.accept("buildcraftunofficial:filler_off_to_on_rebuilds_broken_block", () -> buildcraft.builders.snapshot.FillerRearmTester::offFillerSwitchedToOnRebuildsABrokenBlock);
        reg.accept("buildcraftunofficial:filler_off_on_mid_build_keeps_queued_tasks", () -> buildcraft.builders.snapshot.FillerRearmTester::offOnMidBuildKeepsQueuedTasks);
        reg.accept("buildcraftunofficial:filler_finished_on_given_resources_rebuilds_broken_block", () -> buildcraft.builders.snapshot.FillerRearmTester::finishedOnFillerGivenResourcesRebuildsABrokenBlock);

        // Quarry frames must not be washed away (and dropped) by flowing fluid (infinite-frame exploit).
        reg.accept("buildcraftunofficial:frame_not_washed_away_by_fluid", () -> buildcraft.builders.block.BlockFrameTester::testFrameNotWashedAwayByFluid);
        reg.accept("buildcraftunofficial:quarry_rig_fire_immune", () -> buildcraft.builders.entity.EntityQuarryRigTester::testRigIsFireImmune);

        // Template Builder — fillable-slot classification (grass tufts / snow / fluids).
        // Regression guard for the user-reported "Filler with Excavate doesn't clear grass
        // tufts" bug: TemplateBuilder.isBlockCorrect used to flag any non-air block as
        // CORRECT, so replaceable blocks (tall_grass, snow_layer, …) sat unfilled in the
        // box. Fluids stay excluded so the fluid-mode logic keeps owning that path.
        reg.accept("buildcraftunofficial:template_fillable_air", () -> buildcraft.builders.snapshot.TemplateBuilderFillableSlotTester::testAirIsFillable);
        reg.accept("buildcraftunofficial:template_fillable_tall_grass", () -> buildcraft.builders.snapshot.TemplateBuilderFillableSlotTester::testTallGrassIsFillable);
        reg.accept("buildcraftunofficial:template_fillable_short_grass", () -> buildcraft.builders.snapshot.TemplateBuilderFillableSlotTester::testShortGrassIsFillable);
        reg.accept("buildcraftunofficial:template_fillable_snow_layer", () -> buildcraft.builders.snapshot.TemplateBuilderFillableSlotTester::testSnowLayerIsFillable);
        reg.accept("buildcraftunofficial:template_fillable_water_source_excluded", () -> buildcraft.builders.snapshot.TemplateBuilderFillableSlotTester::testWaterSourceIsNotFillable);
        reg.accept("buildcraftunofficial:template_fillable_lava_source_excluded", () -> buildcraft.builders.snapshot.TemplateBuilderFillableSlotTester::testLavaSourceIsNotFillable);
        reg.accept("buildcraftunofficial:template_fillable_solid_not", () -> buildcraft.builders.snapshot.TemplateBuilderFillableSlotTester::testSolidBlockIsNotFillable);
        reg.accept("buildcraftunofficial:template_fillable_waterlogged_fence_not", () -> buildcraft.builders.snapshot.TemplateBuilderFillableSlotTester::testWaterloggedFenceIsNotFillable);

        // Builder Drops (self + inventory contents)
        reg.accept("buildcraftunofficial:builder_drops_contents_and_self", () -> buildcraft.builders.BuilderDropsTester::testBuilderDropsContentsAndSelf);
        reg.accept("buildcraftunofficial:architect_drops_contents_and_self", () -> buildcraft.builders.BuilderDropsTester::testArchitectDropsContentsAndSelf);
        // Architect refuses a scan whose snapshot could not be read back (cell cap), before it starts.
        reg.accept("buildcraftunofficial:architect_refuses_oversized_scan", () -> buildcraft.builders.ArchitectScanRefusalTester::testOversizedBoxIsRefusedAndASmallOneStillScans);
        // Builder consumed-path NBT round-trip — gates both the client-side path-laser
        // render and the server-side chunk-reload persistence of the route.
        reg.accept("buildcraftunofficial:builder_path_survives_nbt_roundtrip", () -> buildcraft.builders.BuilderDropsTester::testBuilderPathSurvivesNbtRoundTrip);

        // Snapshot.countNonAirCells — drives start_of_something_big's 1024 threshold.
        reg.accept("buildcraftunofficial:snapshot_template_counts_set_bits", () -> buildcraft.builders.snapshot.SnapshotCountNonAirCellsTester::testTemplateCountsSetBits);
        reg.accept("buildcraftunofficial:snapshot_blueprint_excludes_air", () -> buildcraft.builders.snapshot.SnapshotCountNonAirCellsTester::testBlueprintExcludesAirEntries);
        reg.accept("buildcraftunofficial:snapshot_blueprint_fluid_source_counts", () -> buildcraft.builders.snapshot.SnapshotCountNonAirCellsTester::testBlueprintFluidSourceCountsAsNonAir);
        reg.accept("buildcraftunofficial:snapshot_blueprint_empty_null_safety", () -> buildcraft.builders.snapshot.SnapshotCountNonAirCellsTester::testBlueprintEmptyAndNullSafety);

        // Offline pipe-model reconstruction for the blueprint 3D preview (PipePreviewModel).
        // Pipes share one block, so the preview must rebuild each pipe's real model from its
        // captured NBT instead of new ItemStack(block) (which resolves every pipe to the Wooden
        // Diamond FE Pipe, standing up). The model KEY needs only the pipe registry, not GL.
        reg.accept("buildcraftunofficial:pipe_preview_all_definitions_reconstruct", () -> buildcraft.builders.client.render.pip.PipePreviewModelTester::testAllPipeDefinitionsReconstruct);
        reg.accept("buildcraftunofficial:pipe_preview_connection_bits_decode", () -> buildcraft.builders.client.render.pip.PipePreviewModelTester::testConnectionBitsDecodeIntoModelKey);
        reg.accept("buildcraftunofficial:pipe_preview_bad_nbt_yields_null", () -> buildcraft.builders.client.render.pip.PipePreviewModelTester::testBadNbtYieldsNull);

        // Compressed-NBT payload framing — encoder/decoder must agree on the exact byte
        // length, otherwise netty drops the custom_payload packet with "found N bytes extra".
        reg.accept("buildcraftunofficial:architect_preview_payload_roundtrip_small", () -> buildcraft.builders.snapshot.CompressedNbtPayloadFramingTester::testArchitectPreviewPayloadRoundTripSmall);
        reg.accept("buildcraftunofficial:architect_preview_payload_roundtrip_medium", () -> buildcraft.builders.snapshot.CompressedNbtPayloadFramingTester::testArchitectPreviewPayloadRoundTripMedium);
        reg.accept("buildcraftunofficial:architect_preview_payload_roundtrip_large", () -> buildcraft.builders.snapshot.CompressedNbtPayloadFramingTester::testArchitectPreviewPayloadRoundTripLarge);
        reg.accept("buildcraftunofficial:architect_preview_payload_roundtrip_huge", () -> buildcraft.builders.snapshot.CompressedNbtPayloadFramingTester::testArchitectPreviewPayloadRoundTripHuge);
        reg.accept("buildcraftunofficial:architect_preview_payload_roundtrip_boundary_sweep", () -> buildcraft.builders.snapshot.CompressedNbtPayloadFramingTester::testArchitectPreviewPayloadRoundTripBoundarySweep);
        reg.accept("buildcraftunofficial:snapshot_response_payload_roundtrip_medium", () -> buildcraft.builders.snapshot.CompressedNbtPayloadFramingTester::testSnapshotResponsePayloadRoundTripMedium);
        reg.accept("buildcraftunofficial:snapshot_response_payload_roundtrip_large", () -> buildcraft.builders.snapshot.CompressedNbtPayloadFramingTester::testSnapshotResponsePayloadRoundTripLarge);

        // Builder paving_the_way + start_of_something_big — predicates and NBT shape.
        reg.accept("buildcraftunofficial:builder_paving_rejects_no_path", () -> buildcraft.builders.tile.BuilderAdvancementsTester::testPavingTheWayRejectsSinglePositionBuilder);
        reg.accept("buildcraftunofficial:builder_paving_rejects_mid_path", () -> buildcraft.builders.tile.BuilderAdvancementsTester::testPavingTheWayRejectsMidPath);
        reg.accept("buildcraftunofficial:builder_paving_accepts_at_last_position", () -> buildcraft.builders.tile.BuilderAdvancementsTester::testPavingTheWayAcceptsAtLastPosition);
        reg.accept("buildcraftunofficial:builder_big_structure_threshold_matches_spec", () -> buildcraft.builders.tile.BuilderAdvancementsTester::testBigStructureThresholdMatchesSpec);
        reg.accept("buildcraftunofficial:builder_advancement_state_survives_nbt_roundtrip", () -> buildcraft.builders.tile.BuilderAdvancementsTester::testNbtRoundTripPreservesAdvancementState);
        reg.accept("buildcraftunofficial:builder_fresh_advancement_state_zero", () -> buildcraft.builders.tile.BuilderAdvancementsTester::testFreshBuilderAdvancementStateIsZero);

        // Quarry TaskBreakBlock drop routing in both phases (frame-clearing drillPos=null, mining drillPos!=null)
        reg.accept("buildcraftunofficial:quarry_frame_clearing_routes_drops", () -> buildcraft.builders.tile.TileQuarryDropsTester::testFrameClearingRoutesDropsToAdjacentChest);
        reg.accept("buildcraftunofficial:quarry_mining_routes_drops", () -> buildcraft.builders.tile.TileQuarryDropsTester::testMiningRoutesDropsToAdjacentChest);
        reg.accept("buildcraftunofficial:quarry_tick_reconciles_stale_mining_floor", () -> buildcraft.builders.tile.TileQuarryMiningDepthTester::testTickReconcilesStaleMiningFloor);
        // Drill-descent fluid gate: water passable, lava blocks (1.12.2 parity, matching the Mining Well)
        reg.accept("buildcraftunofficial:quarry_lava_blocks_drill", () -> buildcraft.builders.tile.TileQuarryFluidPassabilityTester::testLavaBlocksDrillButWaterDoesNot);
        // A waterlogged block on the frame line is broken (with drops) before the frame goes in, never framed over.
        reg.accept("buildcraftunofficial:quarry_frame_breaks_waterlogged_block", () -> buildcraft.builders.tile.TileQuarryFluidPassabilityTester::testFrameLineWaterloggedBlockIsBrokenNotOverwritten);
        // A cell in the frame volume the quarry may never mine (bedrock, a claim-protected block) is skipped, not
        // spun on forever: the rest of the frame is built and the drill starts.
        reg.accept("buildcraftunofficial:quarry_frame_completes_around_bedrock", () -> buildcraft.builders.tile.TileQuarryUnminableFrameTester::testFrameCompletesAroundBedrock);
        reg.accept("buildcraftunofficial:quarry_frame_completes_around_claim", () -> buildcraft.builders.tile.TileQuarryUnminableFrameTester::testFrameCompletesAroundClaimProtectedBlock);
        // ... and once the claim is lifted (no event fires) the quarry asks again on its own and fills the gap.
        reg.accept("buildcraftunofficial:quarry_frame_completes_after_claim_lifted", () -> buildcraft.builders.tile.TileQuarryUnminableFrameTester::testFrameCompletesAfterClaimIsLifted);
        // ... and when the parked block is gone for good (bare cell, claim still standing) the retry fills the gap too.
        reg.accept("buildcraftunofficial:quarry_frame_fills_gap_when_parked_cell_becomes_bare", () -> buildcraft.builders.tile.TileQuarryUnminableFrameTester::testFrameFillsGapWhenParkedCellBecomesBare);
        // The frame block is placed by the quarry itself, so it asks for the placement like the Builder does: a frame-line
        // cell a claim refuses is a parked gap, asked again once its window ends (the cell stays air, so the retry cannot
        // tell the lift by the cell changing), and a claim that appears while the block is being made still stops it.
        reg.accept("buildcraftunofficial:quarry_frame_skips_cell_where_placement_refused", () -> buildcraft.builders.tile.TileQuarryUnminableFrameTester::testFrameSkipsCellWherePlacementIsRefused);
        reg.accept("buildcraftunofficial:quarry_frame_fills_gap_after_placement_claim_lifted", () -> buildcraft.builders.tile.TileQuarryUnminableFrameTester::testFrameFillsGapAfterPlacementClaimIsLifted);
        reg.accept("buildcraftunofficial:quarry_frame_fills_gap_after_placement_lifted_under_break_claim", () -> buildcraft.builders.tile.TileQuarryUnminableFrameTester::testFrameFillsGapAfterPlacementLiftedUnderBreakClaim);
        reg.accept("buildcraftunofficial:quarry_frame_cell_claimed_mid_task_not_framed", () -> buildcraft.builders.tile.TileQuarryUnminableFrameTester::testFrameCellClaimedMidTaskIsNotFramed);
        // A finished (or not-yet-working) quarry must request 0 MJ so feeding engines idle down
        // instead of overheating while topping off a 24k buffer that's about to be torn down.
        reg.accept("buildcraftunofficial:quarry_idle_requests_no_power", () -> buildcraft.builders.tile.TileQuarryIdlePowerTester::testIdleQuarryRequestsNoPower);

        // Per-tick cost gates: a finished quarry must go inactive (frame-scan loop + chunk tickets shut
        // off) and updateRigs() must no-op while the drill is stationary — the "massive performance
        // drain" report was a finished quarry ticking + force-loading its footprint forever.
        reg.accept("buildcraftunofficial:quarry_finished_goes_inactive", () -> buildcraft.builders.tile.TileQuarryPerfGatingTester::testFinishedQuarryGoesInactive);
        reg.accept("buildcraftunofficial:quarry_update_rigs_skips_when_stationary", () -> buildcraft.builders.tile.TileQuarryPerfGatingTester::testUpdateRigsSkipsWhenStationary);

        // Owner-on-placement contract — load-bearing for both quarry advancements
        reg.accept("buildcraftunofficial:quarry_on_placed_by_records_owner", () -> buildcraft.builders.tile.TileQuarryOwnerTester::onPlacedByRecordsOwner);
        reg.accept("buildcraftunofficial:quarry_adopts_resized_marker_box", () -> buildcraft.builders.tile.TileQuarryAreaAdoptionTester::adoptsResizedMarkerBox);
        // Taking markers breaks them: a Quarry, Filler, Architect Table or Builder asks claim mods first, as its
        // owner, and refused anywhere leaves them standing and is what it is with no markers there.
        reg.accept("buildcraftunofficial:quarry_leaves_markers_it_may_not_break", () -> buildcraft.builders.tile.MarkerTakingProtectionTester::quarryLeavesMarkersItMayNotBreak);
        reg.accept("buildcraftunofficial:filler_leaves_markers_it_may_not_break", () -> buildcraft.builders.tile.MarkerTakingProtectionTester::fillerLeavesMarkersItMayNotBreak);
        reg.accept("buildcraftunofficial:architect_table_leaves_markers_it_may_not_break", () -> buildcraft.builders.tile.MarkerTakingProtectionTester::architectTableLeavesMarkersItMayNotBreak);
        reg.accept("buildcraftunofficial:builder_leaves_path_markers_it_may_not_break", () -> buildcraft.builders.tile.MarkerTakingProtectionTester::builderLeavesPathMarkersItMayNotBreak);
        // A closed loop of path markers names its first marker twice; a Builder placed at it asks about it once.
        reg.accept("buildcraftunofficial:builder_takes_looped_path_asking_once", () -> buildcraft.builders.tile.MarkerTakingProtectionTester::builderTakesLoopedPathAskingOnce);
        // What stands behind a machine may be another mod's area or path provider: its block is asked about first.
        reg.accept("buildcraftunofficial:machines_ask_before_taking_another_mods_provider", () -> buildcraft.builders.tile.MarkerTakingProtectionTester::machinesAskBeforeTakingAnotherModsProvider);

        // Per-owner pairing predicate gating the destroying_the_world advancement
        reg.accept("buildcraftunofficial:destroying_the_world_same_player_grants", () -> buildcraft.builders.tile.DestroyingTheWorldTester::samePlayerTwoFullQuarriesGrants);
        reg.accept("buildcraftunofficial:destroying_the_world_different_owners_no_grant", () -> buildcraft.builders.tile.DestroyingTheWorldTester::differentOwnersDoNotGrant);
        reg.accept("buildcraftunofficial:destroying_the_world_undersized_no_grant", () -> buildcraft.builders.tile.DestroyingTheWorldTester::undersizedFrameDoesNotGrant);
        reg.accept("buildcraftunofficial:destroying_the_world_outside_window_no_grant", () -> buildcraft.builders.tile.DestroyingTheWorldTester::outsideWindowDoesNotGrant);
        reg.accept("buildcraftunofficial:destroying_the_world_never_stamped_no_grant", () -> buildcraft.builders.tile.DestroyingTheWorldTester::neverStampedDoesNotGrant);

        // Blueprint palette replacement (used by the Replacer block).
        // Logic also verified end-to-end in-client via the Replacer GUI.
        reg.accept("buildcraftunofficial:blueprint_replace_scan_context", () -> buildcraft.builders.snapshot.BlueprintReplaceTester::testScanContextDifferenceDoesNotBlockMatch);
        reg.accept("buildcraftunofficial:blueprint_replace_data_untouched", () -> buildcraft.builders.snapshot.BlueprintReplaceTester::testReplaceLeavesDataArrayUntouched);
        reg.accept("buildcraftunofficial:blueprint_replace_multi_occurrences", () -> buildcraft.builders.snapshot.BlueprintReplaceTester::testMultipleOccurrencesInPaletteAllReplaced);
        reg.accept("buildcraftunofficial:blueprint_replace_no_match", () -> buildcraft.builders.snapshot.BlueprintReplaceTester::testNoMatchLeavesPaletteUnchanged);
        reg.accept("buildcraftunofficial:blueprint_count_matching_cells", () -> buildcraft.builders.snapshot.BlueprintReplaceTester::testCountMatchingCellsCountsBlocks);
        reg.accept("buildcraftunofficial:blueprint_replace_null_noop", () -> buildcraft.builders.snapshot.BlueprintReplaceTester::testReplaceNullIsNoOp);
        reg.accept("buildcraftunofficial:replacer_empty_to_removes_matches", () -> buildcraft.builders.tile.TileReplacerRemoveTester::emptyToSlotRemovesMatches);

        // Builder fluid-handling mode (waterlog/destroy at place sites; enum sanity).
        reg.accept("buildcraftunofficial:fluidmode_replace_water_waterloggable", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testReplaceWaterSourceWithWaterloggableBlock);
        reg.accept("buildcraftunofficial:fluidmode_replace_water_solid", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testReplaceWaterSourceWithSolidBlock);
        reg.accept("buildcraftunofficial:fluidmode_replace_lava_waterloggable", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testReplaceLavaSourceWithWaterloggableBlock);
        reg.accept("buildcraftunofficial:fluidmode_clear_destroys_source_at_place", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testClearDestroysSourceInsteadOfWaterlogging);
        reg.accept("buildcraftunofficial:fluidmode_flowing_not_destroyed", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testFlowingFluidIsNotSpeciallyDestroyed);
        reg.accept("buildcraftunofficial:fluidmode_cycle_all_states", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testFluidModeCyclesThroughAllStates);
        reg.accept("buildcraftunofficial:fluidmode_ordinal_clamps", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testFluidModeFromOrdinalClampsOutOfRange);
        reg.accept("buildcraftunofficial:fluidmode_isbuilt_accepts_waterlogged_world", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testIsBuiltAcceptsWorldWaterloggedWhenSchematicDry);
        reg.accept("buildcraftunofficial:fluidmode_isbuilt_rejects_dry_world", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testIsBuiltRejectsWorldDryWhenSchematicWaterlogged);
        reg.accept("buildcraftunofficial:fluidmode_fragile_deferred_with_neighbour_source", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testFragileBlockDeferredWhenNeighbourSourceExists);
        reg.accept("buildcraftunofficial:fluidmode_fragile_placed_when_isolated", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testFragileBlockPlacedWhenSourceIsIsolated);
        reg.accept("buildcraftunofficial:fluidmode_solid_placed_despite_adjacent_fluid", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testSolidBlockPlacedDespiteAdjacentFluid);
        reg.accept("buildcraftunofficial:fluidmode_fragile_deferred_for_fluid_above", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testFragileBlockDeferredForFluidAbove);
        reg.accept("buildcraftunofficial:fluidmode_waterloggable_not_deferred", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testWaterloggableBlockNotDeferredNearWater);
        reg.accept("buildcraftunofficial:fluidmode_no_replace_defers_fragile", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testNoReplaceModeDefersFragileButHandPlacementDoesNot);
        reg.accept("buildcraftunofficial:fluidmode_failed_place_keeps_source", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testFailedPlacementKeepsFluidSource);
        reg.accept("buildcraftunofficial:fluidmode_placement_leaves_real_block", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testPlacementLeavesARealBlockStanding);
        reg.accept("buildcraftunofficial:fluidmode_placement_leaves_waterlogged_chest_whole", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testPlacementLeavesAWaterloggedChestWhole);
        reg.accept("buildcraftunofficial:schematic_single_failed_place_keeps_clicked_block", () -> buildcraft.builders.item.ItemSchematicSingleTester::testFailedPlacementKeepsTheClickedBlock);
        // A machine or pipe a player builds from a single schematic belongs to that player, not to its captured owner.
        reg.accept("buildcraftunofficial:schematic_single_places_machine_for_the_player", () -> buildcraft.builders.item.ItemSchematicSingleTester::testPlacedMachineBelongsToThePlacingPlayer);
        reg.accept("buildcraftunofficial:builder_replace_breaks_waterlogged_block_before_placing", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testReplaceBuilderBreaksWaterloggedBlockBeforePlacing);
        reg.accept("buildcraftunofficial:builder_two_cell_block_never_placeable_counts_as_built", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testTwoCellBlockItCanNeverPlaceCountsAsBuilt);
        reg.accept("buildcraftunofficial:builder_refund_to_full_grid_drops_leftover", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testRefundToAFullGridDropsTheLeftover);
        reg.accept("buildcraftunofficial:builder_noreplace_placement_leaves_fluid", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testNoReplaceBuilderPlacementLeavesFluidItDoesNotKeep);
        reg.accept("buildcraftunofficial:builder_left_out_block_takes_what_it_holds_up", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testWhatALeftOutBlockHoldsUpCountsAsBuilt);
        reg.accept("buildcraftunofficial:blockutil_break_clears_water_source", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testBreakBlockAndGetDropsClearsWaterSource);
        reg.accept("buildcraftunofficial:blockutil_break_clears_flowing_water", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testBreakBlockAndGetDropsClearsFlowingWater);
        reg.accept("buildcraftunofficial:blockutil_break_solid_blocks", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testBreakBlockAndGetDropsStillBreaksSolidBlocks);
        reg.accept("buildcraftunofficial:blockutil_break_honours_tool_for_loot", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testBreakBlockAndGetDropsHonoursToolForLoot);
        reg.accept("buildcraftunofficial:blockutil_break_respects_tool_tier", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testBreakBlockAndGetDropsRespectsToolTier);
        reg.accept("buildcraftunofficial:blockutil_break_with_xp_reports_xp", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testBreakBlockAndGetDropsWithXpReportsXp);
        reg.accept("buildcraftunofficial:blockutil_break_captures_fluid_source", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testBreakBlockAndGetDropsWithXpCapturesFluidSource);
        reg.accept("buildcraftunofficial:blockutil_break_skips_flowing_fluid_capture", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testBreakBlockAndGetDropsWithXpSkipsFlowingFluidCapture);
        reg.accept("buildcraftunofficial:blockutil_water_break_cost", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testWaterBreakCostIsOneMj);
        reg.accept("buildcraftunofficial:blockutil_lava_break_cost", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testLavaBreakCostIsOneMj);
        reg.accept("buildcraftunofficial:blockutil_stone_break_cost_unchanged", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testSolidBlockBreakCostUnchanged);
        reg.accept("buildcraftunofficial:fluidmode_replace_still_opportunistically_waterlogs", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testReplaceModeStillOpportunisticallyWaterlogs);
        reg.accept("buildcraftunofficial:fluidmode_isbuilt_strict_in_clear", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testIsBuiltStrictInClearMode);
        reg.accept("buildcraftunofficial:fluidmode_isbuilt_lenient_in_replace", () -> buildcraft.builders.snapshot.FluidHandlingModeTester::testIsBuiltLenientInReplaceMode);
        // Live Builder tick loop in CLEAR mode: a dry waterloggable beside OUTSIDE water must not loop.
        reg.accept("buildcraftunofficial:builder_clear_outside_reflood_settles", () -> buildcraft.builders.BuilderRefloodTester::clearModeToleratesOutsideFedWaterlogging);
        reg.accept("buildcraftunofficial:builder_clear_outside_reflood_cascade_settles", () -> buildcraft.builders.BuilderRefloodTester::clearModeToleratesCascadingWaterlogging);
        reg.accept("buildcraftunofficial:builder_clear_still_dries_bucket_waterlogged", () -> buildcraft.builders.BuilderRefloodTester::clearModeStillDriesBucketWaterloggedBlock);
        reg.accept("buildcraftunofficial:builder_clear_reflood_spread_into_air_settles", () -> buildcraft.builders.BuilderRefloodTester::clearModeToleratesWaterSpreadIntoAirFromToleratedBlock);
        reg.accept("buildcraftunofficial:builder_clear_reflood_air_source_settles", () -> buildcraft.builders.BuilderRefloodTester::clearModeToleratesInfiniteSourceInAirCell);
        reg.accept("buildcraftunofficial:builder_clear_reflood_distant_fragile_builds", () -> buildcraft.builders.BuilderRefloodTester::clearModeToleratedWaterDoesNotBlockDistantFragileBlocks);
        reg.accept("buildcraftunofficial:builder_clear_reflood_fragile_beside_water_accepted", () -> buildcraft.builders.BuilderRefloodTester::clearModeAcceptsFragileBlockBesideToleratedWater);
        reg.accept("buildcraftunofficial:builder_clear_flanked_no_floor_dries", () -> buildcraft.builders.BuilderRefloodTester::clearModeDriesFlankedBlockWithNoFloor);
        reg.accept("buildcraftunofficial:builder_clear_bubble_column_is_mopped", () -> buildcraft.builders.BuilderRefloodTester::clearModeMopsBubbleColumn);
        reg.accept("buildcraftunofficial:builder_clear_bubble_column_resourced_settles", () -> buildcraft.builders.BuilderRefloodTester::clearModeToleratesBubbleColumnResourcedByOutsideWater);
        reg.accept("buildcraftunofficial:builder_no_replace_leaves_bubble_column", () -> buildcraft.builders.BuilderRefloodTester::noReplaceLeavesBubbleColumn);
        reg.accept("buildcraftunofficial:builder_clear_reflood_fragile_resourced_accepted", () -> buildcraft.builders.BuilderRefloodTester::clearModeAcceptsFragileCellResourcedByOutsideWater);
        reg.accept("buildcraftunofficial:builder_clear_fragile_outside_lava_accepted", () -> buildcraft.builders.BuilderRefloodTester::clearModeAcceptsFragileCellBesideOutsideLava);
        reg.accept("buildcraftunofficial:builder_clear_outside_lava_into_air_settles", () -> buildcraft.builders.BuilderRefloodTester::clearModeToleratesOutsideLavaFlowingIntoAirCell);
        // The whole-box fluid sweep behind the place-task gate must not run every tick.
        reg.accept("buildcraftunofficial:builder_fluid_sweep_bounded_with_tolerated_water", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::toleratedWaterDoesNotMakeTheBuilderSweepEveryTick);
        reg.accept("buildcraftunofficial:builder_fluid_sweep_allocates_nothing_per_cell", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::sweepAllocatesNothingPerCell);
        reg.accept("buildcraftunofficial:builder_fluid_sweep_no_stale_fragile_placement", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::fragilePlacementIsNotLetThroughOnAStaleSweep);
        reg.accept("buildcraftunofficial:builder_fluid_sweep_fresh_gate_once_per_tick", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::freshGateSweepsOnceForSeveralFragilePlacements);
        reg.accept("buildcraftunofficial:builder_replace_settled_water_places_fragile", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::settledWaterDoesNotHoldBackADistantFragileBlock);
        reg.accept("buildcraftunofficial:builder_replace_settled_flowing_water_places_fragile", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::settledFlowingWaterDoesNotHoldBackADistantFragileBlock);
        reg.accept("buildcraftunofficial:builder_replace_fragile_in_settled_water_rests", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::replaceRestsWithFragileCellsInSettledWater);
        reg.accept("buildcraftunofficial:builder_no_replace_fluid_in_solid_cell_rests", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::noReplaceRestsWithFluidInASolidCell);
        reg.accept("buildcraftunofficial:builder_no_replace_fragile_waits_for_reaching_water", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::noReplaceFragilePlacementWaitsForWaterThatCanReachIt);
        reg.accept("buildcraftunofficial:builder_no_replace_settled_water_places_fragile", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::noReplaceSettledWaterDoesNotHoldBackADistantFragileBlock);
        reg.accept("buildcraftunofficial:builder_no_replace_places_waterlogged_into_own_water", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::noReplacePlacesWaterloggedBlockIntoItsOwnWater);
        reg.accept("buildcraftunofficial:builder_replace_breaks_waterlogged_air_cell", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::replaceBreaksWaterloggedBlockInAirCell);
        reg.accept("buildcraftunofficial:builder_no_replace_breaks_waterlogged_air_cell", () -> buildcraft.builders.snapshot.BuilderFluidSweepTester::noReplaceBreaksWaterloggedBlockInAirCell);
        reg.accept("buildcraftunofficial:filler_rests_with_fluid_in_unset_cell", () -> buildcraft.builders.snapshot.FillerFluidTester::fillerRestsWithFluidInAnUnsetCell);

        // Builder block-survival gating (canSurvive guard in SchematicBlockDefault.build()).
        reg.accept("buildcraftunofficial:builder_support_torch_on_floor", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testTorchOnFloorPlaces);
        reg.accept("buildcraftunofficial:builder_support_wall_torch_with_support", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testWallTorchSurvivesWithSupport);
        reg.accept("buildcraftunofficial:builder_support_wall_torch_no_support", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testWallTorchRejectedWithoutSupport);
        reg.accept("buildcraftunofficial:builder_support_ladder_freestanding_rejected", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testLadderRejectedFreestanding);
        reg.accept("buildcraftunofficial:builder_support_fence_always_survives", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testFenceAlwaysSurvives);
        reg.accept("buildcraftunofficial:builder_support_sea_pickle_over_water", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testSeaPickleOverWaterSurvives);
        reg.accept("buildcraftunofficial:builder_leaves_placed_persistent", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testLeavesPlacedAsPersistent);
        reg.accept("buildcraftunofficial:builder_wall_isbuilt_ignores_connections", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testWallIsBuiltIgnoresConnections);
        reg.accept("buildcraftunofficial:builder_fence_isbuilt_ignores_connections", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testFenceIsBuiltIgnoresConnections);
        reg.accept("buildcraftunofficial:builder_deserialize_migrates_wall_ignored_properties", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testDeserializeMigratesIgnoredPropertiesFromCurrentRules);
        reg.accept("buildcraftunofficial:builder_deserialize_migrates_leaves_ignored_properties", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testDeserializeMigratesLeavesIgnoredProperties);
        reg.accept("buildcraftunofficial:builder_tall_grass_places_both_halves", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testTallGrassLowerPlacesBothHalves);
        reg.accept("buildcraftunofficial:builder_two_cell_blocks_link_their_halves", () -> buildcraft.builders.snapshot.SupportRequiredPlacementTester::testEveryTwoCellBlockLinksItsHalves);

        // Container-contents capture — INCLUDE-mode invariants: the items_list extractor
        // surfaces chest contents into computeRequiredItems(), AND the build() path restores
        // those items into the placed chest. Both sides of the player-pays-and-receives flow.
        reg.accept("buildcraftunofficial:container_contents_listed_as_required", () -> buildcraft.builders.snapshot.ContainerContentsScanTester::testChestContentsListedAsRequiredItems);
        reg.accept("buildcraftunofficial:container_contents_restored_on_build", () -> buildcraft.builders.snapshot.ContainerContentsScanTester::testChestBuiltWithContentsFromSchematic);
        // IGNORE-mode contract: computeRequiredItems(false) drops items_list contributions
        // and build(..., includeContents=false) places the chest with an empty inventory.
        reg.accept("buildcraftunofficial:container_contents_ignore_omits_required", () -> buildcraft.builders.snapshot.ContainerContentsScanTester::testIgnoreModeOmitsContentsFromRequiredItems);
        reg.accept("buildcraftunofficial:container_contents_ignore_builds_empty", () -> buildcraft.builders.snapshot.ContainerContentsScanTester::testIgnoreModeBuildsEmptyChest);
        // Deny by default: an item holder no rule prices (a campfire) is built empty, not with its captured contents.
        reg.accept("buildcraftunofficial:container_contents_unpriced_builds_empty", () -> buildcraft.builders.snapshot.ContainerContentsScanTester::testUnpricedCampfireBuildsEmpty);
        // A BuildCraft machine's rule names the keys its tile really saves: a tank's, an engine's, a distiller's contents are charged.
        reg.accept("buildcraftunofficial:container_contents_bc_machines_priced", () -> buildcraft.builders.snapshot.ContainerContentsScanTester::testBuildCraftMachineContentsArePriced);
        // Blueprint replaceNbt wiring: a charged quarry/laser, scanned and rebuilt through each real build path, starts with no stored energy.
        reg.accept("buildcraftunofficial:blueprint_build_drops_stored_energy", () -> buildcraft.builders.snapshot.BlueprintRebuildEnergyTester::testBuildDropsStoredEnergy);
        reg.accept("buildcraftunofficial:blueprint_build_without_checks_drops_stored_energy", () -> buildcraft.builders.snapshot.BlueprintRebuildEnergyTester::testBuildWithoutChecksDropsStoredEnergy);
        // A machine built from a blueprint starts with no working area of its own: a Filler loses its box, and a Builder its path
        // and the index into it, and works out its own box from its blueprint and its own position.
        reg.accept("buildcraftunofficial:machine_schematic_builds_filler_without_its_box", () -> buildcraft.builders.snapshot.SchematicMachineAreaTester::machineSchematicBuildsFillerWithoutItsBox);
        reg.accept("buildcraftunofficial:machine_schematic_builds_builder_with_its_own_box_and_no_path", () -> buildcraft.builders.snapshot.SchematicMachineAreaTester::machineSchematicBuildsBuilderWithItsOwnBoxAndNoPath);
        // A Quarry takes its area when a player places it and a blueprint build calls no placement hook, so the build
        // lays it out the way a placement does: the volume box behind it if there is one, else its default area.
        reg.accept("buildcraftunofficial:machine_schematic_builds_quarry_with_its_default_area", () -> buildcraft.builders.snapshot.SchematicMachineAreaTester::machineSchematicBuildsQuarryWithItsDefaultArea);
        reg.accept("buildcraftunofficial:machine_schematic_builds_quarry_onto_a_volume_box", () -> buildcraft.builders.snapshot.SchematicMachineAreaTester::machineSchematicBuildsQuarryOntoAVolumeBox);
        // The build is finished (owner, then the hook) by whoever built it, so the Quarry asks claim mods as its builder
        // before it breaks the markers it takes.
        reg.accept("buildcraftunofficial:machine_schematic_quarry_takes_markers_as_its_builder", () -> buildcraft.builders.snapshot.SchematicMachineAreaTester::machineSchematicQuarryTakesMarkersAsItsBuilder);
        // A Filler, Architect Table or Builder built from a blueprint takes the markers behind it the same way, as its
        // builder; a Builder takes the path markers behind it.
        reg.accept("buildcraftunofficial:machine_schematic_filler_takes_markers_as_its_builder", () -> buildcraft.builders.snapshot.SchematicMachineAreaTester::machineSchematicFillerTakesMarkersAsItsBuilder);
        reg.accept("buildcraftunofficial:machine_schematic_architect_table_takes_markers_as_its_builder", () -> buildcraft.builders.snapshot.SchematicMachineAreaTester::machineSchematicArchitectTableTakesMarkersAsItsBuilder);
        reg.accept("buildcraftunofficial:machine_schematic_builder_takes_path_as_its_builder", () -> buildcraft.builders.snapshot.SchematicMachineAreaTester::machineSchematicBuilderTakesPathAsItsBuilder);
        // Pipe required-item resolution: each captured pipe schematic must resolve its own pipe
        // item (type lives in BE NBT, not the shared holder block) — distinct types stay distinct.
        reg.accept("buildcraftunofficial:pipe_schematic_resolves_per_type_item", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicResolvesPerTypeItem);
        // Pluggables (gates/facades/plugs/lenses) captured on a pipe must be costed too — build()
        // restores them from NBT, so the Builder must charge for them rather than place them free.
        reg.accept("buildcraftunofficial:pipe_schematic_costs_pluggables", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicCostsPluggables);
        // Pluggables must rotate with the blueprint: a plug on NORTH moves to EAST under a 90° CW
        // rotation, otherwise facades stay on captured faces after a rotated build and block flow.
        reg.accept("buildcraftunofficial:pipe_schematic_rotates_pluggable_faces", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicRotatesPluggableFaces);
        // Wire corners must rotate with the blueprint too: wires are stored by corner in the tile
        // NBT and are not recomputed on placement, so the corners are remapped like the faces are.
        reg.accept("buildcraftunofficial:pipe_schematic_rotates_wire_corners", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicRotatesWireCorners);
        // A directional pipe's face (iron, wood, emerald, emzuli, daizuli) and a stripes pipe's working face are stored
        // as compass names, so they turn with the blueprint too.
        reg.accept("buildcraftunofficial:pipe_schematic_rotates_pipe_direction", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicRotatesPipeDirection);
        // A diamond pipe's filter rows are indexed by face, so each row moves to the rotated face.
        reg.accept("buildcraftunofficial:pipe_schematic_rotates_diamond_filter_rows", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicRotatesDiamondFilterRows);
        // A gate's statements read a face, so their sides (and the pipe-direction actions) turn with the blueprint.
        reg.accept("buildcraftunofficial:pipe_schematic_rotates_gate_statement_sides", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicRotatesGateStatementSides);
        // A facade draws a block state, so a rotated blueprint turns it too (a log's axis) when a facade may show the turned one.
        reg.accept("buildcraftunofficial:pipe_schematic_rotates_facade_state", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicRotatesFacadeState);
        // A machine whose tile saves a direction turns it with the blueprint: an engine's orientation, a flood gate's
        // open sides (the block state only draws them) and a Builder's saved turn.
        reg.accept("buildcraftunofficial:machine_schematic_rotates_engine_orientation", () -> buildcraft.builders.snapshot.SchematicMachineRotationTester::machineSchematicRotatesEngineOrientation);
        reg.accept("buildcraftunofficial:machine_schematic_rotates_flood_gate_sides", () -> buildcraft.builders.snapshot.SchematicMachineRotationTester::machineSchematicRotatesFloodGateSides);
        reg.accept("buildcraftunofficial:machine_schematic_rotates_builder_rotation", () -> buildcraft.builders.snapshot.SchematicMachineRotationTester::machineSchematicRotatesBuilderRotation);
        // A Filler lays its pattern out in world axes, so a rotated blueprint turns the direction parameters it saved.
        reg.accept("buildcraftunofficial:machine_schematic_rotates_filler_pattern", () -> buildcraft.builders.snapshot.SchematicMachineRotationTester::machineSchematicRotatesFillerPattern);
        // A pluggable the blueprint cannot price (unrebuildable, or from a removed add-on) is left off the placed pipe
        // instead of being restored for free; the pipe and its priced pluggables still build.
        reg.accept("buildcraftunofficial:pipe_schematic_leaves_unpriceable_pluggables_off", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::pipeSchematicLeavesUnpriceablePluggablesOff);
        // A waterlogged slab or pipe scans as itself (default / pipe schematic: item + pluggables charged, no water), not as the
        // fluid schematic; a water source still scans as fluid.
        reg.accept("buildcraftunofficial:wet_blocks_scan_as_themselves", () -> buildcraft.builders.snapshot.SchematicBlockPipeTester::wetBlocksScanAsThemselves);

        // Heat Exchanger fluid filtering (heatant on START, coolant on END; output drain-only).
        // The bodies run unchanged on every node, over the version-neutral BCFluidTank surface.
        reg.accept("buildcraftunofficial:heat_exchanger_output_rejects_external_insert", () -> buildcraft.factory.HeatExchangerTester::testOutputTankRejectsExternalInsert);
        reg.accept("buildcraftunofficial:heat_exchanger_output_accepts_internal_insert", () -> buildcraft.factory.HeatExchangerTester::testOutputTankAcceptsInternalInsert);
        reg.accept("buildcraftunofficial:heat_exchanger_internal_flag_resets", () -> buildcraft.factory.HeatExchangerTester::testOutputTankInternalFlagResetsAfterCall);
        reg.accept("buildcraftunofficial:heat_exchanger_atomic_craft_balanced", () -> buildcraft.factory.HeatExchangerTester::testAtomicCraftCommitsBalancedFillAndDrain);
        reg.accept("buildcraftunofficial:heat_exchanger_atomic_craft_rolls_back", () -> buildcraft.factory.HeatExchangerTester::testAtomicCraftRollsBackOnUndersizedFill);
        reg.accept("buildcraftunofficial:heat_exchanger_tank_clears_on_empty_load", () -> buildcraft.factory.HeatExchangerTester::testTankClearsWhenLoadedFromEmptySave);
        reg.accept("buildcraftunofficial:heat_exchanger_slot_caps_at_max_stack_size", () -> buildcraft.factory.HeatExchangerTester::testItemHandlerRespectsConfiguredMaxStackSize);
        reg.accept("buildcraftunofficial:heat_exchanger_chain_over_five_dissolves", () -> buildcraft.factory.HeatExchangerTester::testChainLongerThanFiveDissolves);
        reg.accept("buildcraftunofficial:heat_exchanger_rotate_recomputes_connections", () -> buildcraft.factory.HeatExchangerTester::testRotatedChainRecomputesConnections);

        // Distiller wrench rotation (1.12.2 parity)
        reg.accept("buildcraftunofficial:distiller_wrench_rotates_clockwise", () -> buildcraft.factory.DistillerTester::testWrenchRotatesClockwise);
        reg.accept("buildcraftunofficial:distiller_wrench_passes_through_use_item_on", () -> buildcraft.factory.DistillerTester::testWrenchPassesThroughUseItemOn);

        // Wrench rotation of vanilla blocks (1.12.2 parity — see VanillaRotationHandlers)
        reg.accept("buildcraftunofficial:vanilla_rotation_furnace", () -> buildcraft.lib.block.VanillaRotationTester::testFurnaceCyclesHorizontally);
        reg.accept("buildcraftunofficial:vanilla_rotation_dispenser", () -> buildcraft.lib.block.VanillaRotationTester::testDispenserCyclesAllSix);
        reg.accept("buildcraftunofficial:vanilla_rotation_hopper", () -> buildcraft.lib.block.VanillaRotationTester::testHopperCyclesFiveFaces);
        reg.accept("buildcraftunofficial:vanilla_rotation_piston_extended_refuses", () -> buildcraft.lib.block.VanillaRotationTester::testExtendedPistonRefuses);
        reg.accept("buildcraftunofficial:vanilla_rotation_banner_16", () -> buildcraft.lib.block.VanillaRotationTester::testStandingBannerSpins16);
        reg.accept("buildcraftunofficial:vanilla_rotation_skull_16", () -> buildcraft.lib.block.VanillaRotationTester::testFloorSkullSpins16);
        reg.accept("buildcraftunofficial:vanilla_rotation_trapdoor_half_flip", () -> buildcraft.lib.block.VanillaRotationTester::testTrapDoorHalfFlipOnWrap);
        reg.accept("buildcraftunofficial:vanilla_rotation_door_both_halves_and_hinge", () -> buildcraft.lib.block.VanillaRotationTester::testDoorRotatesBothHalvesAndFlipsHingeOnWrap);
        reg.accept("buildcraftunofficial:vanilla_rotation_wall_torch_attach_check", () -> buildcraft.lib.block.VanillaRotationTester::testWallTorchSkipsUnsupportedFace);
        reg.accept("buildcraftunofficial:vanilla_rotation_trapdoor_freestanding", () -> buildcraft.lib.block.VanillaRotationTester::testTrapDoorRotatesFreestanding);
        reg.accept("buildcraftunofficial:vanilla_rotation_button_twelve_orientations", () -> buildcraft.lib.block.VanillaRotationTester::testButtonCyclesThroughAllTwelveOrientations);
        reg.accept("buildcraftunofficial:vanilla_rotation_button_attach_to_air", () -> buildcraft.lib.block.VanillaRotationTester::testButtonSkipsAttachToAir);
        reg.accept("buildcraftunofficial:vanilla_rotation_double_chest", () -> buildcraft.lib.block.VanillaRotationTester::testDoubleChestRotatesBothHalves);
        reg.accept("buildcraftunofficial:vanilla_rotation_wrench_useon_furnace", () -> buildcraft.lib.block.VanillaRotationTester::testWrenchUseOnRotatesFurnace);
        reg.accept("buildcraftunofficial:vanilla_rotation_wrench_crouch_gate", () -> buildcraft.lib.block.VanillaRotationTester::testWrenchOnItemUseFirstCrouchGate);
        reg.accept("buildcraftunofficial:setup_scans_find_late_registered_blocks", () -> buildcraft.lib.block.LateRegisteredBlockTester::testSetupScansFindBlocksRegisteredByLaterMods);

        // Flood gate wrench toggle (advancement-granting useItemOn path)
        reg.accept("buildcraftunofficial:flood_gate_wrench_toggles_side", () -> buildcraft.factory.FloodGateTester::testWrenchTogglesSide);
        reg.accept("buildcraftunofficial:flood_gate_wrench_on_top_face_falls_through", () -> buildcraft.factory.FloodGateTester::testWrenchOnTopFaceFallsThrough);
        reg.accept("buildcraftunofficial:flood_gate_non_wrench_falls_through", () -> buildcraft.factory.FloodGateTester::testNonWrenchItemFallsThrough);
        reg.accept("buildcraftunofficial:flood_gate_flooding_the_world_advancement", () -> buildcraft.factory.FloodGateTester::testFloodingTheWorldAdvancement);
        reg.accept("buildcraftunofficial:flood_gate_respects_claimed_cells", () -> buildcraft.factory.FloodGateTester::testRefusedCellIsNotFlooded);

        // The wrenches as real tools (issue #34): mining rules, wear, and the zombies that carry or drop one
        reg.accept("buildcraftunofficial:wrench_tool_mining_rules", () -> buildcraft.core.item.WrenchToolTester::miningRules);
        reg.accept("buildcraftunofficial:wrench_wear_follows_wrench_actions", () -> buildcraft.core.item.WrenchToolTester::wearFollowsWrenchActions);
        reg.accept("buildcraftunofficial:wrench_hit_on_a_mob_wears_one_use", () -> buildcraft.core.item.WrenchToolTester::hitOnAMobWearsOneUse);
        reg.accept("buildcraftunofficial:zombies_sometimes_carry_a_wrench", () -> buildcraft.core.item.WrenchToolTester::zombiesSometimesCarryAWrench);
        reg.accept("buildcraftunofficial:zombies_sometimes_drop_a_worn_wrench", () -> buildcraft.core.item.WrenchToolTester::zombiesSometimesDropAWornWrench);

        // Filler building_for_the_future advancement (LOOP-mode completion + setControlMode re-arm)
        reg.accept("buildcraftunofficial:filler_building_for_the_future_advancement", () -> buildcraft.builders.FillerAdvancementTester::testBuildingForTheFutureAdvancement);
        // Survival markers a Filler takes over become a volume box it owns: no wrench removes it, and it goes with the Filler.
        reg.accept("buildcraftunofficial:filler_owns_box_from_survival_markers", () -> buildcraft.builders.FillerOwnedVolumeBoxTester::survivalMarkersBecomeABoxTheFillerOwns);
        reg.accept("buildcraftunofficial:filler_owns_box_from_floating_box", () -> buildcraft.builders.FillerOwnedVolumeBoxTester::floatingBoxBecomesTheFillersOwnedBox);
        reg.accept("buildcraftunofficial:machines_leave_markers_backing_lifted_box", () -> buildcraft.builders.FillerOwnedVolumeBoxTester::machinesLeaveMarkersBackingALiftedBox);
        reg.accept("buildcraftunofficial:filler_lone_marker_gets_no_owned_box", () -> buildcraft.builders.FillerOwnedVolumeBoxTester::aLoneMarkerGivesTheFillerNoOwnedBox);
        reg.accept("buildcraftunofficial:sneak_use_leaves_box_another_player_drags", () -> buildcraft.builders.FillerOwnedVolumeBoxTester::sneakUseLeavesABoxAnotherPlayerDrags);
        reg.accept("buildcraftunofficial:claimed_box_resizes_with_filler", () -> buildcraft.builders.FillerOwnedVolumeBoxTester::claimedBoxResizesWithTheFiller);

        // Paper advancement contract (4 criteria, all required, names matching PaperAdvancement constants)
        reg.accept("buildcraftunofficial:paper_advancement_contract", () -> buildcraft.core.PaperAdvancementTester::testPaperAdvancementContract);

        // Pump infinite-source detection (vanilla regen-rule parity per anchor block)
        reg.accept("buildcraftunofficial:pump_infinite_strip_1x3_centre_vs_edges", () -> buildcraft.factory.PumpInfiniteDetectionTester::testStrip1x3CentreInfiniteEdgesFinite);
        reg.accept("buildcraftunofficial:pump_infinite_isolated_source_finite", () -> buildcraft.factory.PumpInfiniteDetectionTester::testIsolatedSourceFinite);
        reg.accept("buildcraftunofficial:pump_infinite_pond_2x2_all_corners", () -> buildcraft.factory.PumpInfiniteDetectionTester::testPond2x2AllCornersInfinite);
        reg.accept("buildcraftunofficial:pump_infinite_strip_1x5_interior_vs_edges", () -> buildcraft.factory.PumpInfiniteDetectionTester::testStrip1x5InteriorInfiniteEdgesFinite);
        reg.accept("buildcraftunofficial:pump_infinite_no_support_below", () -> buildcraft.factory.PumpInfiniteDetectionTester::testNoSupportBelowIsFinite);
        reg.accept("buildcraftunofficial:pump_infinite_diagonals_dont_count", () -> buildcraft.factory.PumpInfiniteDetectionTester::testDiagonalNeighboursDoNotCount);
        reg.accept("buildcraftunofficial:pump_infinite_water_below_supports", () -> buildcraft.factory.PumpInfiniteDetectionTester::testWaterBelowProvidesSupport);
        reg.accept("buildcraftunofficial:pump_infinite_null_safety", () -> buildcraft.factory.PumpInfiniteDetectionTester::testNullSafetyShortCircuits);
        // A miner's own waterlogged tube is plumbing: it does not count as a water-source neighbour.
        reg.accept("buildcraftunofficial:pump_infinite_tube_neighbour_not_a_source", () -> buildcraft.factory.PumpInfiniteDetectionTester::testWaterloggedTubeNeighbourIsNotASource);

        // Mining Well fluid handling — low-viscosity fluids (water) are passable, not a mine
        // target: the well drills its tube past them to the solids below and stays finished over
        // a flooded bore, instead of breaking re-flowing water forever (the tube extend/retract
        // oscillation). canBreak() now refuses all fluids, matching the Quarry's canMine().
        reg.accept("buildcraftunofficial:mining_well_drills_past_water", () -> buildcraft.factory.tile.TileMiningWellFluidTester::testWellDrillsPastWaterToSolidBelow);
        reg.accept("buildcraftunofficial:mining_well_stays_complete_over_water", () -> buildcraft.factory.tile.TileMiningWellFluidTester::testFinishedWellStaysCompleteOverWater);
        reg.accept("buildcraftunofficial:mining_well_mines_waterlogged_block", () -> buildcraft.factory.tile.TileMiningWellFluidTester::testWellMinesWaterloggedBlock);
        reg.accept("buildcraftunofficial:mining_well_pump_drains_blocking_lava", () -> buildcraft.factory.tile.TileMiningWellPumpTester::testPumpOnWellDrainsBlockingLava);
        // A Pump on a Quarry drains the lava its sweep skipped, and the quarry goes back for the column under it.
        reg.accept("buildcraftunofficial:quarry_pump_drains_skipped_lava", () -> buildcraft.builders.tile.TileQuarryPumpTester::testPumpOnQuarryDrainsSkippedLava);

        // Enchantable Quarry / Mining Well (issue #42): Silk Touch, Fortune and Efficiency from an anvil ride on the
        // machine's components into its pretend pickaxe and its break cost.
        reg.accept("buildcraftunofficial:mining_well_silk_touch_yields_stone", () -> buildcraft.factory.tile.TileMiningWellEnchantTester::testSilkTouchWellYieldsStone);
        reg.accept("buildcraftunofficial:mining_well_efficiency_breaks_on_less_power", () -> buildcraft.factory.tile.TileMiningWellEnchantTester::testEfficiencyWellBreaksOnLessPower);
        reg.accept("buildcraftunofficial:mining_well_option_off_mines_plain_keeps_enchantments", () -> buildcraft.factory.tile.TileMiningWellEnchantTester::testOptionOffMinesPlainAndKeepsEnchantments);
        reg.accept("buildcraftunofficial:quarry_silk_touch_yields_stone", () -> buildcraft.builders.tile.TileQuarryEnchantTester::testSilkTouchQuarryYieldsStone);
        reg.accept("buildcraftunofficial:quarry_efficiency_halves_the_target", () -> buildcraft.builders.tile.TileQuarryEnchantTester::testEfficiencyQuarryHalvesTheTarget);
        reg.accept("buildcraftunofficial:machine_enchantments_anvil_takes_only_mining_enchantments", () -> buildcraft.lib.misc.MachineEnchantmentTester::testAnvilTakesOnlyMiningEnchantments);
        reg.accept("buildcraftunofficial:machine_enchantments_only_mining_enchantments_are_used", () -> buildcraft.lib.misc.MachineEnchantmentTester::testOnlyMiningEnchantmentsAreUsed);
        reg.accept("buildcraftunofficial:machine_enchantments_quarry_keeps_them_when_broken", () -> buildcraft.lib.misc.MachineEnchantmentTester::testPlacedQuarryKeepsEnchantmentsWhenBroken);
        reg.accept("buildcraftunofficial:machine_enchantments_mining_well_keeps_them_when_broken", () -> buildcraft.lib.misc.MachineEnchantmentTester::testPlacedMiningWellKeepsEnchantmentsWhenBroken);
        reg.accept("buildcraftunofficial:machine_enchantments_pick_block_keeps_them", () -> buildcraft.lib.misc.MachineEnchantmentTester::testPickBlockKeepsEnchantments);
        reg.accept("buildcraftunofficial:machine_enchantments_client_copy_sees_efficiency", () -> buildcraft.lib.misc.MachineEnchantmentTester::testClientCopySeesTheEfficiency);

        // The miner tube is waterloggable: drilling a bore through a pond keeps the water inside the tube and
        // retracting (or breaking the well) puts the source back, instead of deleting a column of the pond.
        reg.accept("buildcraftunofficial:mining_well_tube_keeps_water", () -> buildcraft.factory.tile.TileMinerTubeWaterTester::testTubeKeepsWaterInBore);
        reg.accept("buildcraftunofficial:mining_well_retract_restores_water", () -> buildcraft.factory.tile.TileMinerTubeWaterTester::testRetractRestoresWater);
        reg.accept("buildcraftunofficial:pump_probe_ignores_waterlogged_tube", () -> buildcraft.factory.tile.TileMinerTubeWaterTester::testPumpProbeIgnoresWaterloggedTube);
        // ...and so does the flood fill: a waterlogged tube is a water source, but never one of the pump's buckets.
        reg.accept("buildcraftunofficial:pump_never_drains_own_waterlogged_tube", () -> buildcraft.factory.tile.TileMinerTubeWaterTester::testPumpNeverDrainsOwnWaterloggedTube);

        // The tube is laid only through cells it may take: it leaves a claimed block the well was refused, and a
        // waterlogged block standing in a pump's column, where they are.
        reg.accept("buildcraftunofficial:mining_well_tube_leaves_claimed_block", () -> buildcraft.factory.tile.TileMinerTubeClaimTester::testWellTubeLeavesClaimedBlockAlone);
        reg.accept("buildcraftunofficial:pump_tube_leaves_waterlogged_block", () -> buildcraft.factory.tile.TileMinerTubeClaimTester::testPumpTubeLeavesWaterloggedBlockInColumn);
        // ... and a claimed fluid cell: the well drills through water without breaking it, so the tube must ask first.
        reg.accept("buildcraftunofficial:mining_well_tube_leaves_claimed_water", () -> buildcraft.factory.tile.TileMinerTubeClaimTester::testWellTubeLeavesClaimedWaterAlone);
        // ... and a tube is a block placed: it asks for the placement of an air cell too (and of a water cell, besides the
        // break ask), and asks only about the cells that are to receive a tube.
        reg.accept("buildcraftunofficial:mining_well_tube_asks_placement_before_air", () -> buildcraft.factory.tile.TileMinerTubeClaimTester::testWellTubeAsksPlacementBeforeTakingAir);
        reg.accept("buildcraftunofficial:mining_well_tube_leaves_water_where_placement_refused", () -> buildcraft.factory.tile.TileMinerTubeClaimTester::testWellTubeLeavesWaterWherePlacementIsRefused);

        // An idle pump backs its flood-fill rebuilds off, yet still finds fluid reaching its column at the old cadence
        // and wakes on an adjacent block change.
        reg.accept("buildcraftunofficial:pump_idle_rebuilds_back_off", () -> buildcraft.factory.tile.PumpIdleRebuildTester::idleRebuildsBackOffOverARefusedPool);
        reg.accept("buildcraftunofficial:pump_idle_finds_column_pool_promptly", () -> buildcraft.factory.tile.PumpIdleRebuildTester::idlePumpFindsAColumnPoolPromptly);
        reg.accept("buildcraftunofficial:pump_idle_wakes_on_adjacent_change", () -> buildcraft.factory.tile.PumpIdleRebuildTester::idlePumpWakesWhenAnAdjacentBlockChanges);

        // A redstone signal beside a Pump, Mining Well or Quarry pauses it in place (no work, no power spent, progress kept) and
        // taking it away resumes it: whether the signal arrives after the machine has ticked, or was already there when it was placed.
        reg.accept("buildcraftunofficial:mining_well_redstone_pauses_and_resumes", () -> buildcraft.factory.tile.MinerRedstonePauseTester::wellPausesWhenSignalArrivesAndResumes);
        reg.accept("buildcraftunofficial:mining_well_placed_beside_redstone_starts_paused", () -> buildcraft.factory.tile.MinerRedstonePauseTester::wellPlacedBesideSignalStartsPaused);
        reg.accept("buildcraftunofficial:pump_redstone_pauses_and_resumes", () -> buildcraft.factory.tile.MinerRedstonePauseTester::pumpPausesWhenSignalArrivesAndResumes);
        reg.accept("buildcraftunofficial:pump_placed_beside_redstone_starts_paused", () -> buildcraft.factory.tile.MinerRedstonePauseTester::pumpPlacedBesideSignalStartsPaused);
        reg.accept("buildcraftunofficial:quarry_redstone_pauses_and_resumes", () -> buildcraft.builders.tile.TileQuarryRedstonePauseTester::quarryPausesWhenSignalArrivesAndResumes);
        reg.accept("buildcraftunofficial:quarry_placed_beside_redstone_starts_paused", () -> buildcraft.builders.tile.TileQuarryRedstonePauseTester::quarryPlacedBesideSignalStartsPaused);
        reg.accept("buildcraftunofficial:quarry_paused_keeps_its_rig", () -> buildcraft.builders.tile.TileQuarryRedstonePauseTester::pausedQuarryKeepsItsRig);

        // The pump never loads a chunk: not its flood fill, not a drain within block-update reach of a chunk border (straight or
        // across a corner), not one whose neighbouring chunk unloaded after the cell was queued; an idle pump finds fluid once
        // it loads. The robot pump leaves such a source alone too
        reg.accept("buildcraftunofficial:pump_fill_skips_unloaded_chunk", () -> buildcraft.factory.tile.PumpUnloadedChunkTester::fillStopsAtAnUnloadedChunkWithoutLoadingIt);
        reg.accept("buildcraftunofficial:pump_idle_finds_fluid_when_chunk_loads", () -> buildcraft.factory.tile.PumpUnloadedChunkTester::idlePumpFindsFluidOnceTheChunkBesideItLoads);
        reg.accept("buildcraftunofficial:pump_drain_reach_spares_unloaded_chunk", () -> buildcraft.factory.tile.PumpUnloadedChunkTester::drainThreeBlocksFromAnAbsentChunkNeverReadsIntoIt);
        reg.accept("buildcraftunofficial:pump_drain_reach_spares_diagonal_chunk", () -> buildcraft.factory.tile.PumpUnloadedChunkTester::drainBesideACornerNeverReadsIntoTheDiagonalChunk);
        reg.accept("buildcraftunofficial:pump_drain_rechecks_reach_when_chunk_unloads", () -> buildcraft.factory.tile.PumpUnloadedChunkTester::drainRechecksTheChunksBesideItWhenOneUnloads);

        // Pump spring-aware probe — drilling past water to a submerged oil spring
        reg.accept("buildcraftunofficial:pump_probe_oil_beneath_water", () -> buildcraft.factory.PumpSpringProbeTester::testOilBeneathWaterIsFound);
        reg.accept("buildcraftunofficial:pump_probe_dry_spring_under_water", () -> buildcraft.factory.PumpSpringProbeTester::testDrySpringUnderWaterReportsNoOil);
        reg.accept("buildcraftunofficial:pump_probe_plain_water_unaffected", () -> buildcraft.factory.PumpSpringProbeTester::testPlainWaterColumnUnaffected);
        reg.accept("buildcraftunofficial:pump_probe_solid_obstruction", () -> buildcraft.factory.PumpSpringProbeTester::testSolidObstructionStopsProbe);

        // Pump claim protection: pumps ask protection mods before draining, and remember cells that refused
        reg.accept("buildcraftunofficial:pump_protection_refused_cell_not_drained_or_retried", () -> buildcraft.factory.PumpProtectionTester::refusedCellIsNotDrainedOrRetried);
        reg.accept("buildcraftunofficial:pump_protection_unprotected_sources_drained", () -> buildcraft.factory.PumpProtectionTester::unprotectedSourcesAreStillDrained);
        reg.accept("buildcraftunofficial:pump_protection_asks_only_about_chosen_cell", () -> buildcraft.factory.PumpProtectionTester::asksOnlyAboutTheCellItIsWorkingOn);
        reg.accept("buildcraftunofficial:pump_refused_pickup_not_retried", () -> buildcraft.factory.PumpProtectionTester::refusedPickupIsNotRetried);
        reg.accept("buildcraftunofficial:pump_protection_abandoned_permit_not_reused", () -> buildcraft.factory.PumpProtectionTester::abandonedPermitIsNotReused);
        reg.accept("buildcraftunofficial:pump_protection_permit_rechecked_before_drain", () -> buildcraft.factory.PumpProtectionTester::permitIsRecheckedBeforeTheDrain);
        reg.accept("buildcraftunofficial:pump_protection_drain_refusal_spends_the_power", () -> buildcraft.factory.PumpProtectionTester::drainTimeRefusalSpendsTheBucketsPower);
        reg.accept("buildcraftunofficial:pump_abandoned_bucket_spends_the_power", () -> buildcraft.factory.PumpProtectionTester::abandonedBucketSpendsItsPower);
        reg.accept("buildcraftunofficial:refusal_memory_level_overloads_never_load_chunks", () -> buildcraft.lib.misc.RefusalMemoryLevelTester::levelOverloadsNeverLoadAChunk);
        reg.accept("buildcraftunofficial:refusal_memory_level_overloads_work_on_loaded_cells", () -> buildcraft.lib.misc.RefusalMemoryLevelTester::levelOverloadsStillWorkOnLoadedCells);

        // Distiller tank gating (1.12.2 setFilter / setCanDrain / setCanFill parity)
        reg.accept("buildcraftunofficial:distiller_input_rejects_non_distillable", () -> buildcraft.factory.DistillerTester::testInputTankRejectsNonDistillableInsert);
        reg.accept("buildcraftunofficial:distiller_input_blocks_external_extract", () -> buildcraft.factory.DistillerTester::testInputTankBlocksExternalExtract);
        reg.accept("buildcraftunofficial:distiller_output_rejects_external_insert", () -> buildcraft.factory.DistillerTester::testOutputTanksRejectExternalInsertButAcceptInternal);
        reg.accept("buildcraftunofficial:distiller_output_reports_capacity_at_rest", () -> buildcraft.factory.DistillerTester::testOutputTankReportsCapacityAtRest);
        reg.accept("buildcraftunofficial:distiller_heating_and_distilling_advancement", () -> buildcraft.factory.DistillerTester::testHeatingAndDistillingAdvancement);

        // Advancements (fine_riches + sticky_dipping JSON shape, oil_fluids tag content, predicate sanity)
        reg.accept("buildcraftunofficial:advancement_fine_riches_loaded", () -> buildcraft.energy.AdvancementTester::testFineRichesAdvancementLoaded);
        reg.accept("buildcraftunofficial:advancement_sticky_dipping_loaded", () -> buildcraft.energy.AdvancementTester::testStickyDippingAdvancementLoaded);
        reg.accept("buildcraftunofficial:advancement_lava_power_loaded", () -> buildcraft.energy.AdvancementTester::testLavaPowerAdvancementLoaded);
        reg.accept("buildcraftunofficial:advancement_precision_crafting_loaded", () -> buildcraft.energy.AdvancementTester::testPrecisionCraftingAdvancementLoaded);
        reg.accept("buildcraftunofficial:advancement_oil_fluids_tag_contents", () -> buildcraft.energy.AdvancementTester::testOilFluidsTagContainsAllOilSourceBlocks);
        reg.accept("buildcraftunofficial:advancement_oil_fluids_tag_exclusivity", () -> buildcraft.energy.AdvancementTester::testOilFluidsTagExcludesNonOilFluids);
        reg.accept("buildcraftunofficial:advancement_fine_riches_predicate_negative", () -> buildcraft.energy.AdvancementTester::testWouldGenerateOilReturnsFalseInTestEnvironment);
        reg.accept("buildcraftunofficial:advancement_fine_riches_biome_tier_gate", () -> buildcraft.energy.AdvancementTester::testFineRichesBiomeTierGate);

        // Electronic Library
        reg.accept("buildcraftunofficial:library_slot_filtering", () -> buildcraft.builders.ElectronicLibraryTester::testSlotFiltering);
        reg.accept("buildcraftunofficial:library_download_cycle", () -> buildcraft.builders.ElectronicLibraryTester::testDownloadCycle);
        reg.accept("buildcraftunofficial:library_upload_progress", () -> buildcraft.builders.ElectronicLibraryTester::testUploadProgressIncrements);
        reg.accept("buildcraftunofficial:library_download_idle", () -> buildcraft.builders.ElectronicLibraryTester::testDownloadIdleWhenEmpty);
        reg.accept("buildcraftunofficial:library_client_messages_checked", () -> buildcraft.builders.ElectronicLibraryTester::testClientMessagesAreChecked);
        reg.accept("buildcraftunofficial:library_uploads_answer_only_their_request", () -> buildcraft.builders.ElectronicLibraryTester::testUploadsAnswerOnlyTheirRequest);
        reg.accept("buildcraftunofficial:library_withdrawn_request_releases_buffers", () -> buildcraft.builders.ElectronicLibraryTester::testWithdrawnRequestReleasesBuffers);
        reg.accept("buildcraftunofficial:library_bad_stream_aborts_only_its_watcher", () -> buildcraft.builders.ElectronicLibraryTester::testBadStreamAbortsOnlyItsWatcher);
        reg.accept("buildcraftunofficial:library_wedged_stream_does_not_eat_next_upload", () -> buildcraft.builders.ElectronicLibraryTester::testWedgedWithdrawnStreamDoesNotEatTheNextUpload);
        reg.accept("buildcraftunofficial:library_stale_tail_does_not_spoil_next_request", () -> buildcraft.builders.ElectronicLibraryTester::testStaleTailDoesNotSpoilTheNextRequest);

        // Block drops — every BuildCraft block should drop itself + its real inventory
        // when broken with the correct tool, drop only its inventory when broken by
        // hand, and never drop PHANTOM (template/filter) slot contents.
        reg.accept("buildcraftunofficial:drops_decorated_pickaxe", () -> BlockDropsTester::testDecoratedPickaxeDropsSelf);
        reg.accept("buildcraftunofficial:drops_decorated_hand", () -> BlockDropsTester::testDecoratedHandBreakDropsNothing);
        reg.accept("buildcraftunofficial:drops_chute_pickaxe", () -> BlockDropsTester::testChutePickaxeDropsContentsAndSelf);
        reg.accept("buildcraftunofficial:drops_chute_hand", () -> BlockDropsTester::testChuteHandBreakDropsContentsOnly);
        reg.accept("buildcraftunofficial:drops_autoworkbench_skips_phantom", () -> BlockDropsTester::testAutoWorkbenchSkipsPhantomSlots);
        reg.accept("buildcraftunofficial:drops_tank_pickaxe", () -> BlockDropsTester::testTankPickaxeDropsFluidShardAndSelf);
        reg.accept("buildcraftunofficial:drops_tank_hand", () -> BlockDropsTester::testTankHandBreakDropsFluidShardOnly);
        reg.accept("buildcraftunofficial:drops_stirling_hand", () -> BlockDropsTester::testStirlingEngineHandBreakDropsFuel);
        reg.accept("buildcraftunofficial:drops_stirling_pickaxe", () -> BlockDropsTester::testStirlingEnginePickaxeDropsFuelAndSelf);
        reg.accept("buildcraftunofficial:drops_filtered_buffer_skips_filter", () -> BlockDropsTester::testFilteredBufferSkipsFilterSlots);
        reg.accept("buildcraftunofficial:drops_marker_hand", () -> BlockDropsTester::testMarkerHandBreakDropsSelf);
        // Non-player removal (explosion / piston / /setblock ... destroy) spills machine contents — regression guard
        // for the shared removal hook (AbstractBCSyncedBlockEntity) and the tiles' dropContentsOnRemoval.
        reg.accept("buildcraftunofficial:drops_chute_nonplayer", () -> BlockDropsTester::testChuteNonPlayerRemovalDropsContents);
        reg.accept("buildcraftunofficial:drops_pump_nonplayer", () -> BlockDropsTester::testPumpNonPlayerRemovalDropsFluid);
        reg.accept("buildcraftunofficial:drops_floodgate_nonplayer", () -> BlockDropsTester::testFloodGateNonPlayerRemovalDropsFluid);
        reg.accept("buildcraftunofficial:drops_architect_nonplayer", () -> BlockDropsTester::testArchitectNonPlayerRemovalDropsContents);
        reg.accept("buildcraftunofficial:drops_tank_nonplayer", () -> BlockDropsTester::testTankNonPlayerRemovalDropsFluid);
        // The distiller's bucket / bottle slots drop with the machine, on a player break and a non-player removal.
        reg.accept("buildcraftunofficial:drops_distiller_hand", () -> BlockDropsTester::testDistillerHandBreakDropsContainerSlots);
        reg.accept("buildcraftunofficial:drops_distiller_nonplayer", () -> BlockDropsTester::testDistillerNonPlayerRemovalDropsContainerSlots);
        // A player break of the Tank, Flood Gate, Distiller and Heat Exchanger reaches the same removal hook (no
        // block-side drop of their own): each machine's contents arrive exactly once.
        reg.accept("buildcraftunofficial:drops_fluid_machines_once", () -> BlockDropsTester::testFluidMachinesPlayerBreakDropsContentsOnce);
        reg.accept("buildcraftunofficial:drops_heat_exchanger_dissolve_spills_tanks", () -> BlockDropsTester::testHeatExchangerDissolveSpillsSectionTanks);
        // A replace-mode /setblock (and /fill, /clone, structure placement) wipes the old tile instead of spilling
        // it (Clearable on 1.21.1, the skip-side-effects flag on the newer nodes); destroy mode keeps spilling.
        reg.accept("buildcraftunofficial:setblock_replace_spills_nothing", () -> CommandReplaceTester::testSetblockReplaceSpillsNothing);
        reg.accept("buildcraftunofficial:setblock_destroy_still_spills", () -> CommandReplaceTester::testSetblockDestroyStillSpills);
        reg.accept("buildcraftunofficial:clearable_wipes_what_removal_spills", () -> CommandReplaceTester::testClearableWipesWhatRemovalSpills);
        reg.accept("buildcraftunofficial:clone_move_neither_spills_nor_duplicates", () -> CommandReplaceTester::testCloneMoveNeitherSpillsNorDuplicates);

        // Stripes pipe direction NBT sync — covered by JUnit unit tests rather than game tests
        // (the regression is in PipeBehaviour.readFromNbt's no-op default; PipeBehaviourStripesSyncTester
        // exercises writeToNbt/readFromNbt round-trip directly with a null IPipe).

        // Pipe-specific drops — pluggable / wire click-break, pipe + cargo full break,
        // hand-break with cargo retention but no pipe item.
        reg.accept("buildcraftunofficial:pipe_pluggable_break", () -> buildcraft.transport.PipeDropsTester::testPluggableBreakDropsItemAndKeepsPipe);
        reg.accept("buildcraftunofficial:pipe_wire_break", () -> buildcraft.transport.PipeDropsTester::testWireBreakDropsItemAndKeepsPipe);
        reg.accept("buildcraftunofficial:pipe_pickaxe_break_drops_everything", () -> buildcraft.transport.PipeDropsTester::testPipePickaxeBreakDropsEverything);
        reg.accept("buildcraftunofficial:pipe_hand_break_drops_everything", () -> buildcraft.transport.PipeDropsTester::testPipeHandBreakDropsEverything);
        reg.accept("buildcraftunofficial:pipe_fluid_break_drops_shards", () -> buildcraft.transport.PipeDropsTester::testFluidPipeBreakDropsFluidShards);
        reg.accept("buildcraftunofficial:pipe_facade_explosion_resistance", () -> buildcraft.transport.PipeExplosionResistanceTester::testFacadeArmoursTheSideItCovers);
        reg.accept("buildcraftunofficial:pipe_sound_follows_material", () -> buildcraft.transport.PipeSoundTester::testPlacedPipeSoundsLikeItsMaterial);
        // Non-player removal (piston / mod setBlock) spills the in-transit cargo only — the
        // pipe / pluggables / wires are lost. Regression guard for the dropPipeCargo catch-all.
        reg.accept("buildcraftunofficial:pipe_nonplayer_break_drops_cargo", () -> buildcraft.transport.PipeDropsTester::testNonPlayerBreakDropsCargoOnly);
        reg.accept("buildcraftunofficial:pipe_nonplayer_fluid_break_drops_cargo", () -> buildcraft.transport.PipeDropsTester::testNonPlayerFluidBreakDropsCargoOnly);
        // Loot-table drop path (destroyBlock(true) = wither / /…destroy) returns the pipe hardware
        // (pipe item + colour + pluggables + wires), and a survival break still drops the pipe exactly
        // once — the dropsHandled guard keeps the loot path from double-dropping over the code path.
        reg.accept("buildcraftunofficial:pipe_command_break_drops_pipe", () -> buildcraft.transport.PipeDropsTester::testCommandBreakDropsPipeViaLoot);
        reg.accept("buildcraftunofficial:pipe_player_break_no_double_drop", () -> buildcraft.transport.PipeDropsTester::testPlayerBreakNoDoubleDrop);
        // Emzuli / Emerald (Diamond-Wood) pipe GUI edits (filters, slot colours, filter mode) must mark the
        // chunk dirty: the filter handlers were built with no change callback, so an edit was never saved
        // on its own (a ticking pipe's per-tick dirtying merely masked it).
        reg.accept("buildcraftunofficial:pipe_emzuli_filter_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::emzuliFilterEditMarksChunkDirty);
        reg.accept("buildcraftunofficial:pipe_emzuli_colour_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::emzuliColourEditMarksChunkDirty);
        reg.accept("buildcraftunofficial:pipe_woodiamond_filter_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::woodDiamondFilterEditMarksChunkDirty);
        reg.accept("buildcraftunofficial:pipe_woodiamond_mode_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::woodDiamondModeEditMarksChunkDirty);
        reg.accept("buildcraftunofficial:pipe_diamond_item_filter_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::diamondItemFilterEditMarksChunkDirty);
        reg.accept("buildcraftunofficial:pipe_diamond_fluid_filter_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::diamondFluidFilterEditMarksChunkDirty);
        reg.accept("buildcraftunofficial:pipe_ghost_drop_keeps_stack_components", () -> buildcraft.transport.PipeFilterPersistenceTester::ghostDropKeepsTheStacksComponents);
        // The same for the wrench and gate-action edits of the Daizuli, Lapis, Limiter (iron/diamond power) and
        // Stripes pipes, and the facing the Wood/Iron/Daizuli pipes share: none of them dirtied the chunk.
        reg.accept("buildcraftunofficial:pipe_daizuli_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::daizuliEditsMarkChunkDirty);
        reg.accept("buildcraftunofficial:pipe_lapis_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::lapisEditsMarkChunkDirty);
        reg.accept("buildcraftunofficial:pipe_limiter_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::limiterEditsMarkChunkDirty);
        reg.accept("buildcraftunofficial:pipe_stripes_direction_edit_persists", () -> buildcraft.transport.PipeFilterPersistenceTester::stripesDirectionEditMarksChunkDirty);
        // Force insertion (robot stations / obsidian / stripes pipes) must give items a real entry leg
        // and deliver them end-to-end — the zero-length leg was the server-side half of the
        // robot-cargo-invisible-in-pipes bug (see PipeFlowForceInsertTester javadoc).
        reg.accept("buildcraftunofficial:pipe_force_insert_entry_leg", () -> buildcraft.transport.pipe.flow.PipeFlowForceInsertTester::forceInsertEntryLegAndDelivery);
        // Waterlogging — pipes are floodable (partial collision + dynamicShape ⇒ blocksMotion()==false),
        // so without SimpleWaterloggedBlock flowing water would delete them with no drop. Guards: the
        // coexist (placeLiquid) branch waterlogs rather than destroys, and a real water source floods.
        reg.accept("buildcraftunofficial:pipe_waterloggable", () -> buildcraft.transport.PipeWaterloggingTester::testPipeWaterloggable);
        reg.accept("buildcraftunofficial:pipe_survives_flowing_water", () -> buildcraft.transport.PipeWaterloggingTester::testPipeSurvivesFlowingWater);
        // Water must never wash away ANY BuildCraft block: a registry sweep flags every non-solid,
        // non-waterloggable state, and walled-basin tests prove markers / a facaded pipe waterlog
        // between two real sources, lava is held back, and placing into water keeps the water.
        reg.accept("buildcraftunofficial:bc_blocks_not_washed_away_by_water", () -> buildcraft.lib.block.BlockWaterloggingTester::testNoBlockWashedAwayByWater);
        reg.accept("buildcraftunofficial:marker_waterlogs_between_sources", () -> buildcraft.lib.block.BlockWaterloggingTester::testMarkerWaterlogsBetweenSources);
        reg.accept("buildcraftunofficial:facaded_pipe_waterlogs_between_sources", () -> buildcraft.lib.block.BlockWaterloggingTester::testFacadedPipeWaterlogsBetweenSources);
        reg.accept("buildcraftunofficial:waterloggable_marker_holds_back_lava", () -> buildcraft.lib.block.BlockWaterloggingTester::testMarkerHoldsBackLava);
        reg.accept("buildcraftunofficial:waterloggable_placement_keeps_water", () -> buildcraft.lib.block.BlockWaterloggingTester::testPlacementIntoWaterSourceWaterlogs);
        // Heavy oil sinks through plain water by deleting it; a waterlogged block must not be deleted with it.
        reg.accept("buildcraftunofficial:waterlogged_pipe_survives_dense_oil", () -> buildcraft.lib.block.BlockWaterloggingTester::testWaterloggedPipeSurvivesDenseOil);
        reg.accept("buildcraftunofficial:dense_oil_sinks_through_plain_water", () -> buildcraft.lib.block.BlockWaterloggingTester::testDenseOilStillSinksThroughPlainWater);
        // Pumps and robots drain a waterlogged block like a bucket (un-waterlog it), never delete it; kelp is not drainable.
        reg.accept("buildcraftunofficial:drain_keeps_waterlogged_blocks", () -> buildcraft.lib.block.BlockWaterloggingTester::testDrainBlockKeepsWaterloggedBlocks);
        // ... and refuses a waterlogged block whose survival depends on its water (vanilla's pickup would destroy it).
        reg.accept("buildcraftunofficial:drain_refuses_block_drying_would_kill", () -> buildcraft.lib.block.BlockWaterloggingTester::testDrainBlockRefusesBlockDryingWouldKill);
        reg.accept("buildcraftunofficial:pump_keeps_waterlogged_marker", () -> buildcraft.lib.block.BlockWaterloggingTester::testPumpKeepsWaterloggedMarker);

        // Machine ↔ pipe connectivity — item pipes must see machine inventories exposed as
        // Capabilities.Item.BLOCK (Auto Workbench, laser tables, Electronic Library).
        reg.accept("buildcraftunofficial:autoworkbench_wood_pipe_extracts", () -> buildcraft.factory.MachinePipeConnectivityTester::testWoodPipeExtractsFromAutoWorkbench);
        reg.accept("buildcraftunofficial:assemblytable_wood_pipe_skips_resources", () -> buildcraft.factory.MachinePipeConnectivityTester::testWoodPipeSkipsAssemblyTableResources);

        // Laser collision/outline hugs its model (base plate + emitter tower) rather than a full
        // cube, so closely-packed lasers stay clickable-between (issue #22). Pins per-facing orientation.
        reg.accept("buildcraftunofficial:laser_collision_matches_model", () -> buildcraft.silicon.LaserShapeTester::testCollisionShapeMatchesModel);

        // Laser Targeting Behavior config (issue #22): BOX scan reaches sideways/own-level and
        // through-wall tables the LOS_CONE deliberately misses; the cone still finds clear front targets.
        reg.accept("buildcraftunofficial:laser_box_reaches_where_cone_cannot", () -> buildcraft.silicon.tile.LaserTargetingTester::testBoxReachesWhereConeCannot);
        reg.accept("buildcraftunofficial:laser_cone_finds_clear_front_target", () -> buildcraft.silicon.tile.LaserTargetingTester::testConeFindsClearFrontTarget);

        // Gate modifier recipes must match the input gate by data-component variant, not just the
        // PLUG_GATE Item — see GateRecipeVariantTester for the regression context.
        reg.accept("buildcraftunofficial:gate_modifier_recipe_accepts_correct_variant", () -> buildcraft.silicon.GateRecipeVariantTester::testGoldLapisRecipeAcceptsGoldPlainGate);
        reg.accept("buildcraftunofficial:gate_modifier_recipe_rejects_wrong_material", () -> buildcraft.silicon.GateRecipeVariantTester::testGoldLapisRecipeRejectsIronPlainGate);
        reg.accept("buildcraftunofficial:gate_modifier_recipe_rejects_already_modified", () -> buildcraft.silicon.GateRecipeVariantTester::testGoldLapisRecipeRejectsAlreadyModifiedGate);
        reg.accept("buildcraftunofficial:gate_modifier_recipe_rejects_wrong_logic", () -> buildcraft.silicon.GateRecipeVariantTester::testOrLogicRecipeRejectsAndLogicGate);
        // SlotDisplay recipe-display API is 1.21.5+; the 1.21.1 display channel is
        // Ingredient.getItems() — see the per-test gate in GateRecipeVariantTester.
        reg.accept("buildcraftunofficial:gate_modifier_recipe_display_preserves_variant", () -> buildcraft.silicon.GateRecipeVariantTester::testGoldLapisRecipeDisplayPreservesGoldVariant);
        reg.accept("buildcraftunofficial:basic_gate_recipe_emitted_by_collector", () -> buildcraft.silicon.GateRecipeVariantTester::testBasicGateRecipeExistsAndCollectorEmitsIt);
        // JEI U/R lookup simulation — walks the collected entries with the same subtype key
        // (GateVariant.getVariantName) the JEI subtype interpreter uses. If U on a Basic Gate
        // or R on a higher-level gate shows nothing in-game, one of these two will fail.
        reg.accept("buildcraftunofficial:basic_gate_appears_as_input_in_modifier_recipes", () -> buildcraft.silicon.GateRecipeVariantTester::testBasicGateAppearsAsInputInModifierRecipes);
        reg.accept("buildcraftunofficial:higher_level_gate_appears_as_output_in_modifier_recipes", () -> buildcraft.silicon.GateRecipeVariantTester::testHigherLevelGateAppearsAsOutputInModifierRecipes);
        // Guide-book recipe rendering — pins that modifier-upgrade recipes render the gate
        // input with the correct variant (was rendering as default CLAY_BRICK "Basic Gate"
        // because `Ingredient.items()` drops data-component patches) and that CLAY_BRICK
        // Basic Gate has no assembly usages.
        // Not on Fabric: loads client classes, which Fabric's dedicated game-test server refuses to load; the Fabric
        // client game test (BCFabricClientGameTest) runs it instead. Not on Forge either: its dedicated server refuses client
        // classes too, and there is no Forge client game test yet (docs/forge-port.md, F5).
        //? if neoforge {
        reg.accept("buildcraftunofficial:guide_modifier_recipe_renders_correct_input_variant", () -> buildcraft.silicon.GateRecipeVariantTester::testGuideBookModifierRecipeRendersCorrectInputVariant);
        //?}
        reg.accept("buildcraftunofficial:basic_clay_brick_gate_has_no_assembly_usages", () -> buildcraft.silicon.GateRecipeVariantTester::testBasicClayBrickGateHasNoAssemblyUsages);
        // Facade recipe redirects are server-authoritative: stackRedirects is published only when an
        // integrated server shares the client JVM, and empty on a dedicated server. Pin both halves —
        // empty map yields no facade for a redirect-only item, populated map yields the facade. See
        // FacadeRedirectTester and the todos.md "Facade redirects are client-only" entry.
        reg.accept("buildcraftunofficial:facade_empty_redirects_produce_no_facade", () -> buildcraft.silicon.FacadeRedirectTester::testEmptyRedirectsProduceNoFacadeForMappedItem);
        reg.accept("buildcraftunofficial:facade_populated_redirects_make_facade", () -> buildcraft.silicon.FacadeRedirectTester::testPopulatedRedirectsMakeFacadeForMappedItem);
        // Bare facade naming: the guide's item-index warm on a multiplayer join names a bare facade,
        // which used to NPE the login handler before facade init (client disconnect). See FacadeNamingTester.
        reg.accept("buildcraftunofficial:facade_bare_name_uses_air_default", () -> buildcraft.silicon.FacadeNamingTester::testBareFacadeNameUsesAirDefault);
        // Pins the Logic Gates guide page's <recipe_cycle match="..."/> selectors: each assembly
        // match picks one variant's AND+OR pair, and each swap direction has its 12 crafting recipes.
        reg.accept("buildcraftunofficial:guide_gate_recipe_cycle_selectors", () -> buildcraft.silicon.GateRecipeVariantTester::testGuideGateRecipeCycleSelectors);

        // Crafting-table gate recipes restored from 1.12.2 — Basic Gate (clay brick), Iron
        // and Nether Brick basic-gate alternatives, Iron modifier upgrades (lapis/quartz),
        // and the AND<->OR shapeless swap for every non-clay-brick (material, modifier).
        reg.accept("buildcraftunofficial:basic_gate_crafting_recipe", () -> buildcraft.silicon.GateCraftingRecipeTester::testBasicGateRecipe);
        reg.accept("buildcraftunofficial:iron_and_basic_crafting_recipe", () -> buildcraft.silicon.GateCraftingRecipeTester::testIronAndBasicCraftRecipe);
        reg.accept("buildcraftunofficial:nether_brick_and_basic_crafting_recipe", () -> buildcraft.silicon.GateCraftingRecipeTester::testNetherBrickAndBasicCraftRecipe);
        reg.accept("buildcraftunofficial:iron_and_lapis_crafting_recipe", () -> buildcraft.silicon.GateCraftingRecipeTester::testIronAndLapisCraftRecipe);
        reg.accept("buildcraftunofficial:iron_and_quartz_crafting_recipe", () -> buildcraft.silicon.GateCraftingRecipeTester::testIronAndQuartzCraftRecipe);
        reg.accept("buildcraftunofficial:gate_swap_iron_and_to_or", () -> buildcraft.silicon.GateCraftingRecipeTester::testIronAndToOrSwap);
        reg.accept("buildcraftunofficial:gate_swap_iron_or_to_and", () -> buildcraft.silicon.GateCraftingRecipeTester::testIronOrToAndSwap);
        reg.accept("buildcraftunofficial:gate_swap_gold_diamond_and_to_or", () -> buildcraft.silicon.GateCraftingRecipeTester::testGoldDiamondAndToOrSwap);
        reg.accept("buildcraftunofficial:gate_swap_clay_brick_excluded", () -> buildcraft.silicon.GateCraftingRecipeTester::testClayBrickSwapNotAvailable);

        // Factory recipe parity — restored Gelled Water -> Water Bucket (1.12.2's water_gel_to_bucket;
        // the only consumer of Gelled Water, silently lost during the modern port then re-added).
        reg.accept("buildcraftunofficial:water_gel_to_bucket_recipe", () -> buildcraft.factory.WaterGelRecipeTester::water_gel_to_bucket_recipe);
        reg.accept("buildcraftunofficial:water_gel_break_speed_and_sounds", () -> buildcraft.factory.WaterGelBlockTester::waterGelBreakSpeedAndSoundsPerStage);

        // Tank / IronTanks compatibility (issue #20) — IronTanks keeps the 8-glass crafting grid;
        // BuildCraft's tank stays reachable via the #buildcraftunofficial:tanks tag in the four
        // machines (Pump checked here), its 8-glass crafting recipe when IronTanks is absent, and an
        // always-available 6-cheap-glass Assembly Table recipe.
        reg.accept("buildcraftunofficial:tank_compat_pump_accepts_buildcraft_tank", () -> buildcraft.factory.TankRecipeCompatTester::testPumpAcceptsBuildcraftTank);
        reg.accept("buildcraftunofficial:tank_compat_craftable_without_irontanks", () -> buildcraft.factory.TankRecipeCompatTester::testTankCraftableWithoutIronTanks);
        reg.accept("buildcraftunofficial:tank_compat_assembly_six_glass", () -> buildcraft.factory.TankRecipeCompatTester::testAssemblyTankRecipe);

        // Conflicting-recipe cycle-output for the Auto Workbench / Advanced Crafting Table (issue #20
        // follow-up). Two test-only recipes (test_cycle_a -> diamond, test_cycle_b -> emerald) both
        // consume a single bedrock, so a one-bedrock grid matches both.
        reg.accept("buildcraftunofficial:cycle_output_find_matching_recipes", () -> buildcraft.lib.CraftingOutputCycleTester::testFindMatchingRecipesConflicts);
        reg.accept("buildcraftunofficial:cycle_output_advanced_crafting_table", () -> buildcraft.lib.CraftingOutputCycleTester::testAdvancedCraftingTableCyclesOutput);

        // Advanced Crafting Table swap features (issue #41): the accept-substitutes toggle crafts the selected
        // recipe from other materials; the cycle also offers other woods/materials and rewrites the blueprint;
        // the Auto Workbench (same engine) offers neither.
        reg.accept("buildcraftunofficial:cycle_output_act_substitutes_toggle", () -> buildcraft.lib.CraftingOutputCycleTester::testSubstitutesToggleCraftsFromOtherMaterial);
        reg.accept("buildcraftunofficial:cycle_output_act_substitutes_rules", () -> buildcraft.lib.CraftingOutputCycleTester::testSubstitutesSelectionRules);
        reg.accept("buildcraftunofficial:cycle_output_act_substitutes_keep_data", () -> buildcraft.lib.CraftingOutputCycleTester::testSubstitutesKeepResultData);
        reg.accept("buildcraftunofficial:cycle_output_act_substitutes_two_items", () -> buildcraft.lib.CraftingOutputCycleTester::testSubstitutesSwapTwoItems);
        reg.accept("buildcraftunofficial:cycle_output_act_variants_rewrite_blueprint", () -> buildcraft.lib.CraftingOutputCycleTester::testVariantsRewriteBlueprint);
        reg.accept("buildcraftunofficial:cycle_output_autoworkbench_no_variants", () -> buildcraft.lib.CraftingOutputCycleTester::testAutoWorkbenchOffersNoVariants);

        // A datapack /reload swaps the recipe manager: the shared crafting engine must drop the recipes it matched
        // against the old one (issue #69).
        reg.accept("buildcraftunofficial:cycle_output_reload_rematches", () -> buildcraft.lib.CraftingOutputCycleTester::testReloadRematchesRecipes);

        reg.accept("buildcraftunofficial:autoworkbench_cobblestone_pipe_connects", () -> buildcraft.factory.MachinePipeConnectivityTester::testCobblestonePipeConnectsToAutoWorkbench);
        reg.accept("buildcraftunofficial:autoworkbench_clay_pipe_inserts", () -> buildcraft.factory.MachinePipeConnectivityTester::testClayPipeInsertsIntoAutoWorkbench);
        reg.accept("buildcraftunofficial:architect_wood_pipe_extracts", () -> buildcraft.factory.MachinePipeConnectivityTester::testWoodPipeExtractsFinishedBlueprintFromArchitect);
        reg.accept("buildcraftunofficial:architect_clay_pipe_inserts", () -> buildcraft.factory.MachinePipeConnectivityTester::testClayPipeInsertsBlankBlueprintIntoArchitect);
        reg.accept("buildcraftunofficial:item_machines_expose_item_capability", () -> buildcraft.factory.MachinePipeConnectivityTester::testItemMachinesExposeItemHandlerCapability);
        reg.accept("buildcraftunofficial:mj_battery_machines_expose_fe_autoconvert", () -> buildcraft.factory.MachinePipeConnectivityTester::testMjBatteryMachinesExposeFeWhenAutoconvertEnabled);
        reg.accept("buildcraftunofficial:mj_battery_machines_hide_fe_mj_only", () -> buildcraft.factory.MachinePipeConnectivityTester::testMjBatteryMachinesHideFeUnderMjOnly);

        // Tank bookkeeping — composite tank capacity-respect and cross-slot spillover
        // (modelled on TileBuilder.tankManager's per-slot delegate; on 1.21.1 one resource-wide
        // call stops at the first slot that moves anything, as the classic Builder did there).
        reg.accept("buildcraftunofficial:tank_single_capacity", () -> buildcraft.lib.fluid.TankManagerTester::testSingleTankCapacityRespect);
        reg.accept("buildcraftunofficial:tank_single_extract_returns_only_held", () -> buildcraft.lib.fluid.TankManagerTester::testSingleTankExtractReturnsOnlyWhatExists);
        reg.accept("buildcraftunofficial:tank_composite_insert_spillover", () -> buildcraft.lib.fluid.TankManagerTester::testCompositeInsertSpillsAcrossSlots);
        reg.accept("buildcraftunofficial:tank_composite_extract_spillover", () -> buildcraft.lib.fluid.TankManagerTester::testCompositeExtractDrainsAcrossSlots);
        reg.accept("buildcraftunofficial:tank_composite_insert_rolls_back", () -> buildcraft.lib.fluid.TankManagerTester::testCompositeInsertRollsBackOnAbort);

        // Wire system signaling — pins out the gatesChanged reset behavior so the
        // "recompute every tick" bodge can't slip back in.
        reg.accept("buildcraftunofficial:wire_steady_state_leaves_flag_false", () -> buildcraft.transport.WireSystemTester::testSteadyStateLeavesGatesChangedFalse);
        reg.accept("buildcraftunofficial:wire_gate_emit_propagates_and_resets", () -> buildcraft.transport.WireSystemTester::testGateEmitPropagatesAndFlagResets);
        reg.accept("buildcraftunofficial:wire_resolve_actions_clearing_marks_dirty", () -> buildcraft.transport.WireSystemTester::testGateResolveActionsClearingMarksGatesChanged);

        // Wire visibility - system state reaches only players whose chunk tracking view holds a chunk of the
        // system, and a delivered wire chunk queues that player for a full resend (none for terrain-only chunks).
        reg.accept("buildcraftunofficial:wire_visible_only_to_players_whose_view_holds_system", () -> buildcraft.transport.WireSystemTester::testWireVisibleOnlyToPlayersWhoseViewHoldsTheSystem);
        reg.accept("buildcraftunofficial:wire_system_spanning_two_chunks_seen_from_either", () -> buildcraft.transport.WireSystemTester::testWireSystemSpanningTwoChunksIsSeenFromEither);
        reg.accept("buildcraftunofficial:wire_chunk_delivery_queues_only_wire_chunks", () -> buildcraft.transport.WireSystemTester::testChunkDeliveryQueuesPlayerOnlyForChunksHoldingWires);
        reg.accept("buildcraftunofficial:wire_chunk_sent_event_queues_player", () -> buildcraft.transport.WireSystemTester::testChunkSentEventQueuesPlayerForWireChunk);
        reg.accept("buildcraftunofficial:wire_chunk_burst_resends_once_then_trails", () -> buildcraft.transport.WireSystemTester::testChunkDeliveryBurstGivesOneImmediateAndOneTrailingResend);
        reg.accept("buildcraftunofficial:wire_recompute_leaves_absent_emitter_chunk_unloaded", () -> buildcraft.transport.WireSystemTester::testRecomputeLeavesAbsentEmitterChunkUnloaded);

        // Wire rebuild identity - a rebuild that reproduces the system it took out puts the old instance back (the
        // client knows a system by its instance's key) and flags nothing; only
        // a system that appeared, went or changed reaches the clients, and a kept system's power flip goes out as a
        // power-only update.
        reg.accept("buildcraftunofficial:wire_rebuild_changing_nothing_leaves_structure_flag", () -> buildcraft.transport.WireSystemTester::testRebuildThatChangesNothingKeepsSystemAndFlags);
        reg.accept("buildcraftunofficial:wire_rebuild_keeps_power_of_kept_system", () -> buildcraft.transport.WireSystemTester::testRebuildKeepsPowerOfKeptSystem);
        reg.accept("buildcraftunofficial:wire_rebuild_reports_power_change_of_kept_system", () -> buildcraft.transport.WireSystemTester::testRebuildReportsPowerChangeOfKeptSystem);

        // Silicon — Gates: redstone-trigger sync. Pins that runtime display state
        // (isOn/triggerOn/actionOn) is recomputed every tick and never resurrected by an
        // inbound NBT data sync — the client desync this guards against.
        reg.accept("buildcraftunofficial:gate_redstone_trigger_tracks_signal", () -> buildcraft.silicon.gate.GateRedstoneSyncTester::testTriggerTracksRedstoneSignal);
        reg.accept("buildcraftunofficial:gate_redstone_nbt_sync_no_clobber", () -> buildcraft.silicon.gate.GateRedstoneSyncTester::testNbtSyncDoesNotClobberLiveState);
        reg.accept("buildcraftunofficial:gate_redstone_client_update_carries_state", () -> buildcraft.silicon.gate.GateRedstoneSyncTester::testClientUpdateCarriesDisplayState);

        // Statement-parameter ItemStack serialization — pins the gate item-filter NBT
        // round-trip (writeToNbt <-> constructor) that the 26.1 port had stubbed out.
        reg.accept("buildcraftunofficial:statement_item_param_round_trip", () -> buildcraft.core.statements.StatementSerializationTester::testItemStackParamRoundTrip);
        reg.accept("buildcraftunofficial:statement_item_param_empty_round_trip", () -> buildcraft.core.statements.StatementSerializationTester::testEmptyItemStackParamRoundTrip);
        // Fluid-level trigger UID rename (buildcraft:fluid. -> buildcraft:fluidlevel.) keeps the old
        // UID as a legacy alias so gates saved in existing worlds still resolve.
        reg.accept("buildcraftunofficial:statement_fluidlevel_alias_resolves", () -> buildcraft.core.statements.StatementSerializationTester::testFluidLevelUidAliasResolves);

        // Blueprint placement (JEI "+" / recipe book) must resolve TAG-based ingredients —
        // a TagSlotDisplay needs SlotDisplayContext.REGISTRIES in the context or it resolves to
        // an empty stream, leaving phantom slots blank for the gears (and most recipes). See
        // CraftingUtilBlueprintTester.
        reg.accept("buildcraftunofficial:blueprint_place_resolves_tag_ingredients", () -> buildcraft.lib.misc.CraftingUtilBlueprintTester::testTagIngredientsResolveIntoBlueprint);

        // Backwards-compat registry aliases (LegacyAliases) — every legacy block/item/BE/fluid ID
        // must resolve to a live current entry, so old worlds and inventories keep their content.
        reg.accept("buildcraftunofficial:legacy_aliases_resolve", () -> buildcraft.lib.registry.LegacyAliasTester::testAliasesResolve);

        // Robotics — Zone Planner slot transfer: a ZONE map location <-> tile layer round trip
        // through serverTick (input read + output write), with the world<->tile-relative offset and
        // ItemMapLocation.setZone/getZone. Needs ItemStack/components, so it is a game test.
        reg.accept("buildcraftunofficial:zone_planner_transfer", () -> buildcraft.robotics.ZonePlannerTransferTester::transferRoundTrip);
        // ...and the per-tick input check parses the map's zone once, not every tick, and not at all while blocked.
        reg.accept("buildcraftunofficial:zone_planner_input_parses_once", () -> buildcraft.robotics.ZonePlannerTransferTester::inputParsesAMapOnceNotEveryTick);

        // Robotics — Zone Planner layer sync: strokes go up as rectangles applied to the server's layer, so
        // concurrent strokes from several viewers are all kept; the painter re-applies unacknowledged strokes
        // over late syncs and is not echoed their own; no stroke reaches past the survey square; malformed
        // messages are ignored (and the painter resynced); unchanged layers are not re-serialised every tick.
        reg.accept("buildcraftunofficial:zone_planner_paint_not_echoed", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::paintIsNotEchoedToItsOriginator);
        reg.accept("buildcraftunofficial:zone_planner_paint_reaches_other_viewers", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::paintStillReachesOtherViewers);
        reg.accept("buildcraftunofficial:zone_planner_paint_concurrent_strokes_kept", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::concurrentStrokesAreBothKept);
        reg.accept("buildcraftunofficial:zone_planner_paint_across_sync_kept", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::strokeAcrossASyncKeepsTheSync);
        reg.accept("buildcraftunofficial:zone_planner_paint_newer_local_stroke_kept", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::newerLocalStrokeSurvivesALateSync);
        reg.accept("buildcraftunofficial:zone_planner_paint_far_chunks_intact", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::farChunksAreUntouchedByStrokes);
        reg.accept("buildcraftunofficial:zone_planner_paint_truncated_rejected", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::truncatedPaintIsRejected);
        reg.accept("buildcraftunofficial:zone_planner_layers_not_reserialised", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::unchangedLayersAreNotReserialisedEveryTick);
        // ...and a viewer that paints continuously cannot flood the others: layer pushes are paced per viewer
        // (strokes landing together go down together), and stroke messages are rate-limited per viewer.
        reg.accept("buildcraftunofficial:zone_planner_paint_pushes_coalesced", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::pushesToOtherViewersAreCoalesced);
        reg.accept("buildcraftunofficial:zone_planner_paint_stream_capped", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::streamedStrokesReachWatchersAtACappedRate);
        reg.accept("buildcraftunofficial:zone_planner_paint_rate_limited", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::strokesPastTheRateLimitAreDropped);
        // ...the allowance is the viewer's at that planner, so closing and reopening the screen does not refill it.
        reg.accept("buildcraftunofficial:zone_planner_paint_allowance_kept_on_reopen", () -> buildcraft.robotics.ZonePlannerPaintSyncTester::strokeAllowanceSurvivesReopeningTheScreen);

        // Robotics — Zone Planner map overlay as the viewport emits it: one quad per painted column on mapped
        // terrain in view (a counting vertex consumer), one per terrain sample at survey zoom, the stroke preview
        // in place of its layer, and nothing out of view or off the mapped terrain.
        // Not on Fabric: loads client classes, which Fabric's dedicated game-test server refuses to load; the Fabric
        // client game test (BCFabricClientGameTest) runs it instead. Not on Forge either: its dedicated server refuses client
        // classes too, and there is no Forge client game test yet (docs/forge-port.md, F5).
        //? if neoforge {
        reg.accept("buildcraftunofficial:zone_planner_overlay_in_view", () -> buildcraft.robotics.ZonePlannerOverlayTester::overlayDrawsOnlyPaintedMappedColumnsInView);
        reg.accept("buildcraftunofficial:zone_planner_overlay_survey_zoom", () -> buildcraft.robotics.ZonePlannerOverlayTester::overlayAtSurveyZoomDrawsOneQuadPerTerrainSample);
        reg.accept("buildcraftunofficial:zone_planner_cull_above_camera", () -> buildcraft.robotics.ZonePlannerOverlayTester::terrainAndOverlayLeaveOutColumnsReachingTheCamera);
        //?}
        // ...and terrain far below the planner, de-magnified into view from beyond the ground span, is still drawn.
        // Not on Fabric: loads client classes, which Fabric's dedicated game-test server refuses to load; the Fabric
        // client game test (BCFabricClientGameTest) runs it instead. Not on Forge either: its dedicated server refuses client
        // classes too, and there is no Forge client game test yet (docs/forge-port.md, F5).
        //? if neoforge {
        reg.accept("buildcraftunofficial:zone_planner_survey_edge_low_terrain", () -> buildcraft.robotics.ZonePlannerOverlayTester::lowTerrainAtTheEdgeOfSurveyZoomIsDrawn);
        //?}
        // ...and the survey-square outline is made of the terrain's own cells.
        // Not on Fabric: loads client classes, which Fabric's dedicated game-test server refuses to load; the Fabric
        // client game test (BCFabricClientGameTest) runs it instead. Not on Forge either: its dedicated server refuses client
        // classes too, and there is no Forge client game test yet (docs/forge-port.md, F5).
        //? if neoforge {
        reg.accept("buildcraftunofficial:zone_planner_survey_outline_on_cells", () -> buildcraft.robotics.ZonePlannerOverlayTester::surveyOutlineIsDrawnOnTerrainCells);
        //?}

        // Robotics — Zone Planner terrain colour cache: refreshed after an age (the client is never told a
        // block changed), invalidated on a chunk reload, and never shared between levels.
        reg.accept("buildcraftunofficial:zone_planner_map_cache_refreshes", () -> buildcraft.robotics.ZonePlannerMapCacheTester::terrainChangesAppearAfterTheRefreshAge);
        reg.accept("buildcraftunofficial:zone_planner_map_cache_invalidates", () -> buildcraft.robotics.ZonePlannerMapCacheTester::invalidatingAChunkRebuildsItAtOnce);
        reg.accept("buildcraftunofficial:zone_planner_map_cache_per_level", () -> buildcraft.robotics.ZonePlannerMapCacheTester::chunksAreNotSharedAcrossLevels);

        // Robotics Ph2 — docking station pluggable: placement auto-registers/removal auto-deregisters
        // in the RobotRegistry, RobotUtils discovery through a real pipe holder, the take/release
        // reservation lifecycle (undock -> release; physical dock/undock movement is Ph3), the MJ-charge
        // handoff gated on actually-docked (not merely reserved), and an item-pipe handoff smoke test.
        reg.accept("buildcraftunofficial:robot_station_placement_registers", () -> buildcraft.robotics.RobotStationPluggableTester::testPlacingRobotStationRegistersInRobotRegistry);
        reg.accept("buildcraftunofficial:robot_station_removal_deregisters", () -> buildcraft.robotics.RobotStationPluggableTester::testRemovingPipeDeregistersStation);
        reg.accept("buildcraftunofficial:robot_station_nonplayer_removal_deregisters", () -> buildcraft.robotics.RobotStationPluggableTester::nonPlayerPipeRemovalDeregistersStation);
        reg.accept("buildcraftunofficial:robot_station_robotutils_discovery", () -> buildcraft.robotics.RobotStationPluggableTester::testRobotUtilsDiscoversStationThroughPipeHolder);
        reg.accept("buildcraftunofficial:robot_station_release_frees_for_reclaim", () -> buildcraft.robotics.RobotStationPluggableTester::testReleaseFreesStationForReclaim);
        reg.accept("buildcraftunofficial:robot_station_render_state_transitions", () -> buildcraft.robotics.RobotStationPluggableTester::testRenderStateTransitionsAvailableReservedLinked);
        reg.accept("buildcraftunofficial:robot_station_docked_charges_losslessly", () -> buildcraft.robotics.RobotStationPluggableTester::testDockedRobotChargesLosslesslyFromMjReceiver);
        reg.accept("buildcraftunofficial:robot_station_reserved_not_docked_no_charge", () -> buildcraft.robotics.RobotStationPluggableTester::testReservedButNotDockedRobotDoesNotCharge);
        reg.accept("buildcraftunofficial:robot_station_item_output_injects", () -> buildcraft.robotics.RobotStationPluggableTester::testItemOutputInjectsIntoPipeNetwork);
        reg.accept("buildcraftunofficial:robot_station_kinesis_charges_docked_robot", () -> buildcraft.robotics.RobotStationPluggableTester::testKinesisPipeChargesDockedRobot);
        // ...and its Forge-Energy twins: an RF kinesis pipe feeds the docked robot at the configured MJ/RF ratio,
        // and every gate on that path (powerMode, disableRfPipe, docked-only) plus the MJ/item controls.
        reg.accept("buildcraftunofficial:robot_station_rf_kinesis_charges_at_ratio", () -> buildcraft.robotics.RobotStationPluggableTester::testRfKinesisPipeChargesDockedRobotAtConfiguredRatio);
        reg.accept("buildcraftunofficial:robot_station_rf_gates", () -> buildcraft.robotics.RobotStationPluggableTester::testRfStationForgeEnergyIsGatedLikeEveryMachine);
        reg.accept("buildcraftunofficial:robot_station_render_state_network_round_trip", () -> buildcraft.robotics.RobotStationPluggableTester::testRenderStateSurvivesNetworkRoundTrip);
        // ...and the one path none of the above touch: a PLAYER placing the pluggable with the item. Every
        // test above installs it programmatically, which is why the item being inert in the hand went
        // unnoticed through an entire green suite.
        reg.accept("buildcraftunofficial:robot_station_placed_by_player_item", () -> buildcraft.robotics.RobotStationPluggableTester::testPlayerPlacesRobotStationByHand);

        // Robotics Ph3 — the live EntityRobot: registry lifecycle (register-on-first-tick with a unique id,
        // world persistence with no despawn path), the full NBT round trip incl. both station records and the
        // corrupt-side-byte guard, the docking snap, the damage/death rules (260 MJ per point, hurt flash,
        // convert-to-items with the station reservation freed, docked/mob/falling-block immunity), the
        // ItemStack identity trap on the synched inventory accessors, and the docked-robot charge hand-off.
        reg.accept("buildcraftunofficial:robot_spawn_registers_with_unique_id", () -> buildcraft.robotics.entity.EntityRobotTester::robotSpawnRegistersWithUniqueId);
        reg.accept("buildcraftunofficial:robot_persists_and_does_not_despawn", () -> buildcraft.robotics.entity.EntityRobotTester::robotPersistsAndDoesNotDespawn);
        reg.accept("buildcraftunofficial:robot_nbt_round_trip", () -> buildcraft.robotics.entity.EntityRobotTester::robotNbtRoundTripPreservesState);
        reg.accept("buildcraftunofficial:robot_nbt_corrupt_station_side_ignored", () -> buildcraft.robotics.entity.EntityRobotTester::robotNbtCorruptStationSideIsIgnored);
        reg.accept("buildcraftunofficial:robot_docking_snaps_to_face_centre", () -> buildcraft.robotics.entity.EntityRobotTester::dockedRobotSnapsToStationFaceCentre);
        reg.accept("buildcraftunofficial:robot_damage_debits_battery_and_hurt_time", () -> buildcraft.robotics.entity.EntityRobotTester::damageDebitsBatteryAndSetsHurtTime);
        reg.accept("buildcraftunofficial:robot_battery_exhausted_converts_to_items", () -> buildcraft.robotics.entity.EntityRobotTester::batteryExhaustedHitConvertsToItems);
        reg.accept("buildcraftunofficial:robot_docked_and_filtered_damage_does_nothing", () -> buildcraft.robotics.entity.EntityRobotTester::dockedAndFilteredDamageDoesNothing);
        reg.accept("buildcraftunofficial:robot_inventory_in_place_mutation_syncs", () -> buildcraft.robotics.entity.EntityRobotTester::inPlaceInventoryMutationPropagatesToSynchedData);
        reg.accept("buildcraftunofficial:robot_charge_readable_and_simulate_inert", () -> buildcraft.robotics.entity.EntityRobotTester::dockedRobotChargeIsReadableAndSimulateIsInert);
        reg.accept("buildcraftunofficial:robot_transactor_insert_conserves_items", () -> buildcraft.robotics.entity.EntityRobotTester::transactorInsertConservesItemsAcrossSimulateAndCommit);
        reg.accept("buildcraftunofficial:robot_shutdown_keeps_current_motion", () -> buildcraft.robotics.entity.EntityRobotTester::shutdownFallKeepsCurrentHorizontalMotion);
        reg.accept("buildcraftunofficial:robot_home_station_loss_shuts_down", () -> buildcraft.robotics.entity.EntityRobotTester::losingTheHomeStationShutsTheRobotDown);
        reg.accept("buildcraftunofficial:robot_loaded_with_missing_home_station_shuts_down", () -> buildcraft.robotics.entity.EntityRobotTester::robotLoadedWithAMissingHomeStationShutsDown);
        reg.accept("buildcraftunofficial:robot_ignores_flowing_water", () -> buildcraft.robotics.entity.EntityRobotTester::robotIsNotPushedByFlowingWater);
        reg.accept("buildcraftunofficial:robot_fetch_item_removed_target_guard", () -> buildcraft.robotics.ai.AIRobotFetchItemTester::fetchItemRemovedTargetIsNotPicked);
        reg.accept("buildcraftunofficial:robot_fetch_item_partial_fit_targets", () -> buildcraft.robotics.ai.AIRobotFetchItemTester::fetchItemPartialFitStillTargets);
        reg.accept("buildcraftunofficial:robot_fetch_item_target_locks", () -> buildcraft.robotics.ai.AIRobotFetchItemTester::fetchItemTargetLocksDedupeAndRelease);
        reg.accept("buildcraftunofficial:robot_fetch_item_lock_dies_with_robot", () -> buildcraft.robotics.ai.AIRobotFetchItemTester::fetchItemLockDiesWithItsRobot);

        // Every removal route must keep flag-3 semantics: support-driven blocks (vines etc.) pop when their
        // support is broken. The first three pin the shared helper (BlockUtil.breakBlockAndGetDrops: the
        // Quarry, Mining Well and Builder, and a robot under minePlayerProtected) and Level.removeBlock; the
        // two lumberjack E2Es drive a real robot's player-style break (ServerPlayerGameMode.destroyBlock).
        reg.accept("buildcraftunofficial:robot_break_pops_directly_attached_vine", () -> buildcraft.robotics.ai.RobotBreakBlockUpdateTester::testBreakPopsDirectlyAttachedVine);
        reg.accept("buildcraftunofficial:robot_break_full_chop_cascades_vine_column", () -> buildcraft.robotics.ai.RobotBreakBlockUpdateTester::testFullChopCascadesVineColumn);
        reg.accept("buildcraftunofficial:robot_break_remove_block_pops_attached_vine", () -> buildcraft.robotics.ai.RobotBreakBlockUpdateTester::testRemoveBlockPopsAttachedVine);
        reg.accept("buildcraftunofficial:robot_break_lumberjack_e2e_drops_vines", () -> buildcraft.robotics.ai.RobotBreakBlockUpdateTester::testLumberjackRobotChopsTreeAndDropsItsVines);
        reg.accept("buildcraftunofficial:robot_break_canopy_tree_vines_fall_with_decay", () -> buildcraft.robotics.ai.RobotBreakBlockUpdateTester::testLumberjackCanopyTreeVinesFallWithLeafDecay);
        reg.accept("buildcraftunofficial:robot_break_resync_diff_catches_cascade", () -> buildcraft.robotics.ai.RobotBreakBlockUpdateTester::testResyncDiffCatchesCascadedVines);
        // A real tree feller (FallingTree, opt-in: -PwithFallingTree) fells the whole tree from the Lumberjack robot's
        // one cut, and its permission probe does not; succeeds at once without the flag, fails when the flag was
        // given and the mod is not loaded.
        reg.accept("buildcraftunofficial:robot_break_fallingtree_fells_whole_tree", () -> buildcraft.robotics.ai.RobotFallingTreeTester::lumberjackRobotFellsTheWholeTreeWithFallingTree);

        // Robotics Ph3 — ItemRobot.useOn: the only survival path a robot enters the world by. Free-station
        // placement end to end (face-centre position, takeAsMain + dock, charge carried over, item consumed),
        // the taken-station refusal, the cancellable RobotEvent.Place, and 7.1.x's blank-robot refusal (with the
        // port's "Not programmed" action-bar message on top).
        reg.accept("buildcraftunofficial:robot_item_places_docked_robot", () -> buildcraft.robotics.item.ItemRobotPlacementTester::robotItemPlacesDockedRobotOnFreeStation);
        reg.accept("buildcraftunofficial:robot_item_rejected_when_station_taken", () -> buildcraft.robotics.item.ItemRobotPlacementTester::robotItemRejectedWhenStationAlreadyTaken);
        reg.accept("buildcraftunofficial:robot_item_place_event_cancellable", () -> buildcraft.robotics.item.ItemRobotPlacementTester::robotItemPlacementIsCancellableViaRobotEventPlace);
        reg.accept("buildcraftunofficial:robot_item_renamed_item_places_named_robot", () -> buildcraft.robotics.item.ItemRobotPlacementTester::renamedRobotItemPlacesANamedRobot);
        reg.accept("buildcraftunofficial:robot_item_blank_robot_refuses_placement", () -> buildcraft.robotics.item.ItemRobotPlacementTester::blankRobotRefusesPlacement);
        reg.accept("buildcraftunofficial:robot_item_client_predicts_no_swing_for_blank", () -> buildcraft.robotics.item.ItemRobotPlacementTester::clientPredictsNoSwingForBlankRobot);

        // Robotics Ph3 — the robot item's CUSTOM_DATA blob: the 7.1.x 'board'/'energy' key names, a bare
        // stack reading as empty-board-at-zero, the two keys being independent, an id-less board compound
        // surviving as "no board", and the charge staying a long past the int ceiling. A game test rather
        // than JUnit because the plain test JVM cannot construct an ItemStack at all.
        reg.accept("buildcraftunofficial:robot_item_component_pins", () -> buildcraft.robotics.item.ItemRobotComponentTester::robotItemComponentPins);

        // Robotics Ph4 — the picker/carrier boards driven against a LIVE EntityRobot whose AIRobotMain tree
        // actually cycles every tick: a registry-completeness sweep (every registered board create()s against
        // a live robot and resolves back to its own handler), the picker autonomously flying to and picking up
        // a dropped item, and the carrier autonomously finding a supply station and loading the chest's
        // contents. The E2Es start the robot UNLINKED to prove the boards need no home station to act.
        reg.accept("buildcraftunofficial:robot_boards_every_registered_self_resolves", () -> buildcraft.robotics.boards.PickerCarrierTester::everyRegisteredBoardSelfResolves);
        reg.accept("buildcraftunofficial:robot_picker_picks_up_dropped_item", () -> buildcraft.robotics.boards.PickerCarrierTester::pickerRobotPicksUpDroppedItem);
        reg.accept("buildcraftunofficial:robot_carrier_loads_from_supply_chest", () -> buildcraft.robotics.boards.PickerCarrierTester::carrierRobotLoadsFromSupplyChest);
        reg.accept("buildcraftunofficial:robot_carrier_loads_past_refused_stack", () -> buildcraft.robotics.boards.PickerCarrierTester::carrierLoadsPastAStackTheGateRefuses);
        reg.accept("buildcraftunofficial:robot_supply_station_needs_wooden_pipe", () -> buildcraft.robotics.boards.PickerCarrierTester::supplyStationNeedsAWoodenPipePointedAtIt);
        reg.accept("buildcraftunofficial:robot_unload_dead_end_station", () -> buildcraft.robotics.boards.PickerCarrierTester::unloadStationDoesNotNeedAnOppositeFaceConnection);
        // The carrier's Ph4 unload-loop pin (robot_carrier_unloads_at_loaded_station) was REMOVED at Ph6 —
        // the D1 reconciliation gave the station the 7.1.x refuse-by-default accept policy, which killed
        // the permissive loop; robot_station_forbid_robot below is its replacement. Remaining here: the
        // AIRobotMain ladder's recharge leg against a live kinesis rig.
        reg.accept("buildcraftunofficial:robot_low_power_recharges_at_powered_station", () -> buildcraft.robotics.boards.PickerCarrierTester::lowPowerRobotRechargesAtPoweredStation);
        reg.accept("buildcraftunofficial:robot_low_power_unloaded_home_recharges_at_powered_station", () -> buildcraft.robotics.boards.PickerCarrierTester::lowPowerRobotWithUnloadedHomeRechargesAtPoweredStation);
        // ...and the same leg when the only power is Forge Energy on an RF kinesis pipe.
        reg.accept("buildcraftunofficial:robot_low_power_recharges_at_rf_station", () -> buildcraft.robotics.boards.PickerCarrierTester::lowPowerRobotRechargesAtRfStation);
        // ...and the dock a robot waiting on a switched-off charger leaves for a live one stays claimed in flight (#268).
        reg.accept("buildcraftunofficial:robot_idle_charger_dock_claimed_during_live_trip", () -> buildcraft.robotics.boards.PickerCarrierTester::robotLeavingIdleChargerKeepsItsDockClaimedUntilDockedOnLiveCharger);

        // Robotics Ph5 — the board-catalog AIs, driven SYNCHRONOUSLY on unadded robots (search is pure block
        // computation; the goto leg's delta movement is applied by hand, as the entity tick would): the block
        // search finding + reserving its target, the composed search-then-fly reaching a solid block, and the
        // eight work boards resolving from the live registry by id.
        reg.accept("buildcraftunofficial:robot_search_block_finds_log", () -> buildcraft.robotics.ai.SearchBlockTester::findsTheNearestMatchingBlock);
        reg.accept("buildcraftunofficial:robot_search_goto_reaches_block", () -> buildcraft.robotics.ai.SearchAndGotoBlockTester::reachesTheFoundBlock);
        // Search and pathfinding against the real level: unloaded chunks are never read (or loaded).
        reg.accept("buildcraftunofficial:robot_search_skips_unloaded_chunks", () -> buildcraft.robotics.path.UnloadedChunkSearchTester::searchNearAnUnloadedChunkDoesNotLoadIt);
        reg.accept("buildcraftunofficial:robot_search_skips_queued_chunk", () -> buildcraft.robotics.path.UnloadedChunkSearchTester::searchNearAQueuedChunkDoesNotLoadIt);
        reg.accept("buildcraftunofficial:robot_ground_search_skips_unloaded_columns", () -> buildcraft.robotics.ai.GroundSearchTester::groundSearchSkipsUnloadedColumns);
        reg.accept("buildcraftunofficial:robot_ground_search_skips_queued_chunk", () -> buildcraft.robotics.ai.GroundSearchTester::groundSearchSkipsAQueuedChunk);
        reg.accept("buildcraftunofficial:robot_ground_search_empty_zone_fails", () -> buildcraft.robotics.ai.GroundSearchTester::groundSearchInAnEmptyZoneFails);
        // A random search (planter, stripes) with no candidate gives up after 7.1.x's round budget, so the board sleeps.
        reg.accept("buildcraftunofficial:robot_random_search_without_candidate_fails", () -> buildcraft.robotics.ai.RandomSearchBudgetTester::randomSearchWithNoCandidateFails);
        reg.accept("buildcraftunofficial:robot_planter_with_nothing_to_plant_sleeps", () -> buildcraft.robotics.ai.RandomSearchBudgetTester::planterWithNothingToPlantSleeps);
        reg.accept("buildcraftunofficial:robot_board_registry_sweep", () -> buildcraft.robotics.boards.BoardRegistrySweepTester::everyPh5BoardResolvesAndRoundTrips);
        // The farmer and planter remember what a claim mod refused them (and the planter keeps its seed), then sleep.
        reg.accept("buildcraftunofficial:robot_farmer_does_not_retry_refused_till", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::farmerDoesNotRetryARefusedTill);
        reg.accept("buildcraftunofficial:robot_farmer_moves_on_from_refused_till", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::farmerMovesOnFromARefusedTill);
        reg.accept("buildcraftunofficial:robot_farmer_sleeps_after_repeated_refusals", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::farmerSleepsAfterRepeatedRefusals);
        reg.accept("buildcraftunofficial:robot_farmer_reports_a_refused_till_placement_as_protected", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::farmerReportsARefusedTillPlacementAsProtected);
        reg.accept("buildcraftunofficial:robot_farmer_skips_dirt_it_may_not_break", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::farmerSkipsDirtItMayNotBreak);
        reg.accept("buildcraftunofficial:robot_plant_failure_keeps_seed", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::refusedPlantingKeepsTheSeed);
        reg.accept("buildcraftunofficial:robot_plant_asks_right_click_first", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::plantingAsksTheRightClickEventFirst);
        reg.accept("buildcraftunofficial:robot_planter_does_not_retry_refused_planting", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::planterDoesNotRetryARefusedPlanting);
        reg.accept("buildcraftunofficial:robot_planter_moves_on_from_refused_planting", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::planterMovesOnFromARefusedPlanting);
        reg.accept("buildcraftunofficial:robot_planter_sleeps_after_repeated_refusals", () -> buildcraft.robotics.boards.FarmPlantRefusalTester::planterSleepsAfterRepeatedRefusals);
        // The break boards and the harvester remember a break that simply failed (a block that refuses), then sleep.
        reg.accept("buildcraftunofficial:robot_break_board_does_not_retry_unbreakable_block", () -> buildcraft.robotics.boards.BreakFailureMemoryTester::breakBoardDoesNotRetryABlockItCannotBreak);
        reg.accept("buildcraftunofficial:robot_break_board_moves_on_from_unbreakable_block", () -> buildcraft.robotics.boards.BreakFailureMemoryTester::breakBoardMovesOnFromABlockItCannotBreak);
        reg.accept("buildcraftunofficial:robot_break_board_sleeps_after_repeated_failed_breaks", () -> buildcraft.robotics.boards.BreakFailureMemoryTester::breakBoardSleepsAfterRepeatedFailedBreaks);
        // ...and a break a claim refused (probe allowed, event cancelled) is reported as protected work, not as failure.
        reg.accept("buildcraftunofficial:robot_break_board_reports_a_refused_break_as_protected", () -> buildcraft.robotics.boards.BreakFailureMemoryTester::breakBoardReportsARefusedBreakAsProtected);
        reg.accept("buildcraftunofficial:robot_harvester_does_not_retry_failed_harvest", () -> buildcraft.robotics.boards.BreakFailureMemoryTester::harvesterDoesNotRetryAFailedHarvest);
        reg.accept("buildcraftunofficial:robot_harvester_moves_on_from_failed_harvest", () -> buildcraft.robotics.boards.BreakFailureMemoryTester::harvesterMovesOnFromAFailedHarvest);
        // ...and a harvest a claim refused (the search's probe allowed, the harvest's own refused) is protected work too.
        reg.accept("buildcraftunofficial:robot_harvester_reports_a_refused_harvest_as_protected", () -> buildcraft.robotics.boards.BreakFailureMemoryTester::harvesterReportsARefusedHarvestAsProtected);
        // The combat boards' entity predicates against REAL entities (no unit test can build one).
        reg.accept("buildcraftunofficial:robot_knight_targets_hostiles", () -> buildcraft.robotics.boards.BoardTargetPredicateTester::knightTargetsEveryHostile);
        reg.accept("buildcraftunofficial:robot_butcher_spares_pets_horses_and_named", () -> buildcraft.robotics.boards.BoardTargetPredicateTester::butcherSparesPetsHorsesAndNamedAnimals);
        // The lumberjack hunts a trunk from its base, so a tree-felling mod brings the whole tree down on the first cut.
        reg.accept("buildcraftunofficial:robot_lumberjack_hunts_trunk_bases", () -> buildcraft.robotics.boards.BoardTargetPredicateTester::lumberjackHuntsTrunkBases);

        // Robotics Ph6 — the gate statements against a LIVE pipe holder + PluggableGate with a real robot:
        // the sleep trigger + wakeup action preempting a sleeping picker (observed through the fetch the
        // wake triggers), the D1 pin — the forbid-robot action refusing a carrier's unload through the live
        // station's getActiveActions() aggregation — and the goto-station action redirecting a docked robot.
        // The in-client robots smoke rig as game tests: a gated Lumberjack and Picker home, built through the API,
        // from the rig's data-merge NBT, and over a station orphaned by a /fill-style removal.
        reg.accept("buildcraftunofficial:robot_station_rig_lumberjack_api", () -> buildcraft.robotics.RobotStationRigTester::lumberjackApiRig);
        reg.accept("buildcraftunofficial:robot_station_rig_lumberjack_nbt", () -> buildcraft.robotics.RobotStationRigTester::lumberjackNbtRig);
        reg.accept("buildcraftunofficial:robot_station_rig_lumberjack_orphaned", () -> buildcraft.robotics.RobotStationRigTester::lumberjackOnOrphanedStation);
        reg.accept("buildcraftunofficial:robot_station_rig_picker_api", () -> buildcraft.robotics.RobotStationRigTester::pickerApiRig);
        reg.accept("buildcraftunofficial:robot_station_rig_picker_nbt", () -> buildcraft.robotics.RobotStationRigTester::pickerNbtRig);
        reg.accept("buildcraftunofficial:robot_station_rig_picker_orphaned", () -> buildcraft.robotics.RobotStationRigTester::pickerOnOrphanedStation);
        reg.accept("buildcraftunofficial:robot_station_unloaded_home_keeps_robot_working", () -> buildcraft.robotics.RobotStationRigTester::unloadedHomeKeepsTheRobotWorking);
        reg.accept("buildcraftunofficial:robot_low_robot_waits_for_unloaded_home", () -> buildcraft.robotics.RobotStationRigTester::lowRobotWaitsForAnUnloadedHome);
        reg.accept("buildcraftunofficial:robot_delivery_keeps_cargo_for_unloaded_requester", () -> buildcraft.robotics.boards.DeliveryUnloadedRequesterTester::deliveryKeepsCargoForAnUnloadedRequester);
        reg.accept("buildcraftunofficial:robot_delivery_gives_up_destroyed_requester", () -> buildcraft.robotics.boards.DeliveryUnloadedRequesterTester::deliveryGivesUpAnOrderWhoseRequesterWasDestroyed);
        reg.accept("buildcraftunofficial:robot_delivery_gives_up_forbidding_requester", () -> buildcraft.robotics.boards.DeliveryUnloadedRequesterTester::deliveryGivesUpAnOrderWhoseRequesterForbidsTheRobot);
        reg.accept("buildcraftunofficial:robot_station_search_skips_unloaded_station", () -> buildcraft.robotics.RobotStationRigTester::searchSkipsAStationInAnUnloadedChunk);
        reg.accept("buildcraftunofficial:robot_station_in_queued_chunk_is_not_read", () -> buildcraft.robotics.RobotStationRigTester::stationInAQueuedChunkIsNotReadThere);
        reg.accept("buildcraftunofficial:robot_station_pipe_filled_away_deregisters", () -> buildcraft.robotics.RobotStationRigTester::pipeFilledAwayDeregistersItsStation);
        reg.accept("buildcraftunofficial:robot_station_pipe_replaced_without_station_deregisters", () -> buildcraft.robotics.RobotStationRigTester::pipeReplacedWithoutAStationDeregistersIt);
        reg.accept("buildcraftunofficial:robot_station_rig_planter_api", () -> buildcraft.robotics.RobotStationRigTester::planterApiRig);
        reg.accept("buildcraftunofficial:robot_gate_sleep_wakeup", () -> buildcraft.robotics.statements.RobotGateTester::sleepTriggerAndWakeupPreemptsPicker);
        reg.accept("buildcraftunofficial:robot_station_forbid_robot", () -> buildcraft.robotics.statements.RobotGateTester::forbidRobotActionRefusesUnloadAtStation);
        reg.accept("buildcraftunofficial:robot_station_forbid_robot_evicts_docked", () -> buildcraft.robotics.statements.RobotGateTester::forbidRobotEvictsDockedRobotToAnotherStation);
        reg.accept("buildcraftunofficial:robot_station_forbid_robot_eviction_keeps_cargo", () -> buildcraft.robotics.statements.RobotGateTester::forbidRobotEvictionKeepsCargoWithNoOtherStation);
        reg.accept("buildcraftunofficial:robot_station_forbid_robot_eviction_keeps_cargo_outside_zone", () -> buildcraft.robotics.statements.RobotGateTester::forbidRobotEvictionKeepsCargoForAStationOutsideTheZone);
        reg.accept("buildcraftunofficial:robot_pump_unloads_into_home_tank", () -> buildcraft.robotics.statements.RobotGateTester::pumpUnloadsIntoTankAtHomeStation);
        reg.accept("buildcraftunofficial:robot_goto_station_action", () -> buildcraft.robotics.statements.RobotGateTester::gotoStationActionRedirectsDockedRobot);
        reg.accept("buildcraftunofficial:robot_goto_station_action_unloaded_target", () -> buildcraft.robotics.statements.RobotGateTester::gotoStationActionAtAnUnloadedStationLeavesTheRobotAlone);
        reg.accept("buildcraftunofficial:robot_goto_station_action_no_param", () -> buildcraft.robotics.statements.RobotGateTester::gotoStationActionWithNoParameterTargetsItsOwnStation);
        reg.accept("buildcraftunofficial:robot_goto_station_action_at_dock_is_noop", () -> buildcraft.robotics.statements.RobotGateTester::gotoStationActionAtTheDockedStationLeavesTheRobotAlone);
        reg.accept("buildcraftunofficial:robot_goto_station_action_target_held_is_noop", () -> buildcraft.robotics.statements.RobotGateTester::gotoStationActionAtAStationAnotherRobotHoldsLeavesTheRobotAlone);
        reg.accept("buildcraftunofficial:robot_goto_station_action_backs_off_after_failure", () -> buildcraft.robotics.statements.RobotGateTester::gotoStationActionBacksOffAfterAFailedGoto);

        // Robotics coverage sweep — the RobotRegistry against LIVE (never-added) robot entities: two-robot
        // reservation exclusivity, the goto-station reservation refusal, a dead holder's claim lapsing, and
        // what each removal path (kill / unload / releaseResources / removeStation) frees and keeps. Plus the
        // charging latch on a ticking robot (accepted-not-offered, per-tick drain, sleep-flag gate).
        reg.accept("buildcraftunofficial:robot_reservation_exclusive_between_two_robots", () -> buildcraft.robotics.RobotRegistryLiveTester::twoRobotsNeverShareAReservation);
        reg.accept("buildcraftunofficial:robot_goto_station_refuses_a_taken_station", () -> buildcraft.robotics.RobotRegistryLiveTester::gotoStationRefusesAStationAnotherRobotHolds);
        reg.accept("buildcraftunofficial:robot_dead_holder_reservation_lapses", () -> buildcraft.robotics.RobotRegistryLiveTester::aDeadHoldersReservationLapses);
        reg.accept("buildcraftunofficial:robot_registry_kill_releases_everything", () -> buildcraft.robotics.RobotRegistryLiveTester::killRobotReleasesEverything);
        reg.accept("buildcraftunofficial:robot_registry_unload_keeps_home_and_dock", () -> buildcraft.robotics.RobotRegistryLiveTester::unloadRobotKeepsHomeAndDock);
        reg.accept("buildcraftunofficial:robot_registry_release_keeps_home_and_dock", () -> buildcraft.robotics.RobotRegistryLiveTester::releaseResourcesKeepsHomeAndDock);
        reg.accept("buildcraftunofficial:robot_registry_remove_station_releases_claim", () -> buildcraft.robotics.RobotRegistryLiveTester::removeStationReleasesTheRobotsClaim);
        // The robot id counter never falls behind a robot that is still in the world (a robot registering with an id
        // the counter has not passed raises it), and a 1.21.x-era saved-data file is picked up by the real 26.1+
        // storage instead of being orphaned.
        reg.accept("buildcraftunofficial:robot_registry_loaded_robot_raises_id_counter", () -> buildcraft.robotics.RobotRegistryLiveTester::aRobotLoadedAheadOfTheCounterRaisesTheCounter);
        // ...and two robots never share an id: one arriving with a live robot's id is given a fresh one.
        reg.accept("buildcraftunofficial:robot_registry_id_collision_reissues_arriving", () -> buildcraft.robotics.RobotRegistryLiveTester::aRobotArrivingWithALiveRobotsIdIsGivenAFreshOne);
        reg.accept("buildcraftunofficial:robot_registry_id_of_dead_holder_is_kept", () -> buildcraft.robotics.RobotRegistryLiveTester::aRobotArrivingWithADeadRobotsIdKeepsIt);
        reg.accept("buildcraftunofficial:legacy_saved_data_pre_26_file_is_picked_up", () -> buildcraft.lib.misc.LegacySavedDataTester::aPre26OverworldFileIsPickedUpByTheRealStorage);
        // ...but once a 26.1+ file exists it wins, and the pre-26.1 file is left on disk (recoverable).
        reg.accept("buildcraftunofficial:legacy_saved_data_both_files_current_wins", () -> buildcraft.lib.misc.LegacySavedDataTester::bothFilesPresentTheCurrentWinsAndTheLegacyIsKept);
        // Every real saved-data type against a temporary world layout: an EMPTY 26.1+ file (the one a 26.x build from
        // before the migration wrote) gives way to the 1.21.x data, a 26.1+ file with content never does, and a
        // 1.21.x file alone still migrates; the old file is retired once its data is written, so deleted data stays
        // deleted.
        reg.accept("buildcraftunofficial:legacy_saved_data_empty_current_is_recovered", () -> buildcraft.lib.misc.LegacySavedDataTester::everyTypeRecoversTheLegacyDataOverAnEmptyCurrentFile);
        reg.accept("buildcraftunofficial:legacy_saved_data_content_current_wins_every_type", () -> buildcraft.lib.misc.LegacySavedDataTester::everyTypeKeepsACurrentFileWithContent);
        reg.accept("buildcraftunofficial:legacy_saved_data_legacy_alone_migrates_every_type", () -> buildcraft.lib.misc.LegacySavedDataTester::everyTypeMigratesALegacyFileAlone);
        // The volume boxes' 26.1+ type builds for the level the storage hands it, not the one its builder was given.
        reg.accept("buildcraftunofficial:legacy_saved_data_volume_boxes_use_storage_level", () -> buildcraft.lib.misc.LegacySavedDataTester::volumeBoxesTypeBuildsForTheStoragesLevel);
        // Removing a box that was on disk at load reaches the clients (no ghost box until rejoin).
        reg.accept("buildcraftunofficial:volume_box_loaded_removal_reaches_clients", () -> buildcraft.core.marker.volume.VolumeBoxSyncTester::removingABoxLoadedFromDiskReachesClients);
        reg.accept("buildcraftunofficial:volume_box_one_shot_taken_once", () -> buildcraft.core.marker.volume.VolumeBoxOneShotTester::markerBoxIsTakenOnceAfterTheMarkersBreak);
        reg.accept("buildcraftunofficial:robot_charging_latch_rules", () -> buildcraft.robotics.entity.RobotChargingLatchTester::chargingLatchFollowsAcceptedPowerAndDrains);
        reg.accept("buildcraftunofficial:robot_status_knight_no_sword_reports_no_tool", () -> buildcraft.robotics.entity.RobotStatusLabelTester::knightWithNoSwordReportsNoToolSleepReason);

        // Robotics removal sweep — every reservation a robot holds is freed when it unloads or dies, and the
        // registry's reverse indexes end up naming only what the robot still holds: freed stations leave the
        // station index, a replaced main station leaves it, a finished search's cell (an owner-tagged entry in the
        // dimension's shared set) is released with its robot, and the same through the entity's own removal hooks
        // on a real ticking robot. Plus the static tables that would pin a stopped server's levels.
        reg.accept("buildcraftunofficial:robot_registry_release_trims_station_index", () -> buildcraft.robotics.RobotRegistryLiveTester::releaseResourcesTrimsFreedStationsFromTheIndex);
        reg.accept("buildcraftunofficial:robot_registry_unload_trims_station_index", () -> buildcraft.robotics.RobotRegistryLiveTester::unloadRobotTrimsFreedStationsFromTheIndex);
        reg.accept("buildcraftunofficial:robot_main_station_swap_trims_index", () -> buildcraft.robotics.RobotRegistryLiveTester::replacingTheMainStationTrimsTheOldOneFromTheIndex);
        reg.accept("buildcraftunofficial:robot_search_cell_released_on_kill", () -> buildcraft.robotics.ai.SearchCellReservationTester::searchCellIsReleasedWhenTheRobotDies);
        reg.accept("buildcraftunofficial:robot_search_cell_released_on_unload", () -> buildcraft.robotics.ai.SearchCellReservationTester::searchCellIsReleasedWhenTheRobotUnloads);
        reg.accept("buildcraftunofficial:robot_search_cell_released_by_release_resources", () -> buildcraft.robotics.ai.SearchCellReservationTester::searchCellIsReleasedByReleaseResources);
        reg.accept("buildcraftunofficial:robot_search_cell_released_on_abort", () -> buildcraft.robotics.ai.SearchCellReservationTester::searchCellIsReleasedWhenTheSearchIsAborted);
        reg.accept("buildcraftunofficial:robot_search_cell_hands_over_to_registry", () -> buildcraft.robotics.ai.SearchCellReservationTester::searchCellHandsOverToTheRegistryReservation);
        reg.accept("buildcraftunofficial:robot_search_goto_released_on_abort", () -> buildcraft.robotics.ai.SearchCellReservationTester::searchAndGotoReservationIsReleasedWhenAbortedMidFlight);
        reg.accept("buildcraftunofficial:robot_break_board_reload_yields_taken_block", () -> buildcraft.robotics.boards.BreakBoardReloadReservationTester::reloadedBreakBoardYieldsABlockAnotherRobotTook);
        reg.accept("buildcraftunofficial:robot_break_board_reload_reclaims_free_block", () -> buildcraft.robotics.boards.BreakBoardReloadReservationTester::reloadedBreakBoardReclaimsAFreeBlock);
        reg.accept("buildcraftunofficial:robot_break_board_release_is_owner_checked", () -> buildcraft.robotics.boards.BreakBoardReloadReservationTester::finishedBreakDoesNotFreeAnotherRobotsClaim);
        reg.accept("buildcraftunofficial:robot_reloaded_flight_yields_taken_block", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedFlightYieldsABlockAnotherRobotTook);
        reg.accept("buildcraftunofficial:robot_reloaded_flight_reclaims_free_block", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedFlightReclaimsAFreeBlock);
        reg.accept("buildcraftunofficial:robot_board_rechecks_unreserved_flight_result", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::boardDoesNotTrustAnUnreservedFlightResult);
        reg.accept("buildcraftunofficial:robot_reloaded_action_boards_yield_taken_block", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedActionBoardsYieldABlockAnotherRobotTook);
        reg.accept("buildcraftunofficial:robot_reloaded_action_boards_reclaim_free_block", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedActionBoardsReclaimAFreeBlock);
        reg.accept("buildcraftunofficial:robot_reloaded_delivery_yields_taken_order", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedDeliveryYieldsAnOrderAnotherRobotTook);
        reg.accept("buildcraftunofficial:robot_reloaded_delivery_reclaims_free_order", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedDeliveryReclaimsAFreeOrder);
        reg.accept("buildcraftunofficial:robot_delivery_recharge_abort_gives_up_order", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::deliveryAbortedByARechargeGivesUpItsOrder);
        reg.accept("buildcraftunofficial:robot_delivery_recharge_abort_retakes_free_order", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::deliveryAbortedByARechargeRetakesAFreeOrder);
        reg.accept("buildcraftunofficial:robot_delivery_ended_docked_keeps_dock", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::deliveryEndedWhileDockedKeepsTheDock);
        reg.accept("buildcraftunofficial:robot_station_latch_spares_replaced_station", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::stationLatchSparesAStationRegisteredInItsPlace);
        reg.accept("buildcraftunofficial:robot_goto_station_claims_replaced_station", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::gotoStationClaimsAStationRegisteredInItsPlace);
        reg.accept("buildcraftunofficial:robot_registry_stale_station_removal_spares_replacement", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::staleStationRemovalSparesAStationRegisteredInItsPlace);
        reg.accept("buildcraftunofficial:robot_reloaded_goto_station_yields_taken_station", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedGotoStationYieldsAStationAnotherRobotTook);
        reg.accept("buildcraftunofficial:robot_reloaded_goto_station_reclaims_free_station", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedGotoStationReclaimsAFreeStation);
        reg.accept("buildcraftunofficial:robot_registry_kill_after_unload_frees_stations", () -> buildcraft.robotics.RobotRegistryLiveTester::killRobotAfterAnUnloadFreesItsStations);
        reg.accept("buildcraftunofficial:robot_undock_after_reload_frees_dock", () -> buildcraft.robotics.RobotRegistryLiveTester::undockAfterAReloadFreesTheDock);
        reg.accept("buildcraftunofficial:robot_station_ownership_follows_saved_robot_id", () -> buildcraft.robotics.RobotRegistryLiveTester::stationOwnershipFollowsTheSavedRobotId);
        reg.accept("buildcraftunofficial:robot_station_saved_without_robot_id_accepts_robot", () -> buildcraft.robotics.RobotRegistryLiveTester::stationSavedWithoutARobotIdAcceptsARobot);
        reg.accept("buildcraftunofficial:robot_reloaded_action_boards_yield_search_cell", () -> buildcraft.robotics.boards.ReloadedJobReservationTester::reloadedActionBoardsYieldABlockAnotherRobotsSearchHolds);
        reg.accept("buildcraftunofficial:robot_block_claims_one_holder_across_ledgers", () -> buildcraft.robotics.BlockClaimsTester::aBlockIsNeverHeldByTwoRobotsAcrossTheLedgers);
        reg.accept("buildcraftunofficial:robot_removal_kill_releases_everything", () -> buildcraft.robotics.RobotRemovalRoutesTester::removedRobotReleasesEverythingItHolds);
        reg.accept("buildcraftunofficial:robot_removal_unload_releases_what_it_does_not_keep", () -> buildcraft.robotics.RobotRemovalRoutesTester::unloadedRobotReleasesWhatItDoesNotKeep);
        reg.accept("buildcraftunofficial:robot_goto_station_abort_frees_claim", () -> buildcraft.robotics.RobotAbortReleaseTester::abortedGotoStationFreesItsPlainClaim);
        reg.accept("buildcraftunofficial:robot_goto_station_failed_leg_frees_claim", () -> buildcraft.robotics.RobotAbortReleaseTester::failedGotoStationFreesItsPlainClaim);
        reg.accept("buildcraftunofficial:robot_goto_station_docked_keeps_claim", () -> buildcraft.robotics.RobotAbortReleaseTester::dockedGotoStationKeepsItsClaim);
        reg.accept("buildcraftunofficial:robot_goto_station_abort_keeps_home_link", () -> buildcraft.robotics.RobotAbortReleaseTester::abortedGotoStationKeepsTheHomeLink);
        reg.accept("buildcraftunofficial:robot_goto_station_relink_abort_keeps_old_home", () -> buildcraft.robotics.RobotAbortReleaseTester::abortedTakeAsMainGotoKeepsTheOldHome);
        reg.accept("buildcraftunofficial:robot_goto_station_relink_failed_keeps_old_home", () -> buildcraft.robotics.RobotAbortReleaseTester::failedTakeAsMainGotoKeepsTheOldHome);
        reg.accept("buildcraftunofficial:robot_goto_station_relink_docked_moves_home", () -> buildcraft.robotics.RobotAbortReleaseTester::dockedTakeAsMainGotoMovesTheHome);
        reg.accept("buildcraftunofficial:robot_goto_station_relink_reloaded_mid_flight", () -> buildcraft.robotics.RobotAbortReleaseTester::takeAsMainGotoReloadedMidFlightMovesTheHomeOnDocking);
        reg.accept("buildcraftunofficial:robot_goto_station_relink_survives_reload_mid_recharge", () -> buildcraft.robotics.RobotAbortReleaseTester::takeAsMainOverrideSurvivesAReloadMidRecharge);
        reg.accept("buildcraftunofficial:robot_shutdown_releases_claims", () -> buildcraft.robotics.RobotAbortReleaseTester::shutdownReleasesWhatTheRobotHolds);
        reg.accept("buildcraftunofficial:static_tables_forget_unloaded_level", () -> buildcraft.lib.misc.StaticTablesLevelUnloadTester::unloadingALevelClearsTheTablesThatPinIt);
        reg.accept("buildcraftunofficial:marker_chunk_unload_after_level_unload_creates_no_cache", () -> buildcraft.lib.misc.StaticTablesLevelUnloadTester::aMarkerUnloadingAfterItsLevelDoesNotRebuildTheCache);
        reg.accept("buildcraftunofficial:marker_removal_after_level_unload_creates_no_cache", () -> buildcraft.lib.misc.StaticTablesLevelUnloadTester::aMarkerRemovedAfterItsLevelDoesNotRebuildTheCache);

        // Fluid carrier board — the fluid twin of the Ph4 carrier pins: the wooden-FLUID-pipe supply
        // discovery (7.1.x's getFluidInput, the load half the board's loop needs) and the carrier itself
        // autonomously finding the supply station and pulling the tank's bucket into its own tank.
        reg.accept("buildcraftunofficial:robot_fluid_supply_station_needs_wooden_fluid_pipe", () -> buildcraft.robotics.boards.FluidCarrierTester::fluidSupplyStationNeedsAWoodenFluidPipe);
        reg.accept("buildcraftunofficial:robot_fluid_carrier_loads_from_supply_tank", () -> buildcraft.robotics.boards.FluidCarrierTester::fluidCarrierLoadsFromSupplyTank);
        reg.accept("buildcraftunofficial:robot_fluid_unload_dead_end_station", () -> buildcraft.robotics.boards.FluidCarrierTester::fluidUnloadStationDoesNotNeedAnOppositeFaceConnection);

        // The tag-backed world properties need a live server (no resource load in the unit JVM — see
        // WorldPropertySweepTest): wood/harvestable/ore@0..3/dirt/replaceable/fluidSource pinned against
        // an arena of placed blocks, through the registry the boards query.
        reg.accept("buildcraftunofficial:world_properties_match", () -> buildcraft.core.properties.WorldPropertyTester::matchTheArenaBlocks);

        // Robotics Ph7 — the Programming Table + shipped Integration Table: the craft loop (blank board
        // in, laser MJ, programmed board out), the blocked-output pause, a live laser finding a working
        // table, robot integration with charge preservation + the SAFETY top-up, the four survival
        // crafting recipes, and the robot-naming data path (7.2.x parity).
        reg.accept("buildcraftunofficial:programming_table_crafts_selected_board", () -> buildcraft.robotics.ProgrammingTableTester::craftsSelectedBoard);
        reg.accept("buildcraftunofficial:programming_table_blocked_output_does_not_craft", () -> buildcraft.robotics.ProgrammingTableTester::blockedOutputDoesNotCraft);
        reg.accept("buildcraftunofficial:laser_targets_programming_table", () -> buildcraft.robotics.ProgrammingTableTester::laserTargetsProgrammingTable);
        reg.accept("buildcraftunofficial:integration_table_programs_robot", () -> buildcraft.robotics.ProgrammingTableTester::integrationTableProgramsRobot);
        reg.accept("buildcraftunofficial:integration_table_tops_up_drained_robot", () -> buildcraft.robotics.ProgrammingTableTester::integrationTableTopsUpDrainedRobot);
        // The tables' audit fixes: a craft spends its laser charge, a stray ring stack no longer eats the board,
        // pipes feed the inputs and drain only the result, and the Programming Table's free options behave.
        reg.accept("buildcraftunofficial:integration_table_spends_its_cost_per_craft", () -> buildcraft.robotics.ProgrammingTableTester::integrationTableSpendsItsCostPerCraft);
        reg.accept("buildcraftunofficial:integration_table_extra_ring_stack_keeps_the_board", () -> buildcraft.robotics.ProgrammingTableTester::integrationTableExtraRingStackKeepsTheBoard);
        reg.accept("buildcraftunofficial:integration_table_pipe_access_inputs_in_result_out", () -> buildcraft.robotics.ProgrammingTableTester::integrationTablePipeAccessInputsInResultOut);
        reg.accept("buildcraftunofficial:integration_table_pipe_ring_takes_only_what_crafts", () -> buildcraft.robotics.ProgrammingTableTester::integrationTablePipeRingTakesOnlyWhatCrafts);
        reg.accept("buildcraftunofficial:programming_table_pipe_takes_only_boards", () -> buildcraft.robotics.ProgrammingTableTester::programmingTablePipeTakesOnlyBoards);
        reg.accept("buildcraftunofficial:programming_table_resets_board_to_blank",() -> buildcraft.robotics.ProgrammingTableTester::programmingTableResetsBoardToBlank);
        reg.accept("buildcraftunofficial:programming_table_skips_same_board_option", () -> buildcraft.robotics.ProgrammingTableTester::programmingTableSkipsSameBoardOption);
        reg.accept("buildcraftunofficial:robot_survival_recipes_resolve", () -> buildcraft.robotics.ProgrammingTableTester::robotSurvivalRecipesResolve);
        reg.accept("buildcraftunofficial:robot_name_tag_data_round_trip", () -> buildcraft.robotics.ProgrammingTableTester::robotNameTagDataRoundTrip);
        // JEI "+" transfer into the two tables (server side: container message -> real inventory, same-tick
        // option selection) and the table menus' slot-layout pin that the shared GUI geometry must not move.
        reg.accept("buildcraftunofficial:jei_transfer_programming_selects_in_same_tick", () -> buildcraft.robotics.RoboticsTableTransferTester::programmingTransferSelectsOptionInTheSameTick);
        reg.accept("buildcraftunofficial:jei_transfer_programming_blank_forms_and_slot_reuse", () -> buildcraft.robotics.RoboticsTableTransferTester::programmingTransferAcceptsEveryBlankFormAndReusesTheSlot);
        reg.accept("buildcraftunofficial:jei_transfer_programming_rejects_bad_requests", () -> buildcraft.robotics.RoboticsTableTransferTester::programmingTransferRejectsWhatItCannotHonour);
        reg.accept("buildcraftunofficial:jei_transfer_programming_reaches_later_pages", () -> buildcraft.robotics.RoboticsTableTransferTester::programmingTransferReachesBoardsOnLaterPages);
        reg.accept("buildcraftunofficial:jei_transfer_integration_fills_centre_and_ring", () -> buildcraft.robotics.RoboticsTableTransferTester::integrationTransferFillsCentreAndRing);
        reg.accept("buildcraftunofficial:jei_transfer_integration_charged_robot_and_centre_reuse", () -> buildcraft.robotics.RoboticsTableTransferTester::integrationTransferTakesChargedBlankRobotAndKeepsTheCentre);
        reg.accept("buildcraftunofficial:jei_transfer_integration_atomic_and_selective", () -> buildcraft.robotics.RoboticsTableTransferTester::integrationTransferIsAtomicAndSelective);
        reg.accept("buildcraftunofficial:jei_transfer_programming_matches_every_jei_entry", () -> buildcraft.robotics.RoboticsTableTransferTester::programmingTransferMatchesEveryJeiEntry);
        reg.accept("buildcraftunofficial:jei_transfer_integration_matches_every_jei_entry", () -> buildcraft.robotics.RoboticsTableTransferTester::integrationTransferMatchesEveryJeiEntry);
        reg.accept("buildcraftunofficial:robotics_table_menus_keep_slot_layout", () -> buildcraft.robotics.RoboticsTableTransferTester::tableMenusKeepTheirSlotLayout);
        // Ph8: the request network (Requester block, virtual gate provider, delivery loop).
        reg.accept("buildcraftunofficial:requester_station_neighbour_scan", () -> buildcraft.robotics.DeliveryRequesterTester::stationFindsRequesterThroughNeighbourScan);
        reg.accept("buildcraftunofficial:requester_gate_request_items_provider", () -> buildcraft.robotics.DeliveryRequesterTester::gateRequestItemsActionMakesTheStationAProvider);
        reg.accept("buildcraftunofficial:requester_gate_request_items_every_slot", () -> buildcraft.robotics.DeliveryRequesterTester::gateRequestItemsInEverySlotSurfacesItsOwnParameters);
        reg.accept("buildcraftunofficial:requester_accepts_only_templated_items", () -> buildcraft.robotics.DeliveryRequesterTester::requesterAcceptsOnlyTemplatedItems);
        reg.accept("buildcraftunofficial:requester_delivery_robot_fulfils_order", () -> buildcraft.robotics.DeliveryRequesterTester::deliveryRobotFulfilsARequesterOrder);
        reg.accept("buildcraftunofficial:requester_delivery_robot_fulfils_list_order", () -> buildcraft.robotics.DeliveryRequesterTester::deliveryRobotFulfilsAListTemplateOrder);
        reg.accept("buildcraftunofficial:requester_stack_request_nbt_round_trip", () -> buildcraft.robotics.DeliveryRequesterTester::stackRequestNbtRoundTripsAgainstALiveRegistry);
        // Station cargo enters the pipe through the station's OWN face (7.1.x spawned it just under
        // the station) — the opposite-face translation made top-mounted stations eject from thin air.
        reg.accept("buildcraftunofficial:robot_station_cargo_entry_face", () -> buildcraft.robotics.DeliveryRequesterTester::stationCargoEntersThroughTheStationFace);
        // Robotics Ph9 — the advanced boards + the representative world-action AIs the gameplay audit
        // listed as untested (break progress formula, harvest/plant/pump/use-tool one each, melee
        // formula + cadence, search-entity) + wearable acceptance + the rewritten Builder board.
        reg.accept("buildcraftunofficial:robot_board_registry_sweep_ph9", () -> buildcraft.robotics.boards.BoardRegistrySweepTester::everyPh9BoardResolvesAndRoundTrips);
        reg.accept("buildcraftunofficial:robot_break_progress_formula", () -> buildcraft.robotics.ai.RobotActionAIsTester::breakProgressFormulaMatchesToolAndHardness);
        // A robot's break is a player's break: the loader's real break event names its fake player, the tool wears once.
        reg.accept("buildcraftunofficial:robot_break_posts_real_break_event", () -> buildcraft.robotics.ai.RobotActionAIsTester::breakPostsTheRealBreakEventAndWearsTheToolOnce);
        reg.accept("buildcraftunofficial:robot_harvest_reaps_mature_wheat", () -> buildcraft.robotics.ai.RobotActionAIsTester::harvestReapsMatureWheat);
        reg.accept("buildcraftunofficial:robot_plant_sows_seed_on_farmland", () -> buildcraft.robotics.ai.RobotActionAIsTester::plantSowsSeedOnFarmland);
        // Sugar cane: the ported 7.1.x reeds crop handler — sand/dirt beside water only, never cane on cane.
        reg.accept("buildcraftunofficial:robot_plant_sugar_cane_beside_water", () -> buildcraft.lib.crops.CropHandlerReedsTester::planterPlantsSugarCaneOnlyOnSandBesideWater);
        reg.accept("buildcraftunofficial:robot_pump_drains_source_into_tank", () -> buildcraft.robotics.ai.RobotActionAIsTester::pumpDrainsSourceIntoTank);
        reg.accept("buildcraftunofficial:robot_pump_keeps_waterlogged_marker", () -> buildcraft.robotics.ai.RobotActionAIsTester::pumpKeepsWaterloggedMarker);
        reg.accept("buildcraftunofficial:robot_pump_asks_before_draining", () -> buildcraft.robotics.ai.RobotPumpProtectionTester::pumpAsksBeforeDraining);
        reg.accept("buildcraftunofficial:robot_pump_board_skips_refused_block", () -> buildcraft.robotics.ai.RobotPumpProtectionTester::boardSkipsABlockThatRefused);
        reg.accept("buildcraftunofficial:robot_pump_board_skips_refused_pickup", () -> buildcraft.robotics.ai.RobotPumpProtectionTester::boardSkipsABlockWhosePickupRefused);
        reg.accept("buildcraftunofficial:robot_pump_board_reasks_for_new_owner", () -> buildcraft.robotics.ai.RobotPumpProtectionTester::boardAsksAgainForANewOwner);
        reg.accept("buildcraftunofficial:robot_pump_board_skips_miner_tube", () -> buildcraft.robotics.ai.RobotPumpProtectionTester::boardSkipsWaterloggedMinerTube);
        reg.accept("buildcraftunofficial:robot_pump_leaves_source_beside_absent_chunk", () -> buildcraft.robotics.ai.RobotPumpUnloadedChunkTester::pumpLeavesASourceBesideAnAbsentChunkAlone);
        reg.accept("buildcraftunofficial:robot_use_tool_hoes_dirt_into_farmland", () -> buildcraft.robotics.ai.RobotActionAIsTester::useToolHoesDirtIntoFarmland);
        reg.accept("buildcraftunofficial:robot_plant_acts_as_station_owner", () -> buildcraft.robotics.ai.RobotOwnerIdentityTester::plantActsAsTheStationOwner);
        reg.accept("buildcraftunofficial:robot_use_tool_acts_as_station_owner", () -> buildcraft.robotics.ai.RobotOwnerIdentityTester::useToolActsAsTheStationOwner);
        reg.accept("buildcraftunofficial:robot_break_acts_as_station_owner", () -> buildcraft.robotics.ai.RobotOwnerIdentityTester::breakActsAsTheStationOwner);
        reg.accept("buildcraftunofficial:robot_harvest_acts_as_station_owner", () -> buildcraft.robotics.ai.RobotOwnerIdentityTester::harvestActsAsTheStationOwner);
        reg.accept("buildcraftunofficial:machine_break_is_done_by_owner", () -> buildcraft.lib.misc.MachineBreakAttributionTester::machineBreakIsDoneByTheOwner);
        reg.accept("buildcraftunofficial:robot_use_tool_holds_tool_in_hand", () -> buildcraft.robotics.ai.RobotOwnerIdentityTester::useToolHoldsTheToolInTheFakePlayersHand);
        reg.accept("buildcraftunofficial:robot_use_tool_breaking_tool_empties_hand", () -> buildcraft.robotics.ai.RobotOwnerIdentityTester::useToolBreakingTheToolEmptiesTheRobotsHand);
        reg.accept("buildcraftunofficial:robot_deployer_break_needs_both", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::breakNeedsDeployerAndStationOwner);
        reg.accept("buildcraftunofficial:robot_deployer_plant_needs_both", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::plantNeedsDeployerAndStationOwner);
        reg.accept("buildcraftunofficial:robot_deployer_stripes_activator_needs_both", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::stripesNeedsStationOwnerAtTheActivatorCell);
        reg.accept("buildcraftunofficial:robot_deployer_stripes_in_air_needs_both", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::stripesInAirUseNeedsStationOwner);
        reg.accept("buildcraftunofficial:robot_deployer_stripes_throw_not_refused_for_owner_cell", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::stripesThrowIsNotRefusedForTheStationOwnersCell);
        reg.accept("buildcraftunofficial:robot_deployer_save_round_trip", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::deployerSurvivesSaveAndUnknownActsAsOwner);
        reg.accept("buildcraftunofficial:robot_deployer_station_owner_remembered", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::stationRemembersItsOwnerAndUnknownFailsClosed);
        reg.accept("buildcraftunofficial:robot_deployer_bomber_needs_both", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::bomberNeedsBothAndTntIsTheDeployers);
        reg.accept("buildcraftunofficial:robot_deployer_melee_needs_both", () -> buildcraft.robotics.ai.RobotDeployerProtectionTester::meleeNeedsBothAndNamesTheDeployer);
        reg.accept("buildcraftunofficial:robot_attack_formula_and_cadence", () -> buildcraft.robotics.ai.RobotActionAIsTester::attackFormulaAndCadenceFellTheTarget);
        reg.accept("buildcraftunofficial:robot_search_entity_nearest_and_range", () -> buildcraft.robotics.ai.RobotActionAIsTester::searchEntityFindsNearestAndHonoursRange);
        reg.accept("buildcraftunofficial:robot_knight_fights_zombie", () -> buildcraft.robotics.ai.RobotActionAIsTester::knightFightsZombieToTheDeath);
        reg.accept("buildcraftunofficial:robot_butcher_spares_tamed_wolf", () -> buildcraft.robotics.ai.RobotActionAIsTester::butcherFellsTheCowAndSparesTheTamedWolf);
        reg.accept("buildcraftunofficial:robot_wears_equips_and_peels", () -> buildcraft.robotics.entity.RobotWearablesTester::wearsEquipsAndPeelsWearables);
        reg.accept("buildcraftunofficial:robot_name_tag_names_robot", () -> buildcraft.robotics.entity.RobotNameTagTester::nameTagNamesTheRobot);
        reg.accept("buildcraftunofficial:robot_name_tag_creative_keeps_tag", () -> buildcraft.robotics.entity.RobotNameTagTester::creativeNameTagIsNotUsedUp);
        reg.accept("buildcraftunofficial:robot_name_kept_through_wrench_pickup", () -> buildcraft.robotics.entity.RobotNameTagTester::namedRobotKeepsItsNameThroughWrenchPickup);
        reg.accept("buildcraftunofficial:robot_builder_board_state_machine", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardStateMachine);
        reg.accept("buildcraftunofficial:robot_builder_board_supplies_builder", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardSuppliesBuilderMachine);
        reg.accept("buildcraftunofficial:robot_builder_board_keeps_cargo_on_failed_flight", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardKeepsCargoWhenTheFlightFails);
        reg.accept("buildcraftunofficial:robot_builder_board_skips_builder_beyond_flight_reach", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardSkipsBuilderBeyondFlightReach);
        reg.accept("buildcraftunofficial:robot_builder_board_sleeps_without_power_station", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardSleepsWhenNoPowerStationIsFree);
        reg.accept("buildcraftunofficial:robot_builder_board_no_cargo_dump_into_other_builder", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardDoesNotDumpCargoIntoABuilderThatWantsSomethingElse);
        reg.accept("buildcraftunofficial:robot_builder_board_inserts_only_required", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardInsertsOnlyWhatTheBuilderRequires);
        reg.accept("buildcraftunofficial:robot_builder_board_fetches_only_in_reach_of_builder", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardFetchesOnlyFromStationsInReachOfTheBuilder);
        reg.accept("buildcraftunofficial:robot_builder_board_gives_up_on_unreachable_builder", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardGivesUpOnABuilderItCanNeverReach);
        reg.accept("buildcraftunofficial:robot_builder_board_failed_fetch_lets_another_builder_be_served", () -> buildcraft.robotics.boards.BuilderBoardTester::builderBoardFailedFetchLetsAnotherBuilderBeServed);
        reg.accept("buildcraftunofficial:robot_bomber_drops_exactly_one_tnt", () -> buildcraft.robotics.boards.BomberBoardTester::bomberDropsExactlyOneTnt);
        reg.accept("buildcraftunofficial:robot_armour_scales_damage_debit", () -> buildcraft.robotics.entity.RobotWearablesTester::armourScalesTheDamageDebit);
        reg.accept("buildcraftunofficial:robot_creative_equip_keeps_held_item", () -> buildcraft.robotics.entity.RobotWearablesTester::creativeEquipKeepsTheHeldItem);
        reg.accept("buildcraftunofficial:robot_full_synced_wearables_refuse_piece", () -> buildcraft.robotics.entity.RobotWearablesTester::fullSyncedWearablesRefuseAnotherPiece);
        reg.accept("buildcraftunofficial:robot_aim_turns_server_body_and_knockback", () -> buildcraft.robotics.ai.RobotActionAIsTester::aimingTurnsTheServerBodyAndKnockbackFollowsIt);
    }
}
