package com.maksimys.neeblocks.block;

import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.WallBlock;

public class CrackedDarkPrismarineBrickWallBlock extends WallBlock {
	public CrackedDarkPrismarineBrickWallBlock() {
		super(BlockBehaviour.Properties.of().mapColor(MapColor.DIAMOND).strength(1.5f, 6f).requiresCorrectToolForDrops().instrument(NoteBlockInstrument.BASEDRUM).forceSolidOn());
	}
}