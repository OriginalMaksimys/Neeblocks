package com.maksimys.neeblocks.snow;

import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

/** Selection of the exposed plant is separate from the snow occupying its cell. */
public final class SnowloggingMining {
    private SnowloggingMining() {}
    private static final double EPS = 0.00001;
    private record Target(BlockPos pos, Block block, boolean plant, long tick) {}
    // The logical client and integrated server have distinct Player instances.
    // Weak keys avoid retaining players after disconnects.
    private static final Map<Player, Target> ACTIVE = new WeakHashMap<>();
    private static final Map<Player, Target> PENDING = new WeakHashMap<>();

    public static VoxelShape exposed(VoxelShape original, int n) {
        if (n >= 8) return Shapes.empty();
        if (n <= 0) return original;
        return Shapes.join(original, Shapes.box(-1, n / 8.0, -1, 2, 2, 2), BooleanOp.AND);
    }
    public static VoxelShape plantShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext ctx) {
        int n = Snowlogging.layers(state);
        return n > 0 ? exposed(Snowlogging.withLayers(state, 0).getShape(level,pos,ctx), n)
                : state.getShape(level,pos,ctx);
    }
    public static boolean hitsPlant(BlockState state, BlockPos pos, BlockHitResult hit) {
        int n=Snowlogging.layers(state);
        return n>0 && n<8 && hit!=null && hit.getType()==HitResult.Type.BLOCK
                && hit.getBlockPos().equals(pos) && hit.getLocation().y > pos.getY()+n/8.0+EPS;
    }
    public static synchronized void select(Player player, BlockPos pos, boolean plant) {
        BlockState state=player.level().getBlockState(pos);
        if(Snowlogging.layers(state)>0)
            ACTIVE.put(player,new Target(pos.immutable(),state.getBlock(),plant,player.level().getGameTime()));
        else ACTIVE.remove(player);
    }
    public static synchronized boolean wantsPlant(Player player, BlockPos pos, BlockState state) {
        Target t=ACTIVE.get(player);
        return t!=null && t.plant && t.pos.equals(pos) && t.block==state.getBlock();
    }
    public static boolean minesPlant(Player player, BlockPos pos, BlockState state) {
        return Snowlogging.layers(state)>0 && Snowlogging.layers(state)<8 && wantsPlant(player,pos,state);
    }
    public static synchronized void clear(Player player, BlockPos pos) {
        Target t=ACTIVE.get(player);
        if(t!=null && (pos==null || t.pos.equals(pos))) ACTIVE.remove(player);
    }
    /** A hint is never a break request. Vanilla START/STOP and permission checks still apply. */
    public static void receiveHint(Player player, BlockPos pos, Vec3 point) {
        if (!Double.isFinite(point.x) || !Double.isFinite(point.y) || !Double.isFinite(point.z)) return;
        if (!player.level().hasChunkAt(pos) || !player.canInteractWithBlock(pos,1.0)) return;
        BlockState state=player.level().getBlockState(pos);
        int n=Snowlogging.layers(state);
        if(n==0) return;
        Vec3 eye=player.getEyePosition();
        double range=player.blockInteractionRange()+0.75;
        boolean plant=false;
        if(n<8 && point.y>pos.getY()+n/8.0+EPS && eye.distanceToSqr(point)<=range*range
                && point.x>=pos.getX()-0.5 && point.x<=pos.getX()+1.5
                && point.z>=pos.getZ()-0.5 && point.z<=pos.getZ()+1.5
                && point.y<=pos.getY()+2.0) {
            // Validate against the actual ray from the server eye, not a trusted client boolean.
            Vec3 end=point.add(point.subtract(eye).normalize().scale(0.06));
            BlockHitResult hit=player.level().clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
            plant=hitsPlant(state,pos,hit);
        }
        synchronized(SnowloggingMining.class) {
            PENDING.put(player,new Target(pos.immutable(),state.getBlock(),plant,player.level().getGameTime()));
        }
    }
    public static synchronized void beginServer(Player player, BlockPos pos) {
        Target hint=PENDING.remove(player);
        if(!player.level().hasChunkAt(pos) || !player.canInteractWithBlock(pos,1.0)) { ACTIVE.remove(player); return; }
        BlockState state=player.level().getBlockState(pos);
        long now=player.level().getGameTime();
        boolean plant=hint!=null && hint.pos.equals(pos) && hint.block==state.getBlock()
                && now>=hint.tick && now-hint.tick<=20 && hint.plant;
        select(player,pos,plant);
    }
}
