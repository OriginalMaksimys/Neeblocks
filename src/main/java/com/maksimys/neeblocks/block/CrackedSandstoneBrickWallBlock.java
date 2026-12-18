package com.maksimys.neeblocks.block;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.WallBlock;

public class CrackedSandstoneBrickWallBlock extends WallBlock {
	public CrackedSandstoneBrickWallBlock() {
		super(BlockBehaviour.Properties.of().mapColor(MapColor.SAND).strength(2f, 6f).requiresCorrectToolForDrops().instrument(NoteBlockInstrument.BASEDRUM).forceSolidOn());
	}
}