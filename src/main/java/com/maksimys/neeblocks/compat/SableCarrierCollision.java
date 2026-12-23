package com.maksimys.neeblocks.compat;

import com.maksimys.neeblocks.NeeblocksMod;
import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import java.lang.reflect.*;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.material.FluidState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3dc;

/** Server-only optional native Sable kinematic collider for the existing
 * Shiftcore cargo. No second block collection is created in world storage. */
public final class SableCarrierCollision {
    private static final long MAX_DENSE_VOLUME=524288L;
    private static boolean warned;
    private Registration registered;
    private Map<BlockPos,BlockState> refused;
    private record Api(Class<?> kin, Method physicsGet, Method pipelineGet, Method add, Method remove,
                       Method boundsFrom, Method boundsSet, Method massBuild, Method massGet, Method centerGet,
                       Constructor<?> floating) {
        static Api load() throws ReflectiveOperationException {
            Class<?> kin=Class.forName("dev.ryanhcode.sable.api.sublevel.KinematicContraption");
            Class<?> physics=Class.forName("dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem");
            Class<?> pipeline=Class.forName("dev.ryanhcode.sable.api.physics.PhysicsPipeline");
            Class<?> bounds=Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3i");
            Class<?> boundsInterface=Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3ic");
            Class<?> mass=Class.forName("dev.ryanhcode.sable.api.physics.mass.MassTracker");
            Class<?> floating=Class.forName("dev.ryanhcode.sable.physics.floating_block.FloatingClusterContainer");
            return new Api(kin,physics.getMethod("get",net.minecraft.world.level.Level.class),physics.getMethod("getPipeline"),
                    pipeline.getMethod("add",kin),pipeline.getMethod("remove",kin),bounds.getMethod("from",Iterable.class),
                    bounds.getMethod("set",boundsInterface),mass.getMethod("build",BlockGetter.class,boundsInterface),
                    mass.getMethod("getMass"),mass.getMethod("getCenterOfMass"),floating.getConstructor());
        }
    }
    private static final class OptionalApi {
        static final Api API=load();
        static Api load(){
            if(!ModList.get().isLoaded("sable"))return null;
            try{return Api.load();}catch(ReflectiveOperationException|LinkageError e){warn(e);return null;}
        }
    }
    private static void warn(Throwable e){
        if(warned)return;warned=true;
        NeeblocksMod.LOGGER.warn("Shiftcore: optional Sable kinematic collision adapter failed",e);
    }
    private record CargoView(Map<BlockPos,BlockState> states) implements BlockGetter {
        @Override public BlockState getBlockState(BlockPos p){return states.getOrDefault(p,Blocks.AIR.defaultBlockState());}
        @Override public BlockEntity getBlockEntity(BlockPos p){return null;}
        @Override public FluidState getFluidState(BlockPos p){return getBlockState(p).getFluidState();}
        @Override public int getHeight(){return 512;}
        @Override public int getMinBuildHeight(){return -256;}
    }
    private static final class Registration implements InvocationHandler {
        final Api api; final Object pipeline, bounds, mass, floating, proxy;
        final FloataterCarrierEntity carrier;
        final CargoView cargo;
        final Vector3d center;
        Vec3 previous, current;
        Registration(Api api,Object pipeline,FloataterCarrierEntity carrier,Map<BlockPos,BlockState> states,Vec3 previous,Vec3 current) throws ReflectiveOperationException {
            this.api=api;this.pipeline=pipeline;this.carrier=carrier;this.previous=previous;this.current=current;
            this.cargo=new CargoView(Map.copyOf(states));
            this.bounds=api.boundsFrom.invoke(null,cargo.states.keySet());
            this.mass=api.massBuild.invoke(null,cargo,bounds);
            this.center=new Vector3d((Vector3dc)api.centerGet.invoke(mass));
            double total=((Number)api.massGet.invoke(mass)).doubleValue();
            if(!Double.isFinite(total)||total<=0||!center.isFinite())throw new IllegalArgumentException("invalid kinematic cargo mass");
            this.floating=api.floating.newInstance();
            this.proxy=Proxy.newProxyInstance(api.kin.getClassLoader(),new Class<?>[]{api.kin},this);
        }
        @Override public Object invoke(Object proxy,Method method,Object[] args) throws Throwable {
            return switch(method.getName()) {
                case "hashCode" -> System.identityHashCode(proxy);
                case "equals" -> proxy==args[0];
                case "toString" -> "Neeblocks kinematic Shiftcore "+carrier.getUUID();
                case "sable$getLocalBounds" -> {api.boundsSet.invoke(args[0],bounds);yield null;}
                case "sable$blockGetter" -> cargo;
                case "sable$getMassTracker" -> mass;
                case "sable$getPosition" -> {
                    double t=args==null||args.length==0?1.0:((Number)args[0]).doubleValue();
                    Vec3 anchor=previous.lerp(current,t);
                    // Sable's pose uses center of mass as its rotation point,
                    // whereas Floatater's anchor is the corner of local cell 0.
                    yield new Vector3d(anchor.x+center.x,anchor.y+center.y,anchor.z+center.z);
                }
                case "sable$getOrientation" -> new Quaterniond();
                case "sable$liftProviders" -> Collections.emptyMap();
                case "sable$getFloatingClusterContainer" -> floating;
                case "sable$shouldCollide" -> true;
                case "sable$isValid" -> !carrier.isRemoved();
                default -> {if(method.isDefault())yield InvocationHandler.invokeDefault(proxy,method,args);throw new UnsupportedOperationException(method.toString());}
            };
        }
    }
    /** Called only on the owning server thread, after a carrier advances or waits. */
    public void update(FloataterCarrierEntity carrier,Map<BlockPos,BlockState> states,Vec3 previous,Vec3 current){
        Api a=OptionalApi.API;
        if(a==null||!(carrier.level() instanceof ServerLevel level))return;
        if(states.isEmpty()){clear();return;}
        if(registered!=null&&registered.cargo.states.equals(states)){
            registered.previous=previous;registered.current=current;
            carrySupported(level,carrier,previous,current);return;
        }
        if(refused!=null&&refused.equals(states))return;
        clear();
        if(volume(states)>MAX_DENSE_VOLUME){
            refused=Map.copyOf(states);
            NeeblocksMod.LOGGER.warn("Shiftcore {}: Sable collider skipped for very sparse/large cargo bounds",carrier.getUUID());return;
        }
        try {
            Object physics=a.physicsGet.invoke(null,level);if(physics==null)return;
            Object pipeline=a.pipelineGet.invoke(physics);if(pipeline==null)return;
            Registration next=new Registration(a,pipeline,carrier,states,previous,current);
            // Rapier may register its handle before finishing the upload. Always
            // remove that exact proxy if add() fails partway through.
            try{a.add.invoke(pipeline,next.proxy);}
            catch(ReflectiveOperationException|RuntimeException|LinkageError e){try{a.remove.invoke(pipeline,next.proxy);}catch(Exception|LinkageError ignored){}throw e;}
            registered=next;refused=null;
            carrySupported(level,carrier,previous,current);
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){refused=Map.copyOf(states);warn(e);}
    }
    // Native kinematic contacts remain authoritative. Add a bounded tangential
    // velocity correction for bodies resting on the deck; never teleport or pin.
    private record CarryApi(Method container, Method all, Method removed, Method bounds,
                            Method toAabb, Method physics, Method handle, Method valid,
                            Method velocity, Method addVelocity) {
        static CarryApi load() throws ReflectiveOperationException {
            Class<?> c=Class.forName("dev.ryanhcode.sable.api.sublevel.SubLevelContainer");
            Class<?> sc=Class.forName("dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer");
            Class<?> sub=Class.forName("dev.ryanhcode.sable.sublevel.SubLevel");
            Class<?> ss=Class.forName("dev.ryanhcode.sable.sublevel.ServerSubLevel");
            Class<?> bounds=Class.forName("dev.ryanhcode.sable.companion.math.BoundingBox3dc");
            Class<?> physics=Class.forName("dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem");
            Class<?> rigid=Class.forName("dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle");
            return new CarryApi(c.getMethod("getContainer",ServerLevel.class),sc.getMethod("getAllSubLevels"),
                    sub.getMethod("isRemoved"),sub.getMethod("boundingBox"),bounds.getMethod("toMojang"),
                    sc.getMethod("physicsSystem"),physics.getMethod("getPhysicsHandle",ss),rigid.getMethod("isValid"),
                    rigid.getMethod("getLinearVelocity",Vector3d.class),rigid.getMethod("addLinearAndAngularVelocity",Vector3dc.class,Vector3dc.class));
        }
    }
    private static final class OptionalCarry {
        static final CarryApi API=load();
        static CarryApi load(){try{return CarryApi.load();}catch(ReflectiveOperationException|LinkageError e){warn(e);return null;}}
    }
    // Optional Redstone Hands integration. No compile dependency; older
    // releases without this handoff continue to use ordinary Sable physics.
    private static final class OptionalFieldHandoff {
        static final Method NOTE=load();
        static Method load(){
            if(!ModList.get().isLoaded("redstonehands"))return null;
            try{return Class.forName("com.maksimys.redstonehands.compat.SablePhysicalFields")
                    .getMethod("noteExternalTransport",ServerLevel.class,UUID.class);}
            catch(ReflectiveOperationException|LinkageError e){return null;}
        }
    }
    static void noteExternalTransport(ServerLevel level,UUID id){
        Method method=OptionalFieldHandoff.NOTE;
        if(method!=null)try{method.invoke(null,level,id);}
        catch(ReflectiveOperationException|RuntimeException|LinkageError e){warn(e);}
    }
    private static final Map<ServerLevel,Map<UUID,Long>> ASSISTED=new WeakHashMap<>();
    private static void carrySupported(ServerLevel level,FloataterCarrierEntity carrier,Vec3 previous,Vec3 current) {
        Vec3 movement=current.subtract(previous);
        if(movement.lengthSqr()<1e-10)return;
        CarryApi a=OptionalCarry.API;if(a==null)return;
        try {
            Object c=a.container.invoke(null,level);if(c==null)return;
            Object physics=a.physics.invoke(c);if(physics==null)return;
            Map<UUID,Long> used=ASSISTED.computeIfAbsent(level,k->new HashMap<>());
            long now=level.getGameTime();used.values().removeIf(t->t!=now);
            for(Object sub:(List<?>)a.all.invoke(c)) {
                if((boolean)a.removed.invoke(sub))continue;
                net.minecraft.world.phys.AABB box=(net.minecraft.world.phys.AABB)a.toAabb.invoke(a.bounds.invoke(sub));
                if(!box.intersects(carrier.getBoundingBox().inflate(2.0)))continue;
                if(!carrier.hasSableDeckSupport(box,previous)&&!carrier.hasSableDeckSupport(box,current))continue;
                UUID id=(UUID)sub.getClass().getMethod("getUniqueId").invoke(sub);
                if(used.containsKey(id))continue;
                Object handle=a.handle.invoke(physics,sub);if(handle==null||!(boolean)a.valid.invoke(handle))continue;
                Vector3d velocity=(Vector3d)a.velocity.invoke(handle,new Vector3d());
                if(!velocity.isFinite())continue;
                noteExternalTransport(level,id);
                if(Math.abs(velocity.y-movement.y*20)>3.0)continue;
                // Match only the deck's movement axis. Preserve lateral sliding
                // and free rotation. Limit acceleration to avoid launching cargo.
                Vector3d correction=new Vector3d(
                    movement.x==0?0:movement.x*20-velocity.x,
                    movement.y<=0?0:Math.max(0,movement.y*20-velocity.y),
                    movement.z==0?0:movement.z*20-velocity.z);
                if(correction.lengthSquared()>2.25)correction.normalize(1.5);
                if(correction.lengthSquared()>1e-8){a.addVelocity.invoke(handle,correction,new Vector3d());used.put(id,now);}
            }
        }catch(ReflectiveOperationException|RuntimeException|LinkageError e){warn(e);}
    }
    public void clear(){
        Registration old=registered;registered=null;
        if(old==null)return;
        try{old.api.remove.invoke(old.pipeline,old.proxy);}catch(ReflectiveOperationException|RuntimeException|LinkageError e){warn(e);}
    }
    private static long volume(Map<BlockPos,BlockState> states){
        int x0=Integer.MAX_VALUE,y0=x0,z0=x0,x1=Integer.MIN_VALUE,y1=x1,z1=x1;
        for(BlockPos p:states.keySet()){
            x0=Math.min(x0,p.getX());y0=Math.min(y0,p.getY());z0=Math.min(z0,p.getZ());
            x1=Math.max(x1,p.getX());y1=Math.max(y1,p.getY());z1=Math.max(z1,p.getZ());
        }
        return ((long)x1-x0+1)*((long)y1-y0+1)*((long)z1-z0+1);
    }
}
