package com.maksimys.neeblocks.floatater;

import com.maksimys.neeblocks.NeeblocksMod;
import java.util.*;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.fml.ModList;

/** Optional glue integration: explicit volumes, not a global sticky-block rule. */
public final class FloataterGlueSupport {
    private FloataterGlueSupport() {}
    private static final String SUPER = "com.simibubi.create.content.contraptions.glue.SuperGlueEntity";
    private static final String HONEY = "dev.simulated_team.simulated.content.entities.honey_glue.HoneyGlueEntity";
    public static boolean isGlue(Entity e) {
        String name = e.getClass().getName();
        return name.equals(SUPER) || name.equals(HONEY);
    }
    public static boolean enabled() {
        return ModList.get().isLoaded("create") || ModList.get().isLoaded("simulated");
    }
    private static List<Entity> loadedGlues(ServerLevel level) {
        List<Entity> result = new ArrayList<>();
        if (enabled()) for (Entity entity : level.getAllEntities())
            if (entity.isAlive() && isGlue(entity)) result.add(entity);
        return result;
    }
    public static List<Entity> withGlues(ServerLevel level, AABB region, List<Entity> nearby) {
        List<Entity> result = new ArrayList<>(nearby);
        Set<UUID> seen = new HashSet<>();
        for (Entity entity : nearby) seen.add(entity.getUUID());
        for (Entity glue : loadedGlues(level))
            if (glue.getBoundingBox().intersects(region) && seen.add(glue.getUUID())) result.add(glue);
        return result;
    }
    // Per-capture cache, with bounded volume enumeration and no forced chunk loads.
    public static final class Scan {
        private final ServerLevel level;
        private final boolean enabled = enabled();
        private List<Entity> loaded;
        private final Map<BlockPos, List<Entity>> sections = new HashMap<>();
        private final Set<UUID> expanded = new HashSet<>();
        private final Set<BlockPos> explicit = new HashSet<>();
        public boolean isExplicit(BlockPos pos) { return explicit.contains(pos); }
        public Scan(ServerLevel level) { this.level = level; }
        public boolean expand(BlockPos pos, Set<BlockPos> seen, Deque<BlockPos> queue,
                              Map<BlockPos,BlockPos> parents, Map<BlockPos,String> links) {
            if (!enabled) return true;
            BlockPos section = new BlockPos(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
            List<Entity> glues = sections.computeIfAbsent(section, s -> {
                int x=s.getX()*16, y=s.getY()*16, z=s.getZ()*16;
                if (loaded == null) loaded = loadedGlues(level);
                AABB region = new AABB(x,y,z,x+16,y+16,z+16);
                return loaded.stream().filter(e -> e.getBoundingBox().intersects(region)).toList();
            });
            for (Entity glue : glues) {
                AABB box=glue.getBoundingBox();
                if (!box.contains(Vec3.atCenterOf(pos)) || !expanded.add(glue.getUUID())) continue;
                int x0=(int)Math.ceil(box.minX-0.5), y0=(int)Math.ceil(box.minY-0.5), z0=(int)Math.ceil(box.minZ-0.5);
                int x1=(int)Math.ceil(box.maxX-0.5), y1=(int)Math.ceil(box.maxY-0.5), z1=(int)Math.ceil(box.maxZ-0.5);
                long volume=(long)(x1-x0)*(y1-y0)*(z1-z0);
                if (volume<=0 || volume>262144 || x1-x0>FloataterStructure.MAX_SPAN || y1-y0>FloataterStructure.MAX_SPAN || z1-z0>FloataterStructure.MAX_SPAN) {
                    NeeblocksMod.LOGGER.warn("Floatater refused oversized glue volume {} at {}",volume,pos); return false;
                }
                for(int y=y0;y<y1;y++)for(int z=z0;z<z1;z++)for(int x=x0;x<x1;x++) {
                    BlockPos next=new BlockPos(x,y,z);
                    if(level.isOutsideBuildHeight(next)||!level.hasChunkAt(next)||!level.getWorldBorder().isWithinBounds(next)) {
                        NeeblocksMod.LOGGER.warn("Floatater glue reaches unloaded/out-of-world position {}",next); return false;
                    }
                    if(level.getBlockState(next).isAir())continue;
                    boolean newlyExplicit=explicit.add(next);
                    if (!seen.add(next) && !newlyExplicit) continue;
                    if(seen.size()>FloataterStructure.MAX_CAPTURE_BLOCKS) return false;
                    parents.put(next,pos);links.put(next,"explicit glue");queue.addLast(next);
                }
            }
            return true;
        }
    }
    /** Never detach half of a glue volume or move glue that still covers foreign blocks. */
    public static boolean whollyCaptured(ServerLevel level, Entity glue, Map<BlockPos,BlockState> captured) {
        AABB box=glue.getBoundingBox();
        if(captured.keySet().stream().noneMatch(p->box.contains(Vec3.atCenterOf(p))))return false;
        int x0=(int)Math.ceil(box.minX-0.5), y0=(int)Math.ceil(box.minY-0.5), z0=(int)Math.ceil(box.minZ-0.5);
        int x1=(int)Math.ceil(box.maxX-0.5), y1=(int)Math.ceil(box.maxY-0.5), z1=(int)Math.ceil(box.maxZ-0.5);
        if((long)(x1-x0)*(y1-y0)*(z1-z0)>262144)return false;
        for(int y=y0;y<y1;y++)for(int z=z0;z<z1;z++)for(int x=x0;x<x1;x++) {
            BlockPos p=new BlockPos(x,y,z);
            if(level.isOutsideBuildHeight(p)||!level.hasChunkAt(p))return false;
            if(!level.getBlockState(p).isAir()&&!captured.containsKey(p))return false;
        }
        return true;
    }
    public static boolean intersectsCapture(Entity glue,Map<BlockPos,BlockState> captured) {
        return captured.keySet().stream().anyMatch(p->glue.getBoundingBox().contains(Vec3.atCenterOf(p)));
    }
    public static BlockPos support(Entity glue,Map<BlockPos,BlockState> captured) {
        return captured.keySet().stream().filter(p->glue.getBoundingBox().contains(Vec3.atCenterOf(p))).findFirst().orElse(null);
    }
    public static void saveBounds(Entity entity,CompoundTag record,Vec3 anchor) {
        AABB box=entity.getBoundingBox().move(-anchor.x,-anchor.y,-anchor.z);
        record.putDouble("GlueMinX",box.minX);record.putDouble("GlueMinY",box.minY);record.putDouble("GlueMinZ",box.minZ);
        record.putDouble("GlueMaxX",box.maxX);record.putDouble("GlueMaxY",box.maxY);record.putDouble("GlueMaxZ",box.maxZ);
    }
    private static AABB boundsAt(CompoundTag record,Vec3 anchor) {
        return new AABB(record.getDouble("GlueMinX"),record.getDouble("GlueMinY"),record.getDouble("GlueMinZ"),
                record.getDouble("GlueMaxX"),record.getDouble("GlueMaxY"),record.getDouble("GlueMaxZ")).move(anchor);
    }
    public static void move(Entity entity,CompoundTag record,Vec3 anchor,Vec3 dest) {
        FloataterAttachedEntitySupport.moveExactly(entity,dest);
        if(record.contains("GlueMinX"))entity.setBoundingBox(boundsAt(record,anchor));
    }
    public static void finishLanding(Entity entity,CompoundTag record,Vec3 anchor,Vec3 dest) {
        entity.setPos(dest.x,dest.y,dest.z);
        if(record.contains("GlueMinX"))entity.setBoundingBox(boundsAt(record,anchor));
        if(entity.getClass().getName().equals(HONEY)) {
            try { entity.getClass().getMethod("setBoundsAndSync",AABB.class).invoke(entity,entity.getBoundingBox()); }
            catch(ReflectiveOperationException | LinkageError e) { NeeblocksMod.LOGGER.warn("Floatater could not sync Honey Glue bounds at {}",dest,e); }
        }
    }
}
