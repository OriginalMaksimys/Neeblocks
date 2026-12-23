package com.maksimys.neeblocks.block;

import com.maksimys.neeblocks.NeeblocksMod;
import com.maksimys.neeblocks.floatater.FloataterStructure;
import com.maksimys.neeblocks.floatater.FloataterConflictResolver;
import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.maksimys.neeblocks.floatater.FloataterBlockEntitySupport;
import com.maksimys.neeblocks.floatater.FloataterModdedBlockSupport;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.level.block.entity.BlockEntity;
import com.maksimys.neeblocks.init.FloataterEntities;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;
import java.util.WeakHashMap;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.ButtonBlock;
import net.minecraft.world.level.block.BasePressurePlateBlock;
import net.minecraft.world.level.block.LeverBlock;
import net.minecraft.world.level.block.BedBlock;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.level.block.LadderBlock;
import net.minecraft.world.level.block.AnvilBlock;
import net.minecraft.world.level.block.GrindstoneBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.StairBlock;
import net.minecraft.world.level.block.FenceGateBlock;
import net.minecraft.world.level.block.FlowerPotBlock;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.NetherWartBlock;
import net.minecraft.world.level.block.LeavesBlock;
import net.minecraft.world.level.block.piston.PistonBaseBlock;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.level.block.AbstractBannerBlock;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.DirectionalBlock;
import net.minecraft.world.level.block.Mirror;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.DirectionProperty;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;

public class ShiftcoreBlock extends Block {
    public static final DirectionProperty FACING = DirectionalBlock.FACING;
    public static final BooleanProperty TRIGGERED = BlockStateProperties.TRIGGERED;

    // A scheduled tick persisted by Minecraft is not itself a new redstone edge.
    private static final Map<ServerLevel, Set<BlockPos>> PENDING_LAUNCHES = new WeakHashMap<>();
    private static Set<BlockPos> pending(ServerLevel level) {
        return PENDING_LAUNCHES.computeIfAbsent(level, ignored -> new HashSet<>());
    }
    private record PowerSample(long tick, int consecutive) {}
    private static final Map<ServerLevel, Map<BlockPos, PowerSample>> UNPOWERED_TICKS = new WeakHashMap<>();

    /** Called before the restored engine is placed, even if its power is transient. */
    public static void suppressLandingRetrigger(ServerLevel level, BlockPos pos) {
        ShiftcoreLandingData.get(level).latch(pos);
        pending(level).remove(pos);
        UNPOWERED_TICKS.computeIfAbsent(level, ignored -> new java.util.HashMap<>()).remove(pos);
    }


    /** Failed placement must not leave a persistent latch on an empty cell. */
    public static void clearLandingLatchIfAbsent(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockState(pos).getBlock() instanceof ShiftcoreBlock)) {
            ShiftcoreLandingData.get(level).rearm(pos);
            pending(level).remove(pos);
            Map<BlockPos, PowerSample> samples = UNPOWERED_TICKS.get(level);
            if (samples != null) samples.remove(pos);
        }
    }

    public ShiftcoreBlock() {
        super(BlockBehaviour.Properties.of()
                .mapColor(MapColor.TERRACOTTA_WHITE)
                .sound(net.minecraft.world.level.block.SoundType.CALCITE)
                .strength(3.0f, 9.0f)
                .requiresCorrectToolForDrops()
                .instrument(NoteBlockInstrument.BASEDRUM)
                .isRedstoneConductor((state, level, pos) -> false));

        this.registerDefaultState(this.stateDefinition.any()
                .setValue(FACING, Direction.NORTH)
                .setValue(TRIGGERED, false));
    }

    @Override
    public boolean propagatesSkylightDown(BlockState state, BlockGetter reader, BlockPos pos) {
        return true;
    }

    @Override
    public int getLightBlock(BlockState state, BlockGetter worldIn, BlockPos pos) {
        return 15;
    }

    @Override
    protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(FACING, TRIGGERED);
    }

    @Override
    public BlockState getStateForPlacement(BlockPlaceContext context) {
        return this.defaultBlockState()
                .setValue(FACING, context.getNearestLookingDirection());
    }

    @Override
    public BlockState rotate(BlockState state, Rotation rotation) {
        return state.setValue(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, Mirror mirror) {
        return state.rotate(mirror.getRotation(state.getValue(FACING)));
    }

    @Override
    public void onPlace(BlockState state, Level level, BlockPos pos, BlockState oldState, boolean movedByPiston) {
        super.onPlace(state, level, pos, oldState, movedByPiston);

        if (!oldState.is(this)) {
            this.updatePowerState(level, pos);
        }
    }

    @Override
    public void onRemove(BlockState state, Level level, BlockPos pos, BlockState newState, boolean movedByPiston) {
        if (!newState.is(this) && level instanceof ServerLevel server) {
            ShiftcoreLandingData.get(server).rearm(pos);
            pending(server).remove(pos);
            Map<BlockPos, PowerSample> samples = UNPOWERED_TICKS.get(server);
            if (samples != null) samples.remove(pos);
        }
        super.onRemove(state, level, pos, newState, movedByPiston);
    }

    /** A landing latch or stale TRIGGERED bit is not an eligible competing motor. */
    public static boolean canCompete(ServerLevel level, BlockPos pos) {
        return !ShiftcoreLandingData.get(level).contains(pos)
                && level.hasNeighborSignal(pos);
    }

    @Override
    protected void neighborChanged(BlockState state, Level level, BlockPos pos,
                                   Block neighborBlock, BlockPos neighborPos, boolean movedByPiston) {
        super.neighborChanged(state, level, pos, neighborBlock, neighborPos, movedByPiston);
        this.updatePowerState(level, pos);
    }

    private void updatePowerState(Level level, BlockPos pos) {
        if (level.isClientSide) {
            return;
        }

        BlockState currentState = level.getBlockState(pos);
        if (!currentState.is(this)) {
            return;
        }

        boolean powered = level.hasNeighborSignal(pos);
        ShiftcoreLandingData latched = level instanceof ServerLevel server ? ShiftcoreLandingData.get(server) : null;
        if (latched != null && latched.contains(pos)) {
            ServerLevel server = (ServerLevel) level;
            Map<BlockPos, PowerSample> stable = UNPOWERED_TICKS.computeIfAbsent(server,
                    ignored -> new java.util.HashMap<>());
            // Neighbour callbacks can run dozens of times during a single landing.
            // Only a new server tick can advance the rearm counter. A powered
            // callback immediately invalidates a previous unpowered sample.
            long now = server.getGameTime();
            PowerSample previous = stable.get(pos);
            int unpowered = powered ? 0 : previous == null ? 1
                    : previous.tick() == now ? previous.consecutive()
                    : previous.tick() == now - 1 ? previous.consecutive() + 1 : 1;
            if (unpowered >= 4) {
                latched.rearm(pos);
                stable.remove(pos);
                if (currentState.getValue(TRIGGERED))
                    level.setBlock(pos, currentState.setValue(TRIGGERED, false), 2);
                return;
            }
            stable.put(pos.immutable(), new PowerSample(now, unpowered));
            if (!currentState.getValue(TRIGGERED))
                level.setBlock(pos, currentState.setValue(TRIGGERED, true), 2);
            server.scheduleTick(pos, this, 1);
            return;
        }
        boolean triggered = currentState.getValue(TRIGGERED);

        if (powered == triggered) {
            return;
        }

        if (level instanceof ServerLevel server) {
            if (powered) {
                pending(server).add(pos.immutable());
                level.scheduleTick(pos, this, 1);
            } else pending(server).remove(pos);
        }

        level.setBlock(pos, currentState.setValue(TRIGGERED, powered), 2);
    }

    @Override
    protected void tick(BlockState state, ServerLevel level, BlockPos pos, RandomSource random) {
        if (com.maksimys.neeblocks.compat.SableShiftcoreSupport.isPlot(level, pos)) {
            pending(level).remove(pos);
            return;
        }
        if (ShiftcoreLandingData.get(level).contains(pos)) {
            updatePowerState(level, pos);
            return;
        }
        if (!level.hasNeighborSignal(pos)) {
            pending(level).remove(pos);
            updatePowerState(level, pos);
            return;
        }
        if (!pending(level).remove(pos) || !state.getValue(TRIGGERED)) {
            return;
        }

        FloataterStructure.Capture captured = FloataterStructure.scan(
                level, pos, state.getValue(FACING));

        if (captured == null) {
            NeeblocksMod.LOGGER.warn("Floatater at {}: capture failed; check log for size, unloaded chunks or incomplete pairs", pos);
            return;
        }
        if (captured.count() > FloataterStructure.MAX_CAPTURE_BLOCKS
                || captured.poweredFloataters() < 1) {
            NeeblocksMod.LOGGER.warn("Floatater at {}: invalid count={} / engines={}",
                    pos, captured.count(), captured.poweredFloataters());
            return;
        }
        if (!isSafeToMove(level, captured, state.getValue(FACING))) return;

        String conflict = FloataterConflictResolver.tryReserve(level, pos, state.getValue(FACING), captured);
        if (conflict != null) {
            NeeblocksMod.LOGGER.warn("Floatater at {} facing {}: launch refused: {}", pos, state.getValue(FACING), conflict);
            return;
        }

        // Capture supported inventories BEFORE creating the moving entity or touching
        // any block. Fail closed for unsupported/oversized/malformed Block Entities.
        Map<BlockPos, CompoundTag> snapshots = FloataterBlockEntitySupport.snapshot(
                level, pos, captured.blocks());
        if (snapshots == null) {
            NeeblocksMod.LOGGER.warn("Floatater at {}: Block Entity snapshot refused; see earlier warnings", pos);
            FloataterConflictResolver.release(level, pos);
            return;
        }

        // Do not leave a large painting partially unsupported when only a
        // fragment of its backing wall belongs to the moving construction.
        if (!com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport
                .canCapturePaintings(level, captured.blocks())
                || !com.maksimys.neeblocks.floatater.FloataterAttachedEntitySupport
                        .canCaptureAll(level, captured.blocks())) {
            FloataterConflictResolver.release(level, pos);
            return;
        }

        FloataterCarrierEntity carrier = new FloataterCarrierEntity(FloataterEntities.CARRIER.get(), level);
        carrier.initialize(pos, state.getValue(FACING), captured.blocks(),
                captured.poweredFloataters(), snapshots);
        if (!level.addFreshEntity(carrier)) {
            NeeblocksMod.LOGGER.warn("Floatater at {}: addFreshEntity rejected carrier with {} blocks", pos, captured.count());
            FloataterConflictResolver.release(level, pos);
            return;
        }

        // Stage 20.9.23.9: takeoff is a verified, reversible transaction.
        // The carrier already owns a durable snapshot, but it must NEVER start
        // moving if even one original cell could not be removed. On failure
        // it restores the touched sources and retires the carrier ONLY when
        // restoration was verified; otherwise it retains the cargo in safe stasis.
        if (!carrier.removeCapturedSourcesForTakeoff(level, captured.blocks())) {
            FloataterConflictResolver.release(level, pos);
        }
    }

    private static boolean isAttachedRedstone(BlockState state) {
        return state.is(Blocks.REDSTONE_WIRE) || state.is(Blocks.REDSTONE_TORCH)
                || state.is(Blocks.REDSTONE_WALL_TORCH) || state.is(Blocks.TORCH)
                || state.is(Blocks.WALL_TORCH) || state.is(Blocks.REPEATER)
                || state.is(Blocks.COMPARATOR);
    }

    /** Vaults and mob spawners are immovable obstacles, never cargo. */
    public static boolean isHardStopBlock(BlockState state) {
        return state.is(Blocks.VAULT) || state.is(Blocks.SPAWNER)
                || state.is(Blocks.TRIAL_SPAWNER)
                || state.is(Blocks.ANCIENT_DEBRIS)
                || state.is(Blocks.RESPAWN_ANCHOR);
    }

    /** Small vanilla decorations and plants often have DESTROY/BLOCK piston
     *  reactions despite being safe to transport as saved complete BlockStates.
     *  Only named vanilla types are admitted here: not a blanket exception for
     *  unknown mod blocks or arbitrary immovable machinery. */
    public static boolean isMovablePlantOrDecoration(BlockState state) {
        String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
        // Optional compatibility with correctly registered Spring to Life
        // blocks/backports. Vanilla 1.21.1 does not contain these three blocks;
        // listing an id here does NOT register or restore missing world blocks.
        if (id.equals("minecraft:leaf_litter") || id.equals("minecraft:bush")
                || id.equals("minecraft:firefly_bush")
                || id.equals("neeblocks:leaf_litter") || id.equals("neeblocks:bush")
                || id.equals("neeblocks:firefly_bush")) return true;
        if (!id.startsWith("minecraft:")) {
            // Reuse standard support geometry only for known vanilla-derived
            // decoration classes. Do not treat all modded machines as plants.
            if (!FloataterModdedBlockSupport.permitsReaction(state)) return false;
            return state.getFluidState().isEmpty()
                    && (state.getBlock() instanceof BushBlock
                            && (!state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                                || isMovableDoublePlant(state))
                        || state.getBlock() instanceof net.minecraft.world.level.block.CandleBlock
                        || state.getBlock() instanceof FlowerPotBlock);
        }
        // Keep the existing sapling behaviour: this plant expansion does
        // NOT change or broaden sapling handling.
        if (state.getBlock() instanceof AbstractBannerBlock
                || state.is(BlockTags.SAPLINGS)) return true;
        // A BushBlock is a vanilla plant (flowers, small grasses, mushrooms,
        // crops, dead bushes, etc.), not a broad exemption for modded blocks.
        // Fluid-only aquatic vegetation needs a separate water-safe system;
        // do not accidentally accept it as dry cargo.
        if (state.getBlock() instanceof BushBlock && state.getFluidState().isEmpty())
            return true;
        // Cacti have inset collision shapes, lily pads float on water,
        // and spore blossoms hang from above; all need explicit mount links.
        // Sugar cane has no solid collision face: capture the entire vertical
        // stalk via its support, like cactus, rather than treating it as an
        // unmovable obstacle. Vanilla support rules resume after landing.
        if (state.is(Blocks.SUGAR_CANE)) return true;
        if (state.is(Blocks.CACTUS) || state.is(Blocks.LILY_PAD)
                || state.is(Blocks.SEA_PICKLE) || state.is(Blocks.SPORE_BLOSSOM)
                || isMovableDoublePlant(state)) return true;
        String path = id.substring("minecraft:".length());
        if (path.equals("candle") || path.endsWith("_candle")
                || path.endsWith("_banner") || path.endsWith("_wall_banner")
                || path.endsWith("_sapling")
                || path.endsWith("_coral") || path.endsWith("_coral_fan")
                || path.endsWith("_coral_wall_fan")) return true;
        return state.is(Blocks.TWISTING_VINES) || state.is(Blocks.TWISTING_VINES_PLANT)
                || state.is(Blocks.WEEPING_VINES) || state.is(Blocks.WEEPING_VINES_PLANT)
                || state.is(Blocks.VINE)
                || state.is(Blocks.CHORUS_PLANT) || state.is(Blocks.CHORUS_FLOWER)
                || state.is(Blocks.POINTED_DRIPSTONE) || state.is(Blocks.FIRE)
                || state.is(Blocks.SCULK_CATALYST) || state.is(Blocks.SOUL_FIRE)
                || state.is(Blocks.SNOW) || state.is(Blocks.MOSS_CARPET)
                || state.is(Blocks.SMALL_AMETHYST_BUD)
                || state.is(Blocks.MEDIUM_AMETHYST_BUD)
                || state.is(Blocks.LARGE_AMETHYST_BUD)
                || state.is(Blocks.AMETHYST_CLUSTER)
                || state.is(Blocks.BIG_DRIPLEAF) || state.is(Blocks.BIG_DRIPLEAF_STEM)
                || state.is(Blocks.SMALL_DRIPLEAF)
                || state.is(Blocks.PINK_PETALS)
                || state.is(Blocks.SCAFFOLDING)
                || state.is(Blocks.BEEHIVE) || state.is(Blocks.BEE_NEST)
                || state.is(Blocks.BEACON) || state.is(Blocks.LODESTONE)
                || state.is(Blocks.PUMPKIN) || state.is(Blocks.CARVED_PUMPKIN)
                || state.is(Blocks.JACK_O_LANTERN) || state.is(Blocks.MELON)
                || state.is(Blocks.COBWEB)
                || state.is(Blocks.SCULK_SHRIEKER)
                || state.is(Blocks.SCULK_SENSOR)
                || state.is(Blocks.CALIBRATED_SCULK_SENSOR)
                || state.is(Blocks.SCULK_VEIN)
                || state.is(Blocks.BAMBOO_SAPLING)
                || state.is(Blocks.SHORT_GRASS) || state.is(Blocks.FERN)
                || state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN)
                || state.is(Blocks.HANGING_ROOTS)
                || state.is(Blocks.GLOW_LICHEN)
                || state.is(Blocks.CRIMSON_NYLIUM)
                || state.is(Blocks.WARPED_NYLIUM)
                || state.is(Blocks.CRIMSON_ROOTS)
                || state.is(Blocks.WARPED_ROOTS)
                || state.is(Blocks.NETHER_SPROUTS)
                || state.is(Blocks.MANGROVE_PROPAGULE)
                || state.is(Blocks.AZALEA) || state.is(Blocks.FLOWERING_AZALEA)
                || state.is(Blocks.CRIMSON_FUNGUS) || state.is(Blocks.WARPED_FUNGUS);
    }

    /** Only explicitly supported two-block plants are handled as an atomic pair.
     *  Do not infer a partner from every DOUBLE_BLOCK_HALF property: pitcher
     *  crops may be single-height at earlier growth stages. */
    public static boolean isMovableDoublePlant(BlockState state) {
        return state.hasProperty(BlockStateProperties.DOUBLE_BLOCK_HALF)
                && (state.is(Blocks.SMALL_DRIPLEAF)
                    || state.is(Blocks.TALL_GRASS) || state.is(Blocks.LARGE_FERN)
                    || state.is(Blocks.SUNFLOWER) || state.is(Blocks.LILAC)
                    || state.is(Blocks.ROSE_BUSH) || state.is(Blocks.PEONY)
                    || state.is(Blocks.PITCHER_PLANT)
                    || (FloataterModdedBlockSupport.isModded(state)
                        && FloataterModdedBlockSupport.permitsReaction(state)
                        && state.getBlock() instanceof net.minecraft.world.level.block.DoublePlantBlock));
    }

    /** Only the 13 named NEBLOCKS obsidian variants can bypass their vanilla
     *  BLOCK piston reaction. Vanilla minecraft:obsidian, crying obsidian and
     *  unknown modded obsidian remain subject to the original safety rules.
     *  These are STRUCTURAL cargo, never fragile decorations. */
    private static final Set<String> PORTABLE_OBSIDIAN_VARIANTS = Set.of(
            "neeblocks:polished_obsidian",
            "neeblocks:polished_obsidian_stairs",
            "neeblocks:polished_obsidian_slab",
            "neeblocks:polished_obsidian_wall",
            "neeblocks:obsidian_bricks",
            "neeblocks:obsidian_brick_stairs",
            "neeblocks:obsidian_brick_slab",
            "neeblocks:obsidian_brick_wall",
            "neeblocks:chiseled_obsidian_bricks",
            "neeblocks:cracked_obsidian_bricks",
            "neeblocks:cracked_obsidian_brick_stairs",
            "neeblocks:cracked_obsidian_brick_slab",
            "neeblocks:cracked_obsidian_brick_wall"
    );

    private static boolean isPortableObsidianVariant(BlockState state) {
        return PORTABLE_OBSIDIAN_VARIANTS.contains(
                BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString());
    }

    /** Small decorations and active portal cells use non-NORMAL piston reactions,
     *  but they are serialized as complete BlockStates by the carrier. */
    private static boolean isMovableSpecialBlock(BlockState state) {
        return isMovablePlantOrDecoration(state)
                || (FloataterModdedBlockSupport.isModded(state)
                    && FloataterModdedBlockSupport.permitsReaction(state)
                    && state.getBlock() instanceof net.minecraft.world.level.block.BaseRailBlock)
                || isPortableObsidianVariant(state)
                // Moss block is a full load-bearing cube. It must be restored
                // in the STRUCTURAL pass, not with fragile plants on top.
                || state.is(Blocks.MOSS_BLOCK) || state.is(Blocks.REINFORCED_DEEPSLATE)
                || state.is(Blocks.TRIPWIRE) || state.is(Blocks.TRIPWIRE_HOOK)
                || state.is(Blocks.DAYLIGHT_DETECTOR)
                || state.is(Blocks.RAIL) || state.is(Blocks.POWERED_RAIL)
                || state.is(Blocks.DETECTOR_RAIL) || state.is(Blocks.ACTIVATOR_RAIL)
                || state.getBlock() instanceof AnvilBlock
                || state.getBlock() instanceof GrindstoneBlock
                || state.getBlock() instanceof SignBlock
                || state.is(Blocks.BELL) || state.is(Blocks.CONDUIT)
                || state.getBlock() instanceof DoorBlock
                || state.getBlock() instanceof BedBlock
                || state.getBlock() instanceof LadderBlock
                || state.getBlock() instanceof StairBlock
                || state.getBlock() instanceof FenceGateBlock
                || state.is(Blocks.LANTERN) || state.is(Blocks.SOUL_LANTERN)
                || state.is(Blocks.ENCHANTING_TABLE)
                || state.is(Blocks.NETHER_PORTAL)
                || state.is(Blocks.END_ROD)
                || state.getBlock() instanceof FlowerPotBlock
                || state.getBlock() instanceof CropBlock
                || state.getBlock() instanceof NetherWartBlock
                || state.getBlock() instanceof LeavesBlock || state.is(Blocks.CANDLE)
                || state.is(Blocks.SKELETON_SKULL) || state.is(Blocks.WITHER_SKELETON_SKULL)
                || state.is(Blocks.ZOMBIE_HEAD) || state.is(Blocks.CREEPER_HEAD)
                || state.is(Blocks.DRAGON_HEAD) || state.is(Blocks.PLAYER_HEAD)
                || state.is(Blocks.PIGLIN_HEAD)
                || state.is(Blocks.SKELETON_WALL_SKULL)
                || state.is(Blocks.WITHER_SKELETON_WALL_SKULL)
                || state.is(Blocks.ZOMBIE_WALL_HEAD)
                || state.is(Blocks.CREEPER_WALL_HEAD)
                || state.is(Blocks.DRAGON_WALL_HEAD)
                || state.is(Blocks.PLAYER_WALL_HEAD)
                || state.is(Blocks.PIGLIN_WALL_HEAD);
    }

    /** Only a source-water cell or an actually waterlogged block is portable. */
    private static boolean isSafeCarriedFluid(BlockState state) {
        if (state.getFluidState().isEmpty()) return true;
        if (!state.getFluidState().isSource()) return false;
        return state.is(Blocks.WATER)
                || (state.hasProperty(BlockStateProperties.WATERLOGGED)
                    && state.getValue(BlockStateProperties.WATERLOGGED));
    }

    /** Keep the safeguards for inventories, hazardous fluids and extended pistons. */
    public static boolean isSafeToMove(ServerLevel level, FloataterStructure.Capture capture, Direction facing) {
        for (Map.Entry<BlockPos, BlockState> entry : capture.blocks().entrySet()) {
            BlockPos source = entry.getKey();
            BlockState current = entry.getValue();
            BlockEntity be = level.getBlockEntity(source);
            if (isHardStopBlock(current)
                    || FloataterModdedBlockSupport.optedOut(current)
                    || (current.hasBlockEntity() && be == null)
                    || (be != null && !FloataterBlockEntitySupport.supports(be))
                    || !isSafeCarriedFluid(current)
                    || (current.getPistonPushReaction() != PushReaction.NORMAL
                        && !(current.getBlock() instanceof LeverBlock)
                        && !(current.getBlock() instanceof ButtonBlock)
                        && !(current.getBlock() instanceof BasePressurePlateBlock)
                        && !isAttachedRedstone(current)
                        && !isMovableSpecialBlock(current)
                        && !(be == null && !current.hasBlockEntity()
                            && FloataterModdedBlockSupport.permitsReaction(current))
                        && !current.is(Blocks.WATER)
                        && !(be != null && FloataterBlockEntitySupport.supports(be)))
                    || (current.getDestroySpeed(level, source) < 0
                        && !current.is(Blocks.NETHER_PORTAL) 
                        && !current.is(Blocks.REINFORCED_DEEPSLATE))) {
                NeeblocksMod.LOGGER.warn(
                        "Floatater refused unsafe block {} at {} (reaction={}, fluid={}, BE={})",
                        current.getBlock(), source, current.getPistonPushReaction(),
                        !current.getFluidState().isEmpty(), be == null ? "none" : be.getType());
                return false;
            }
            // A lily pad is not self-supporting. Do not move it from open
            // water while silently leaving its source cell behind: that would
            // make it break or vanish immediately after landing.
            if (current.is(Blocks.LILY_PAD)) {
                BlockPos below = source.below();
                BlockState support = capture.blocks().get(below);
                if (support == null
                        || !(support.is(Blocks.WATER) || support.is(Blocks.FROSTED_ICE))) {
                    NeeblocksMod.LOGGER.warn(
                            "Floatater refused unsupported lily pad at {}: water/ice below {} is not cargo",
                            source, below);
                    return false;
                }
            }
            // Extended pistons have multi-block moving parts; this prototype
            // cannot serialize/restore them safely.
            if ((current.is(Blocks.PISTON) || current.is(Blocks.STICKY_PISTON))
                    && current.getValue(PistonBaseBlock.EXTENDED)) {
                NeeblocksMod.LOGGER.warn("Floatater refused extended piston at {}", source);
                return false;
            }

            BlockPos target = source.relative(facing);
            if (level.isOutsideBuildHeight(target) || !level.hasChunkAt(target)
                    || !level.getWorldBorder().isWithinBounds(target)) {
                NeeblocksMod.LOGGER.warn("Floatater refused destination {} from {}: outside build height={}, chunk loaded={}, within border={}",
                        target, source, level.isOutsideBuildHeight(target), level.hasChunkAt(target), level.getWorldBorder().isWithinBounds(target));
                return false;
            }
            // Overlap inside the same moving assembly is fine. The rest must be empty.
            if (!capture.blocks().containsKey(target) && !level.getBlockState(target).isAir()) {
                if (level.getBlockState(target).is(Blocks.WATER)) {
                    NeeblocksMod.LOGGER.warn("Floatater water obstacle at {}: {}", target,
                            FloataterStructure.describeUncapturedWater(level, target));
                }
                NeeblocksMod.LOGGER.warn(
                        "Floatater blocked at {} by {}; moving source={} ({}); capture chain={}",
                        target, level.getBlockState(target).getBlock(), source,
                        current.getBlock(), capture.describeCapturePath(source));
                return false;
            }
        }
        return true;
    }
}
