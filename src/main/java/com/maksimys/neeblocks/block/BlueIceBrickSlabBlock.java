package com.maksimys.neeblocks.block;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.SlabBlock;

public class BlueIceBrickSlabBlock extends SlabBlock {
	public BlueIceBrickSlabBlock() {
		super(BlockBehaviour.Properties.of().mapColor(MapColor.ICE).sound(SoundType.GLASS).strength(2.8f).requiresCorrectToolForDrops().friction(0.989f).instrument(NoteBlockInstrument.BASEDRUM));
	}
}