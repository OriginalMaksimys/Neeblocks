package com.maksimys.neeblocks.floatater;

import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

/** Operate on owned cargo snapshots, never on a temporary world block. */
public final class FloataterMovingDecor {
    private FloataterMovingDecor() {}
    static final String WAS_PLAYING = "NeeblocksFloataterJukeboxWasPlaying";
    static final String PLAY = "NeeblocksFloataterRecord";
    public static boolean supports(BlockState state) {
        return state.getBlock() instanceof CandleBlock || state.getBlock() instanceof SignBlock || state.is(Blocks.JUKEBOX);
    }
    public static boolean isLitCandle(BlockState state) {
        return state.getBlock() instanceof CandleBlock && state.getValue(CandleBlock.LIT);
    }
    private static Iterable<Vec3> wicks(BlockState state) {
        return ((com.maksimys.neeblocks.mixin.FloataterCandleAccessor) state.getBlock()).neeblocks$wickOffsets(state);
    }
    public static void tickCandleVisual(net.minecraft.world.level.Level level, BlockState state, Vec3 base) {
        if (!level.isClientSide || !isLitCandle(state)) return;
        for (Vec3 wick : wicks(state)) {
            Vec3 at = base.add(wick);
            level.addParticle(ParticleTypes.SMALL_FLAME,at.x,at.y,at.z,0,0,0);
            if (level.random.nextInt(5)==0) level.addParticle(ParticleTypes.SMOKE,at.x,at.y,at.z,0,.01,0);
        }
    }
    static boolean splashHits(BlockState state, Vec3 base, Vec3 impact) {
        for (Vec3 wick : wicks(state)) {
            Vec3 at=base.add(wick); double dx=at.x-impact.x,dz=at.z-impact.z;
            if (dx*dx+dz*dz<=2.25 && Math.abs(at.y-impact.y)<=1.0) return true;
        }
        return false;
    }
    static void extinguishEffects(ServerLevel level, BlockState state, Vec3 base) {
        for (Vec3 wick : wicks(state)) {
            Vec3 at=base.add(wick);
            level.sendParticles(ParticleTypes.SMOKE,at.x,at.y,at.z,1,0,0,0,0);
        }
        play(level,base.add(.5,.5,.5),SoundEvents.CANDLE_EXTINGUISH);
    }
    private static boolean candleAction(BlockState state, ItemStack held) {
        if (held.isEmpty() || held.is(ItemTags.SHOVELS)) return state.getValue(CandleBlock.LIT);
        if (held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE)) return CandleBlock.canLight(state);
        return held.is(state.getBlock().asItem()) && state.getValue(CandleBlock.CANDLES) < CandleBlock.MAX_CANDLES;
    }
    static boolean styleItem(ItemStack held) {
        return held.getItem() instanceof DyeItem || held.is(Items.GLOW_INK_SAC) || held.is(Items.INK_SAC) || held.is(Items.HONEYCOMB);
    }
    public static boolean canUse(BlockState state, net.minecraft.world.entity.player.Player player) {
        if (state.getBlock() instanceof CandleBlock) return candleAction(state, player.getMainHandItem()) || (!player.getOffhandItem().isEmpty() && candleAction(state, player.getOffhandItem()));
        if (state.is(Blocks.JUKEBOX)) return state.getValue(JukeboxBlock.HAS_RECORD)
                || JukeboxSong.fromStack(player.level().registryAccess(), player.getMainHandItem()).isPresent()
                || JukeboxSong.fromStack(player.level().registryAccess(), player.getOffhandItem()).isPresent();
        return state.getBlock() instanceof SignBlock;
    }
    static boolean use(FloataterCarrierEntity carrier, ServerLevel level, ServerPlayer player, BlockPos relative,
                       BlockState state, Map<BlockPos, BlockState> blocks, Map<BlockPos, CompoundTag> snapshots, Vec3 center) {
        ItemStack main = player.getMainHandItem(), off = player.getOffhandItem();
        InteractionHand hand = InteractionHand.MAIN_HAND;
        if (state.getBlock() instanceof CandleBlock) {
            if ((!candleAction(state, main) || main.isEmpty()) && !off.isEmpty() && candleAction(state, off)) hand = InteractionHand.OFF_HAND;
            ItemStack held = player.getItemInHand(hand);
            if (!candleAction(state, held)) return false;
            SoundEvent sound;
            BlockState next;
            if (held.isEmpty() || held.is(ItemTags.SHOVELS)) {
                next = state.setValue(CandleBlock.LIT, false);
                sound = SoundEvents.CANDLE_EXTINGUISH;
                extinguishEffects(level,state,center.subtract(.5,.5,.5));
            } else if (held.is(Items.FLINT_AND_STEEL) || held.is(Items.FIRE_CHARGE)) {
                next = state.setValue(CandleBlock.LIT, true);
                sound = held.is(Items.FLINT_AND_STEEL) ? SoundEvents.FLINTANDSTEEL_USE : SoundEvents.FIRECHARGE_USE;
            } else {
                next = state.setValue(CandleBlock.CANDLES, state.getValue(CandleBlock.CANDLES)+1);
                sound = SoundEvents.CANDLE_PLACE;
            }
            blocks.put(relative, next);
            if (!player.getAbilities().instabuild && !held.isEmpty()) {
                if (held.is(Items.FLINT_AND_STEEL) || held.is(ItemTags.SHOVELS)) held.hurtAndBreak(1, player,
                        hand == InteractionHand.MAIN_HAND ? EquipmentSlot.MAINHAND : EquipmentSlot.OFFHAND);
                else held.shrink(1);
            }
            if (sound != SoundEvents.CANDLE_EXTINGUISH) play(level, center, sound);
            return true;
        }
        CompoundTag data = snapshots.get(relative);
        if (data == null) return false; // never invent a missing block-entity snapshot
        if (state.is(Blocks.JUKEBOX)) {
            ItemStack existing = ItemStack.parseOptional(level.registryAccess(), data.getCompound(JukeboxBlockEntity.SONG_ITEM_TAG_ID));
            if (!existing.isEmpty()) {
                ItemEntity drop = new ItemEntity(level, center.x, center.y + 0.65, center.z, existing.copy());
                drop.setDefaultPickUpDelay();
                if (!level.addFreshEntity(drop)) return false;
                data.remove(JukeboxBlockEntity.SONG_ITEM_TAG_ID);
                data.remove(JukeboxBlockEntity.TICKS_SINCE_SONG_STARTED_TAG_ID);
                data.remove(PLAY); data.putBoolean(WAS_PLAYING, false);
                blocks.put(relative, state.setValue(JukeboxBlock.HAS_RECORD, false));
                return true;
            }
            var song = JukeboxSong.fromStack(level.registryAccess(), main);
            if (song.isEmpty()) { hand = InteractionHand.OFF_HAND; song = JukeboxSong.fromStack(level.registryAccess(), off); }
            if (song.isEmpty()) return false;
            ItemStack held = player.getItemInHand(hand);
            data.put(JukeboxBlockEntity.SONG_ITEM_TAG_ID, held.copyWithCount(1).save(level.registryAccess()));
            data.remove(JukeboxBlockEntity.TICKS_SINCE_SONG_STARTED_TAG_ID);
            startRecord(data, song.get().value());
            blocks.put(relative, state.setValue(JukeboxBlock.HAS_RECORD, true));
            if (!player.getAbilities().instabuild) held.shrink(1);
            return true;
        }
        if (state.getBlock() instanceof SignBlock block) {
            if (!styleItem(main) && styleItem(off)) hand = InteractionHand.OFF_HAND;
            ItemStack held = player.getItemInHand(hand);
            SignBlockEntity sign = detached(level, relative, state, data);
            if (sign == null) return false;
            if (sign.isWaxed()) { play(level, center, sign.getSignInteractionFailedSoundEvent()); return false; }
            if (carrier.signBusy(relative, player)) return false;
            Vec3 hit = block.getSignHitboxCenterPosition(state);
            Vec3 base = center.subtract(0.5, 0.5, 0.5).add(hit);
            float angle = (float)(net.minecraft.util.Mth.atan2(player.getZ()-base.z, player.getX()-base.x)*180/Math.PI)-90;
            boolean front = Math.abs(net.minecraft.util.Mth.wrapDegrees(block.getYRotationDegrees(state)-angle)) <= 90;
            if (styleItem(held)) {
                SignText text = sign.getText(front);
                SoundEvent sound = null;
                boolean wax = held.is(Items.HONEYCOMB);
                if (wax) {
                    data.putBoolean("is_waxed", true); sound = SoundEvents.HONEYCOMB_WAX_ON;
                } else if (text.hasMessage(player)) {
                    SignText changed = text;
                    if (held.getItem() instanceof DyeItem dye) {
                        if (text.getColor() != dye.getDyeColor()) {
                            changed = text.setColor(dye.getDyeColor()); sound = SoundEvents.DYE_USE;
                        }
                    } else {
                        boolean glow = held.is(Items.GLOW_INK_SAC);
                        if (text.hasGlowingText() != glow) {
                            changed = text.setHasGlowingText(glow); sound = glow ? SoundEvents.GLOW_INK_SAC_USE : SoundEvents.INK_SAC_USE;
                        }
                    }
                    if (sound != null && !writeText(level,data,front,changed)) sound = null;
                }
                if (sound != null) {
                    carrier.clearSignEdit(relative);
                    player.awardStat(net.minecraft.stats.Stats.ITEM_USED.get(held.getItem()));
                    level.gameEvent(net.minecraft.world.level.gameevent.GameEvent.BLOCK_CHANGE,center,
                            net.minecraft.world.level.gameevent.GameEvent.Context.of(player,state));
                    if (!player.getAbilities().instabuild) held.shrink(1);
                    play(level,center,sound);
                    if (wax) level.sendParticles(ParticleTypes.WAX_ON,center.x,center.y,center.z,10,.25,.25,.25,0);
                    return true;
                }
                // Same fallback as Redstone Hands: an ineffective applicator opens the editor.
            }
            if (editable(sign, front)) carrier.openSignEdit(player, relative, front, sign);
        }
        return false;
    }
    static SignBlockEntity detached(ServerLevel level, BlockPos pos, BlockState state, CompoundTag data) {
        if (!(state.getBlock() instanceof SignBlock block) || data == null
                || !(block.newBlockEntity(pos, state) instanceof SignBlockEntity sign)) return null;
        sign.loadWithComponents(data.copy(), level.registryAccess());
        return sign;
    }
    static boolean editable(SignBlockEntity sign, boolean front) {
        if (sign == null || sign.isWaxed()) return false;
        for (boolean filtered : new boolean[]{false,true}) for (var line : sign.getText(front).getMessages(filtered)) {
            if (line.getStyle().getClickEvent()!=null || !line.getSiblings().isEmpty()
                    || !(line.getContents() instanceof net.minecraft.network.chat.contents.PlainTextContents)) return false;
        }
        return true;
    }
    static boolean writeText(ServerLevel level, CompoundTag data, boolean front, SignText text) {
        var encoded = SignText.DIRECT_CODEC.encodeStart(level.registryAccess().createSerializationContext(NbtOps.INSTANCE),text).result();
        if (encoded.isEmpty()) return false;
        data.put(front ? "front_text" : "back_text", encoded.get()); return true;
    }
    static void startRecord(CompoundTag data, JukeboxSong song) {
        CompoundTag play = new CompoundTag();
        play.putUUID("Serial", UUID.randomUUID());
        play.putString("Sound", song.soundEvent().value().getLocation().toString());
        play.putInt("Remaining", song.lengthInTicks());
        data.put(PLAY, play); data.putBoolean(WAS_PLAYING, true);
    }
    static boolean tickRecords(ServerLevel level, Map<BlockPos, CompoundTag> snapshots) {
        boolean changed = false;
        for (CompoundTag data : snapshots.values()) {
            if (!data.contains(PLAY)) {
                if (!data.getBoolean(WAS_PLAYING)) continue;
                var song = JukeboxSong.fromStack(level.registryAccess(), ItemStack.parseOptional(level.registryAccess(),data.getCompound(JukeboxBlockEntity.SONG_ITEM_TAG_ID)));
                if (song.isPresent()) startRecord(data,song.get().value()); else data.putBoolean(WAS_PLAYING,false);
                changed = true; continue;
            }
            CompoundTag play = data.getCompound(PLAY);
            int left = play.getInt("Remaining")-1;
            if (left<=0) { data.remove(PLAY); data.putBoolean(WAS_PLAYING,false); data.remove(JukeboxBlockEntity.TICKS_SINCE_SONG_STARTED_TAG_ID); changed=true; }
            else play.putInt("Remaining",left);
        }
        return changed;
    }
    private static void play(ServerLevel level, Vec3 center, SoundEvent sound) {
        level.playSound(null,center.x,center.y,center.z,sound,SoundSource.BLOCKS,1F,1F);
    }
}
