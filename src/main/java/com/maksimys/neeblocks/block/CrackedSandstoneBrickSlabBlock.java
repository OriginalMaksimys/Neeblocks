package com.maksimys.neeblocks.block;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.SlabBlock;

public class CrackedSandstoneBrickSlabBlock extends SlabBlock {
	public CrackedSandstoneBrickSlabBlock() {
		super(BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(2f, 6f).requiresCorrectToolForDrops().instrument(NoteBlockInstrument.BASEDRUM));
	}
}