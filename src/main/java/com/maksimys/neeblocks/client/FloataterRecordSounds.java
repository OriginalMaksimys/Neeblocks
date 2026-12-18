package com.maksimys.neeblocks.client;

import com.maksimys.neeblocks.floatater.FloataterCarrierEntity;
import com.maksimys.neeblocks.floatater.FloataterMovingDecor;
import net.minecraft.world.level.block.state.BlockState;
import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.resources.sounds.AbstractTickableSoundInstance;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.client.event.ClientTickEvent;

/** One spatially distinct record sound per carried jukebox, not per engine. */
@EventBusSubscriber(modid="neeblocks",value=Dist.CLIENT)
public final class FloataterRecordSounds {
    private record Key(FloataterCarrierEntity carrier,BlockPos relative){}
    private record Playing(UUID serial,MovingSound sound){}
    private record Record(BlockPos relative,UUID serial,ResourceLocation sound){}
    private record Candle(BlockPos relative,BlockState state){}
    private record Cache(CompoundTag packed,List<Record> records,List<Candle> candles){}
    private static final Map<Key,Playing> PLAYING=new HashMap<>();
    private static final Map<FloataterCarrierEntity,Cache> CACHES=new IdentityHashMap<>();
    private static ClientLevel world;
    private static long visualTick;
    private FloataterRecordSounds(){}
    private static List<Record> records(FloataterCarrierEntity entity){
        CompoundTag packed=entity.getPackedBlocks();Cache old=CACHES.get(entity);
        if(old!=null&&old.packed()==packed)return old.records();
        var entries=packed.getList("Entries",Tag.TAG_COMPOUND);List<Record> result=new ArrayList<>();List<Candle> candles=new ArrayList<>();
        for(int i=0;i<entries.size();i++){
            var entry=entries.getCompound(i);
            var state=entry.getCompound("State");String id=state.getString("Name");var props=state.getCompound("Properties");
            if((id.endsWith(":candle")||id.endsWith("_candle"))&&props.getString("lit").equals("true")){
                BlockState candle = net.minecraft.nbt.NbtUtils.readBlockState(entity.level().registryAccess()
                        .lookupOrThrow(net.minecraft.core.registries.Registries.BLOCK),state);
                if (FloataterMovingDecor.isLitCandle(candle))
                    candles.add(new Candle(new BlockPos(entry.getInt("X"),entry.getInt("Y"),entry.getInt("Z")),candle));
            }
            if(!entry.hasUUID("RecordSerial"))continue;
            var sound=ResourceLocation.tryParse(entry.getString("RecordSound"));if(sound==null)continue;
            result.add(new Record(new BlockPos(entry.getInt("X"),entry.getInt("Y"),entry.getInt("Z")),entry.getUUID("RecordSerial"),sound));
        }
        CACHES.put(entity,new Cache(packed,List.copyOf(result),List.copyOf(candles)));return result;
    }
    @SubscribeEvent public static void tick(ClientTickEvent.Post event){
        Minecraft mc=Minecraft.getInstance();var manager=mc.getSoundManager();
        if(mc.level!=world){PLAYING.values().forEach(p->manager.stop(p.sound()));PLAYING.clear();CACHES.clear();world=mc.level;visualTick=0;}
        if(world==null)return;
        visualTick++;
        Set<Key> active=new HashSet<>();Set<FloataterCarrierEntity> seen=Collections.newSetFromMap(new IdentityHashMap<>());
        for(var raw:world.entitiesForRendering())if(raw instanceof FloataterCarrierEntity carrier&&!carrier.isRemoved()){
            seen.add(carrier);
            for(Record record:records(carrier)){
                Key key=new Key(carrier,record.relative());active.add(key);Playing old=PLAYING.get(key);
                if(old!=null&&old.serial().equals(record.serial()))continue;
                if(old!=null)manager.stop(old.sound());
                MovingSound sound=new MovingSound(carrier,record.relative(),record.sound());
                PLAYING.put(key,new Playing(record.serial(),sound));manager.play(sound);
            }
            if((visualTick+carrier.getId())%4==0&&mc.player!=null){
                var anchor=carrier.getSmoothRenderPosition(0);
                for(Candle candle:CACHES.get(carrier).candles()){
                    var base=anchor.add(candle.relative().getX(),candle.relative().getY(),candle.relative().getZ());
                    if(mc.player.position().distanceToSqr(base.add(.5,.5,.5))>32*32)continue;
                    FloataterMovingDecor.tickCandleVisual(world,candle.state(),base);
                }
            }
        }
        PLAYING.entrySet().removeIf(e->{if(active.contains(e.getKey()))return false;manager.stop(e.getValue().sound());return true;});
        CACHES.keySet().removeIf(c->!seen.contains(c));
    }
    private static final class MovingSound extends AbstractTickableSoundInstance {
        private final FloataterCarrierEntity carrier;private final BlockPos relative;
        MovingSound(FloataterCarrierEntity carrier,BlockPos relative,ResourceLocation id){
            super(SoundEvent.createVariableRangeEvent(id),SoundSource.RECORDS,RandomSource.create());
            this.carrier=carrier;this.relative=relative;this.volume=4;this.pitch=1;tick();
        }
        @Override public void tick(){
            if(carrier.isRemoved()){stop();return;}
            var anchor=carrier.getSmoothRenderPosition(0);
            x=anchor.x+relative.getX()+.5;y=anchor.y+relative.getY()+.5;z=anchor.z+relative.getZ()+.5;
        }
    }
}
