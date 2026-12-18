package com.maksimys.neeblocks.block;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.WallBlock;
import net.minecraft.world.level.block.SoundType;

public class BlueIceBrickWallBlock extends WallBlock {
	public BlueIceBrickWallBlock() {
		super(BlockBehaviour.Properties.of().mapColor(MapColor.ICE).sound(SoundType.GLASS).strength(2.8f).requiresCorrectToolForDrops().friction(0.989f).instrument(NoteBlockInstrument.BASEDRUM).forceSolidOn());
	}
}