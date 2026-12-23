package com.maksimys.neeblocks.compat;

import com.maksimys.neeblocks.NeeblocksMod;
import com.maksimys.neeblocks.block.ShiftcoreBlock;
import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import java.lang.reflect.Method;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.ModList;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** A Shiftcore inside a Sable plot drives the existing rigid body. Never extract
 * its blocks into a second carrier, teleport it, or bypass Sable collisions. */
@EventBusSubscriber(modid="neeblocks")
public final class SableShiftcoreSupport {
    private SableShiftcoreSupport() {}
    private static final int DISCOVERY_INTERVAL=10;
    private static final double MAX_VELOCITY_CHANGE=1.5; // blocks/second per game tick
    private static final Map<ServerLevel,Map<UUID,Engines>> WORLDS=new WeakHashMap<>();
    private static boolean warned;
    private static final class Engines {
        final Set<BlockPos> positions=new HashSet<>();
        long discovered=Long.MIN_VALUE;
    }
    private record Api(Method container,Method inBounds,Method all,Method getPlot,Method id,
                       Method removed,Method plot,Method loaded,Method chunk,Method pose,Method normal,
                       Method paused,Method physics,Method handle,Method valid,Method velocity,Method addVelocity) {
        static Api load() throws ReflectiveOperationException {
            Class<?> c=Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
            Class<?> sc=Class.forName("dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer");
            Class<?> s=Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
            Class<?> ss=Class.forName("dev.ryanhcode.sable.sublevel.ServerSubLevel");
            Class<?> p=Class.forName("dev.ryanhcode.sable.sublevel.plot.LevelPlot");
            Class<?> h=Class.forName("dev.ryanhcode.sable.sublevel.plot.PlotChunkHolder");
            Class<?> pose=Class.forName("dev.ryanhcode.sable.companion.math.Pose3dc");
            Class<?> physics=Class.forName("dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem");
            Class<?> rigid=Class.forName("dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle");
            return new Api(c.getMethod("getContainer",ServerLevel.class),c.getMethod("inBounds",BlockPos.class),
                    c.getMethod("getAllSubLevels"),c.getMethod("getPlot",ChunkPos.class),s.getMethod("getUniqueId"),
                    s.getMethod("isRemoved"),s.getMethod("getPlot"),p.getMethod("getLoadedChunks"),h.getMethod("getChunk"),
                    s.getMethod("logicalPose"),pose.getMethod("transformNormal",Vector3d.class),physics.getMethod("getPaused"),
                    sc.getMethod("physicsSystem"),physics.getMethod("getPhysicsHandle",ss),rigid.getMethod("isValid"),
                    rigid.getMethod("getLinearVelocity",Vector3d.class),rigid.getMethod("addLinearAndAngularVelocity",Vector3dc.class,Vector3dc.class));
        }
    }
    private static final class OptionalApi {
        static final Api API=load();
        static Api load() {
            if(!ModList.get().isLoaded("sable"))return null;
            try{return Api.load();}catch(ReflectiveOperationException|LinkageError e){warn(e);return null;}
        }
    }
    private static void warn(Throwable e) {
        if(warned)return;warned=true;
        NeeblocksMod.LOGGER.warn("Shiftcore: Sable 2.0.6 adapter unavailable",e);
    }
    public static boolean isPlot(ServerLevel level,BlockPos pos) {
        if(!ModList.get().isLoaded("sable"))return false;
        // Resolve the minimal location API independently: failure of the drive
        // adapter must not cause normal Shiftcore to extract plot storage.
        try {
            Api a=OptionalApi.API;
            if(a!=null){Object c=a.container.invoke(null,level);return c==null || (boolean)a.inBounds.invoke(c,pos);}
            Class<?> c=Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
            Object container=c.getMethod("getContainer",ServerLevel.class).invoke(null,level);
            return container==null || (boolean)c.getMethod("inBounds",BlockPos.class).invoke(container,pos);
        } catch(ReflectiveOperationException|LinkageError e){warn(e);return true;} // fail closed
    }
    private static boolean engine(BlockState state){return state.getBlock() instanceof ShiftcoreBlock;}
    private static void discover(Api a,Object plot,Engines cache) throws ReflectiveOperationException {
        Set<BlockPos> found=new HashSet<>();
        for(Object h:(Collection<?>)a.loaded.invoke(plot)) {
            LevelChunk chunk=(LevelChunk)a.chunk.invoke(h);if(chunk==null)continue;
            LevelChunkSection[] sections=chunk.getSections();
            for(int i=0;i<sections.length;i++) {
                LevelChunkSection sec=sections[i];
                if(sec==null||sec.hasOnlyAir()||!sec.maybeHas(SableShiftcoreSupport::engine))continue;
                int by=chunk.getSectionYFromSectionIndex(i)*16;
                int bx=chunk.getPos().getMinBlockX(),bz=chunk.getPos().getMinBlockZ();
                for(int y=0;y<16;y++)for(int z=0;z<16;z++)for(int x=0;x<16;x++)
                    if(engine(sec.getBlockState(x,y,z)))found.add(new BlockPos(bx+x,by+y,bz+z));
            }
        }
        cache.positions.clear();cache.positions.addAll(found);
    }
    @SubscribeEvent
    public static void onLevelTick(LevelTickEvent.Post event) {
        if(!(event.getLevel() instanceof ServerLevel level)||!level.tickRateManager().runsNormally())return;
        Api a=OptionalApi.API;if(a==null)return;
        Map<UUID,Engines> caches=WORLDS.computeIfAbsent(level,k->new HashMap<>());
        Set<UUID> seen=new HashSet<>();long now=level.getGameTime();
        try {
            Object c=a.container.invoke(null,level);if(c==null)return;
            Object physics=a.physics.invoke(c);if(physics==null||(boolean)a.paused.invoke(physics))return;
            for(Object sub:(List<?>)a.all.invoke(c)) {
                if((boolean)a.removed.invoke(sub))continue;
                UUID id=(UUID)a.id.invoke(sub);seen.add(id);
                Engines cache=caches.computeIfAbsent(id,k->new Engines());Object plot=a.plot.invoke(sub);
                if(cache.discovered==Long.MIN_VALUE||now<cache.discovered||now-cache.discovered>=DISCOVERY_INTERVAL){discover(a,plot,cache);cache.discovered=now;}
                int[] counts=new int[Direction.values().length];
                for(Iterator<BlockPos> it=cache.positions.iterator();it.hasNext();) {
                    BlockPos p=it.next();
                    if(a.getPlot.invoke(c,new ChunkPos(p))!=plot){it.remove();continue;}
                    BlockState state=level.getBlockState(p);if(!engine(state)){it.remove();continue;}
                    boolean power=level.hasNeighborSignal(p);
                    if(state.getValue(ShiftcoreBlock.TRIGGERED)!=power)
                        level.setBlock(p,state.setValue(ShiftcoreBlock.TRIGGERED,power),Block.UPDATE_CLIENTS);
                    if(power)counts[state.getValue(ShiftcoreBlock.FACING).ordinal()]++;
                }
                Vector3d desired=new Vector3d();int active=0;
                for(Direction dir:Direction.values()) {
                    int n=counts[dir.ordinal()];if(n==0)continue;active+=n;
                    double v=20.0*FloataterCarrierEntity.speedForEngines(n);
                    desired.add(dir.getStepX()*v,dir.getStepY()*v,dir.getStepZ()*v);
                }
                if(active==0)continue; // unpowered body retains native Sable inertia/gravity
                double max=20.0*FloataterCarrierEntity.speedForEngines(active);
                if(desired.lengthSquared()>max*max)desired.normalize(max);
                desired=(Vector3d)a.normal.invoke(a.pose.invoke(sub),desired);
                Object handle=a.handle.invoke(physics,sub);
                if(handle==null||!(boolean)a.valid.invoke(handle))continue;
                Vector3d current=(Vector3d)a.velocity.invoke(handle,new Vector3d());
                Vector3d delta=new Vector3d(desired).sub(current);
                if(!delta.isFinite())continue;
                if(desired.lengthSquared()>1e-8) SableCarrierCollision.noteExternalTransport(level,id);
                if(delta.lengthSquared()>MAX_VELOCITY_CHANGE*MAX_VELOCITY_CHANGE)delta.normalize(MAX_VELOCITY_CHANGE);
                if(delta.lengthSquared()>1e-8)a.addVelocity.invoke(handle,delta,new Vector3d());
            }
            caches.keySet().retainAll(seen);
        }catch(ReflectiveOperationException|LinkageError e){warn(e);caches.clear();}
    }
}
