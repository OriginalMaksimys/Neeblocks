package com.maksimys.neeblocks.floatater;

import com.maksimys.neeblocks.NeeblocksMod;
import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/** Optional source-level integration with Redstone Hands, without a hard dependency. */
final class FloataterFieldBridge {
    private static Method tickMethod,clearMethod;
    private static boolean checked;
    private FloataterFieldBridge(){}
    private static boolean available(){
        if(!checked){checked=true;
            if(ModList.get().isLoaded("redstonehands"))try{
                Class<?> api=Class.forName("com.maksimys.redstonehands.compat.MovingFieldBridge");
                tickMethod=api.getMethod("tick",ServerLevel.class,UUID.class,Vec3.class,Map.class,Map.class);
                clearMethod=api.getMethod("clear",ServerLevel.class,UUID.class);
            }catch(ReflectiveOperationException|LinkageError ex){NeeblocksMod.LOGGER.warn("Redstone Hands moving field bridge unavailable; update both mods",ex);}
        }
        return tickMethod!=null;
    }
    private static String kind(BlockState state){
        var id=BuiltInRegistries.BLOCK.getKey(state.getBlock());
        if(!id.getNamespace().equals("redstonehands"))return "";
        return switch(id.getPath()){case "gravity_block"->"gravity";case "levitation_block"->"levitation";default->"";};
    }
    static List<BlockPos> machines(Map<BlockPos,BlockState> states){
        if(!available())return List.of();
        return states.entrySet().stream().filter(e->!kind(e.getValue()).isEmpty()).map(Map.Entry::getKey).toList();
    }
    private record View(ServerLevel level,BlockPos anchor,Map<BlockPos,BlockState> states) implements BlockGetter {
        @Override public BlockState getBlockState(BlockPos p){
            BlockState carried=states.get(p); if(carried!=null)return carried;
            BlockPos world=anchor.offset(p);
            return level.hasChunkAt(world)&&!level.isOutsideBuildHeight(world)?level.getBlockState(world):Blocks.AIR.defaultBlockState();
        }
        @Override public BlockEntity getBlockEntity(BlockPos p){
            if(states.containsKey(p))return null;
            BlockPos world=anchor.offset(p);return level.hasChunkAt(world)&&!level.isOutsideBuildHeight(world)?level.getBlockEntity(world):null;
        }
        @Override public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}
        @Override public int getHeight(){return level.getHeight();}
        @Override public int getMinBuildHeight(){return level.getMinBuildHeight()-anchor.getY();}
    }
    private static int signal(View view,BlockPos p,Direction d,boolean gravity){
        try {
        BlockState s=view.getBlockState(p);
        if(gravity&&s.is(Blocks.JUKEBOX))return 0;
        if(s.is(Blocks.REDSTONE_WIRE))return s.getValue(BlockStateProperties.POWER);
        int power=s.getSignal(view,p,d);
        if(s.isRedstoneConductor(view,p))for(Direction from:Direction.values()){
            BlockPos source=p.relative(from);BlockState state=view.getBlockState(source);
            if(gravity&&state.is(Blocks.JUKEBOX))continue;
            power=Math.max(power,state.getDirectSignal(view,source,from));
            if(power>=15)break;
        }
        return power;
        } catch (RuntimeException incompatibleSignalProvider) { return 0; }
    }
    /** Directly mounted field lever, isolated from the engine and redstone network.
     * Ambiguous circuits keep the original stop semantics. */
    static boolean dedicatedLever(BlockPos lever,Map<BlockPos,BlockState> states,List<BlockPos> machines){
        if(machines==null||machines.stream().noneMatch(p->Math.abs(p.getX()-lever.getX())+Math.abs(p.getY()-lever.getY())+Math.abs(p.getZ()-lever.getZ())==1))return false;
        for(int x=-2;x<=2;x++)for(int y=-2;y<=2;y++)for(int z=-2;z<=2;z++){
            if(Math.abs(x)+Math.abs(y)+Math.abs(z)>2)continue;
            BlockState s=states.get(lever.offset(x,y,z));if(s==null)continue;
            if(s.getBlock() instanceof com.maksimys.neeblocks.block.ShiftcoreBlock || s.is(Blocks.REDSTONE_WIRE)
                    ||s.is(Blocks.REPEATER)||s.is(Blocks.COMPARATOR))return false;
        }
        return true;
    }
    static boolean tick(ServerLevel level,UUID carrier,Vec3 anchor,Map<BlockPos,BlockState> states,List<BlockPos> machines){
        if(machines.isEmpty()||!available())return false;
        View view=new View(level,BlockPos.containing(anchor.add(.5,.5,.5)),states);
        Map<BlockPos,Integer> gravity=new LinkedHashMap<>(),levitation=new LinkedHashMap<>();boolean changed=false;
        for(BlockPos p:machines){
            BlockState state=states.get(p);if(state==null)continue;String kind=kind(state);if(kind.isEmpty())continue;
            int power=0;
            for(Direction d:Direction.values())power=Math.max(power,signal(view,p.relative(d),d,kind.equals("gravity")));
            power=Math.min(15,power);
            if(state.hasProperty(BlockStateProperties.TRIGGERED)&&state.getValue(BlockStateProperties.TRIGGERED)!=(power>0)){
                states.put(p,state.setValue(BlockStateProperties.TRIGGERED,power>0));changed=true;
            }
            if(power>0)(kind.equals("gravity")?gravity:levitation).put(p,power);
        }
        try{tickMethod.invoke(null,level,carrier,anchor,gravity,levitation);}
        catch(ReflectiveOperationException|LinkageError ex){NeeblocksMod.LOGGER.error("Moving fields disabled after integration error",ex);clear(level,carrier);tickMethod=null;}
        return changed;
    }
    static void clear(ServerLevel level,UUID carrier){
        if(clearMethod==null)return;
        try{clearMethod.invoke(null,level,carrier);}catch(ReflectiveOperationException|LinkageError ex){NeeblocksMod.LOGGER.warn("Could not clear moving field immediately",ex);clearMethod=null;}
    }
}
