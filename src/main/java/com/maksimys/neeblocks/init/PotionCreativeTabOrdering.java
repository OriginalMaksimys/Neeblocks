package com.maksimys.neeblocks.init;

import com.maksimys.neeblocks.NeeblocksMod;
import net.minecraft.core.Holder;
import net.minecraft.core.component.DataComponents;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.alchemy.Potion;
import net.minecraft.world.item.alchemy.PotionContents;
import net.minecraft.world.item.alchemy.Potions;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;

import java.util.Collection;
import java.util.List;

/** Moves only our potion variants, keeping all other creative entries in order. */
@EventBusSubscriber(modid = NeeblocksMod.MODID)
public final class PotionCreativeTabOrdering {
    private PotionCreativeTabOrdering() {}

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void sortPotions(BuildCreativeModeTabContentsEvent event) {
        for (Item item : List.of(Items.POTION, Items.SPLASH_POTION, Items.LINGERING_POTION, Items.TIPPED_ARROW)) {
            // Some mods provide entries only in one of these sets. Treat them
            // separately so their visibility and exact stack data are preserved.
            sortEntries(event, event.getParentEntries(), CreativeModeTab.TabVisibility.PARENT_TAB_ONLY, item);
            sortEntries(event, event.getSearchEntries(), CreativeModeTab.TabVisibility.SEARCH_TAB_ONLY, item);
        }
    }

    private static void sortEntries(BuildCreativeModeTabContentsEvent event,
                                    Collection<ItemStack> entries,
                                    CreativeModeTab.TabVisibility visibility,
                                    Item item) {
        // Put both nausea variants directly after the last poison variant.
        ItemStack poisonTail = null;
        for (ItemStack entry : entries) {
            if (matches(entry, item, Potions.POISON)
                    || matches(entry, item, Potions.LONG_POISON)
                    || matches(entry, item, Potions.STRONG_POISON)) {
                poisonTail = entry;
            }
        }
        if (poisonTail != null) {
            for (Holder<Potion> potion : List.<Holder<Potion>>of(
                    NeeblocksPotions.NAUSEA, NeeblocksPotions.LONG_NAUSEA)) {
                ItemStack stack = find(entries, item, potion);
                if (stack != null) {
                    event.remove(stack, visibility);
                    event.insertAfter(poisonTail, stack, visibility);
                    poisonTail = stack;
                }
            }
        }

        // Put the wither family immediately before the first weakness variant.
        ItemStack weaknessHead = null;
        for (ItemStack entry : entries) {
            if (matches(entry, item, Potions.WEAKNESS) || matches(entry, item, Potions.LONG_WEAKNESS)) {
                weaknessHead = entry;
                break;
            }
        }
        if (weaknessHead != null) {
            for (Holder<Potion> potion : List.<Holder<Potion>>of(
                    NeeblocksPotions.WITHER, NeeblocksPotions.LONG_WITHER, NeeblocksPotions.STRONG_WITHER)) {
                ItemStack stack = find(entries, item, potion);
                if (stack != null) {
                    event.remove(stack, visibility);
                    event.insertBefore(weaknessHead, stack, visibility);
                }
            }
        }
    }

    private static ItemStack find(Collection<ItemStack> entries, Item item, Holder<Potion> potion) {
        for (ItemStack stack : entries) {
            if (matches(stack, item, potion)) {
                return stack;
            }
        }
        return null;
    }

    private static boolean matches(ItemStack stack, Item item, Holder<Potion> potion) {
        if (!stack.is(item)) {
            return false;
        }
        PotionContents contents = stack.get(DataComponents.POTION_CONTENTS);
        ResourceKey<Potion> key = potion.unwrapKey().orElse(null);
        return key != null && contents != null && contents.customEffects().isEmpty()
                && contents.potion().map(holder -> holder.is(key)).orElse(false);
    }
}
