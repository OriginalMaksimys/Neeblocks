package com.maksimys.neeblocks.block;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.SlabBlock;

public class PolishedNetherrackSlabBlock extends SlabBlock {
	public PolishedNetherrackSlabBlock() {
		super(BlockBehaviour.Properties.of().mapColor(MapColor.NETHER).sound(SoundType.NETHERRACK).strength(0.4f).requiresCorrectToolForDrops().instrument(NoteBlockInstrument.BASEDRUM));
	}
}