package com.maksimys.neeblocks.block;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.SlabBlock;

public class WhiteConcreteSlabBlock extends SlabBlock {
	public WhiteConcreteSlabBlock() {
		super(BlockBehaviour.Properties.of().mapColor(MapColor.SNOW).strength(1.8f).requiresCorrectToolForDrops().instrument(NoteBlockInstrument.BASEDRUM));
	}
}