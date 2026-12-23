package com.maksimys.neeblocks.block;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.SlabBlock;

public class CrackedEndStoneBrickSlabBlock extends SlabBlock {
	public CrackedEndStoneBrickSlabBlock() {
		super(BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(3f, 9f).requiresCorrectToolForDrops().instrument(NoteBlockInstrument.BASEDRUM));
	}
}