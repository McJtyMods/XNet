package mcjty.xnet.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import com.mojang.logging.LogUtils;
import mcjty.lib.tileentity.GenericTileEntity;
import mcjty.lib.typed.Key;
import mcjty.lib.typed.Type;
import mcjty.lib.typed.TypedMap;
import mcjty.rftoolsbase.api.compat.JEIRecipeAcceptor;
import mcjty.rftoolsbase.api.xnet.channels.IChannelType;
import mcjty.xnet.XNet;
import mcjty.xnet.apiimpl.energy.EnergyChannelType;
import mcjty.xnet.apiimpl.enums.InsExtMode;
import mcjty.xnet.apiimpl.items.ItemChannelType;
import mcjty.xnet.apiimpl.items.ItemConnectorSettings;
import mcjty.xnet.apiimpl.items.enums.StackMode;
import mcjty.xnet.modules.cables.CableColor;
import mcjty.xnet.modules.cables.CableModule;
import mcjty.xnet.modules.cables.blocks.GenericCableBlock;
import mcjty.xnet.modules.controller.ControllerModule;
import mcjty.xnet.modules.controller.blocks.TileEntityController;
import mcjty.xnet.modules.router.RouterModule;
import mcjty.xnet.modules.router.blocks.TileEntityRouter;
import mcjty.xnet.modules.wireless.WirelessRouterModule;
import mcjty.xnet.modules.wireless.blocks.TileEntityWirelessRouter;
import mcjty.xnet.setup.Config;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static mcjty.xnet.apiimpl.Constants.*;
import static mcjty.xnet.modules.controller.blocks.TileEntityController.*;

public final class TestSetupCommand {

    private static final BlockPos INPUT = new BlockPos(2, 1, 1);
    private static final BlockPos IRON_FURNACE = new BlockPos(3, 1, 3);
    private static final BlockPos COPPER_FURNACE = new BlockPos(5, 1, 3);
    private static final BlockPos SOURCE_CELL = new BlockPos(0, 0, 2);
    private static final BlockPos CRAFTER = new BlockPos(15, 1, 1);
    private static final BlockPos STORAGE = new BlockPos(17, 1, 1);
    private static final BlockPos RECEIVER_CELL = new BlockPos(16, 1, 3);
    private static final int SORT = 0;
    private static final int SEND_ITEMS = 1;
    private static final int RECEIVE_ITEMS = 0;
    private static final int STORE_PLANKS = 1;
    private static final int POWER = 2;

    private static final Item[] IRON = {Items.RAW_IRON, Items.IRON_ORE, Items.DEEPSLATE_IRON_ORE};
    private static final Item[] COPPER = {Items.RAW_COPPER, Items.COPPER_ORE, Items.DEEPSLATE_COPPER_ORE};
    private static final Item[] FUEL = {Items.COAL, Items.CHARCOAL};
    private static final Item[] FURNACE_INPUTS = {
            Items.RAW_IRON, Items.IRON_ORE, Items.DEEPSLATE_IRON_ORE,
            Items.RAW_COPPER, Items.COPPER_ORE, Items.DEEPSLATE_COPPER_ORE,
            Items.COAL, Items.CHARCOAL
    };

    private final ServerLevel level;
    private final Player player;
    private final BlockPos origin;
    private final List<BlockPos> placed = new ArrayList<>();

    private TestSetupCommand(CommandSourceStack source, BlockPos origin) {
        this.level = source.getLevel();
        this.player = source.getEntity() instanceof Player p ? p : null;
        this.origin = origin;
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal(XNet.MODID)
                .then(Commands.literal("testsetup")
                        .requires(source -> source.hasPermission(2))
                        .executes(context -> createAtPlayer(context.getSource()))
                        .then(Commands.argument("pos", BlockPosArgument.blockPos())
                                .executes(context -> create(context.getSource(), BlockPosArgument.getLoadedBlockPos(context, "pos"))))));
    }

    private static int createAtPlayer(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        return create(source.withLevel(player.serverLevel()), player.blockPosition());
    }

    private static int create(CommandSourceStack source, BlockPos origin) throws CommandSyntaxException {
        Block creativeCell = requiredBlock("rftoolspower:dimensionalcell_creative", "RFTools Power");
        Block receiverCell = requiredBlock("rftoolspower:dimensionalcell_simple", "RFTools Power");
        Block crafter = requiredBlock("rftoolsutility:crafter1", "RFTools Utility");
        if (Config.maxPublishedChannels.get() < 2) {
            throw failure("The XNet test setup needs at least two published channels per routing network.");
        }
        TestSetupCommand setup = new TestSetupCommand(source, origin);
        setup.checkSpace();
        try {
            setup.build(creativeCell, receiverCell, crafter);
        } catch (RuntimeException exception) {
            for (int i = setup.placed.size() - 1; i >= 0; i--) {
                setup.level.setBlockAndUpdate(setup.placed.get(i), Blocks.AIR.defaultBlockState());
            }
            LogUtils.getLogger().error("Failed to build XNet test setup at {}", origin, exception);
            throw failure("Failed to build the XNet test setup. See the server log for details.");
        }
        source.sendSuccess(() -> Component.literal("Created XNet test setup. Input chest at " + origin.offset(INPUT).toShortString()
                + " and output chest at " + origin.offset(STORAGE).toShortString()
                + ". Check the receiving power cell at " + origin.offset(RECEIVER_CELL).toShortString() + "."), true);
        return 1;
    }

    private static Block requiredBlock(String id, String mod) throws CommandSyntaxException {
        Block block = BuiltInRegistries.BLOCK.get(new ResourceLocation(id));
        if (block == Blocks.AIR) {
            throw failure("The XNet test setup requires " + mod + " (" + id + ").");
        }
        return block;
    }

    private void checkSpace() throws CommandSyntaxException {
        for (BlockPos pos : BlockPos.betweenClosed(origin.offset(-1, 0, 0), origin.offset(20, 3, 4))) {
            if (level.isOutsideBuildHeight(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.hasChunkAt(pos)) {
                throw failure("The XNet test setup needs loaded space inside the world at " + pos.toShortString() + ".");
            }
            if (!level.getBlockState(pos).isAir()) {
                throw failure("The XNet test setup needs clear space. A block occupies " + pos.toShortString() + ".");
            }
            if (pos.getY() == origin.getY() && level.getBlockState(pos.below()).getBlock() instanceof GenericCableBlock) {
                throw failure("The XNet test setup needs clearance from existing cables below " + pos.toShortString() + ".");
            }
        }
    }

    private static CommandSyntaxException failure(String message) {
        return new SimpleCommandExceptionType(Component.literal(message)).create();
    }

    private void build(Block creativeCell, Block receiverCell, Block crafterBlock) {
        ChestBlockEntity input = place(INPUT, Blocks.CHEST, ChestBlockEntity.class);
        place(STORAGE, Blocks.CHEST);
        place(IRON_FURNACE, Blocks.FURNACE);
        place(COPPER_FURNACE, Blocks.FURNACE);
        configureCrafter(place(CRAFTER, crafterBlock, GenericTileEntity.class));
        runCommand(place(RECEIVER_CELL, receiverCell, GenericTileEntity.class), "setInput", TypedMap.EMPTY);
        for (BlockPos power : List.of(SOURCE_CELL, new BlockPos(9, 0, 2), new BlockPos(11, 0, 2), new BlockPos(19, 0, 2))) {
            runCommand(place(power, creativeCell, GenericTileEntity.class), "setOutput", TypedMap.EMPTY);
        }

        for (int x = 1; x <= 6; x++) {
            cable(new BlockPos(x, 1, 2), CableColor.BLUE, x != 4);
        }
        cable(new BlockPos(1, 0, 2), CableColor.BLUE, true);
        for (BlockPos furnace : List.of(IRON_FURNACE, COPPER_FURNACE)) {
            cable(furnace.above().north(), CableColor.BLUE, false);
            cable(furnace.above(), CableColor.BLUE, true);
            cable(furnace.below().north(), CableColor.BLUE, false);
            cable(furnace.below(), CableColor.BLUE, true);
        }
        for (int x = 14; x <= 18; x++) {
            cable(new BlockPos(x, 1, 2), CableColor.GREEN, true);
        }

        TileEntityController sender = place(SOURCE_CELL.above(), ControllerModule.CONTROLLER.get(), TileEntityController.class);
        TileEntityController receiver = place(new BlockPos(19, 1, 2), ControllerModule.CONTROLLER.get(), TileEntityController.class);
        TileEntityRouter sourceRouter = wirelessLink(7, 8, 9);
        TileEntityRouter targetRouter = wirelessLink(13, 12, 11);

        IChannelType items = new ItemChannelType();
        IChannelType energy = new EnergyChannelType();
        channel(sender, SORT, items, "Sort furnace inputs");
        channel(sender, SEND_ITEMS, items, "Send goods");
        channel(sender, POWER, energy, "Send energy");
        channel(receiver, RECEIVE_ITEMS, items, "Receive goods");
        channel(receiver, STORE_PLANKS, items, "Store planks");
        channel(receiver, POWER, energy, "Receive energy");

        item(sender, SORT, INPUT, Direction.SOUTH, InsExtMode.EXT, 0, 0, false, FURNACE_INPUTS);
        item(sender, SORT, IRON_FURNACE, Direction.UP, InsExtMode.INS, 0, 0, false, IRON);
        item(sender, SORT, COPPER_FURNACE, Direction.UP, InsExtMode.INS, 0, 0, false, COPPER);
        for (BlockPos furnace : List.of(IRON_FURNACE, COPPER_FURNACE)) {
            item(sender, SORT, furnace, Direction.NORTH, InsExtMode.INS, 0, 1, false, FUEL);
            item(sender, SEND_ITEMS, furnace, Direction.DOWN, InsExtMode.EXT, 0, 0, false);
        }
        item(sender, SEND_ITEMS, INPUT, Direction.SOUTH, InsExtMode.EXT, 0, 0, true, FURNACE_INPUTS);
        item(receiver, RECEIVE_ITEMS, CRAFTER, Direction.SOUTH, InsExtMode.INS, 10, 0, false, Items.OAK_LOG);
        item(receiver, RECEIVE_ITEMS, STORAGE, Direction.SOUTH, InsExtMode.INS, 0, 0, true, Items.OAK_LOG);
        item(receiver, STORE_PLANKS, CRAFTER, Direction.SOUTH, InsExtMode.EXT, 0, 0, false, Items.OAK_PLANKS);
        item(receiver, STORE_PLANKS, STORAGE, Direction.SOUTH, InsExtMode.INS, 0, 0, false, Items.OAK_PLANKS);

        energy(sender, SOURCE_CELL, Direction.EAST, InsExtMode.EXT, 0, 500);
        energy(receiver, CRAFTER, Direction.SOUTH, InsExtMode.INS, 10, 100);
        energy(receiver, RECEIVER_CELL, Direction.NORTH, InsExtMode.INS, 0, 500);

        String linkId = UUID.randomUUID().toString();
        publish(sourceRouter, sender, SEND_ITEMS, "test-items-" + linkId);
        publish(targetRouter, receiver, RECEIVE_ITEMS, "test-items-" + linkId);
        publish(sourceRouter, sender, POWER, "test-energy-" + linkId);
        publish(targetRouter, receiver, POWER, "test-energy-" + linkId);

        input.setItem(0, new ItemStack(Items.RAW_IRON, 3));
        input.setItem(1, new ItemStack(Items.IRON_ORE));
        input.setItem(2, new ItemStack(Items.RAW_COPPER, 3));
        input.setItem(3, new ItemStack(Items.COPPER_ORE));
        input.setItem(4, new ItemStack(Items.COAL, 2));
        input.setItem(5, new ItemStack(Items.OAK_LOG, 4));
        input.setItem(6, new ItemStack(Items.DIAMOND, 3));
        input.setChanged();
    }

    private TileEntityRouter wirelessLink(int routerX, int connectorX, int wirelessX) {
        TileEntityRouter router = place(new BlockPos(routerX, 1, 2), RouterModule.ROUTER.get(), TileEntityRouter.class);
        BlockPos wireless = new BlockPos(wirelessX, 1, 2);
        place(wireless, WirelessRouterModule.WIRELESS_ROUTER.get(), TileEntityWirelessRouter.class).setPublicAccess(true);
        place(wireless.above(), WirelessRouterModule.ANTENNA_BASE.get());
        place(wireless.above(2), WirelessRouterModule.ANTENNA_DISH.get());
        cable(new BlockPos(connectorX, 1, 2), CableColor.ROUTING, true);
        return router;
    }

    private void configureCrafter(GenericTileEntity crafter) {
        runCommand(crafter, GenericTileEntity.COMMAND_SYNC_BINDING.name(),
                TypedMap.builder().put(new Key<>("selected", Type.INTEGER), 0).build());
        ((JEIRecipeAcceptor) crafter).setGridContents(List.of(new ItemStack(Items.OAK_PLANKS, 4), new ItemStack(Items.OAK_LOG)));
        runCommand(crafter, "crafter.apply", TypedMap.EMPTY);
    }

    private void channel(TileEntityController controller, int index, IChannelType type, String name) {
        runCommand(controller, CMD_CREATECHANNEL.name(), TypedMap.builder().put(PARAM_INDEX, index).put(PARAM_TYPE, type.getID()).build());
        runCommand(controller, CMD_UPDATECHANNEL.name(), TypedMap.builder().put(PARAM_CHANNEL, index)
                .put(new Key<>(TAG_ENABLED, Type.BOOLEAN), true)
                .put(new Key<>(TAG_NAME, Type.STRING), name).build());
    }

    private TypedMap.Builder endpoint(TileEntityController controller, int channel, BlockPos machine, Direction side) {
        TypedMap.Builder params = TypedMap.builder().put(PARAM_CHANNEL, channel).put(PARAM_POS, origin.offset(machine))
                .put(PARAM_SIDE, side.ordinal());
        runCommand(controller, CMD_CREATECONNECTOR.name(), params.build());
        return params;
    }

    private void item(TileEntityController controller, int channel, BlockPos machine, Direction side, InsExtMode mode,
                      int priority, int limit, boolean blacklist, Item... filter) {
        TypedMap.Builder params = endpoint(controller, channel, machine, side)
                .put(new Key<>(TAG_MODE, Type.INTEGER), mode.ordinal())
                .put(new Key<>(TAG_STACK, Type.INTEGER), StackMode.STACK.ordinal())
                .put(new Key<>(TAG_SPEED, Type.STRING), "10")
                .put(new Key<>(TAG_PRIORITY, Type.INTEGER), priority)
                .put(new Key<>(TAG_BLACKLIST, Type.BOOLEAN), blacklist);
        if (limit > 0) {
            params.put(new Key<>(TAG_COUNT, Type.INTEGER), limit);
        }
        for (int i = 0; i < ItemConnectorSettings.FILTER_SIZE; i++) {
            params.put(new Key<>(TAG_FLT + i, Type.ITEMSTACK), i < filter.length ? new ItemStack(filter[i]) : ItemStack.EMPTY);
        }
        runCommand(controller, CMD_UPDATECONNECTOR.name(), params.build());
    }

    private void energy(TileEntityController controller, BlockPos machine, Direction side, InsExtMode mode, int priority, int rate) {
        runCommand(controller, CMD_UPDATECONNECTOR.name(), endpoint(controller, POWER, machine, side)
                .put(new Key<>(TAG_MODE, Type.INTEGER), mode.ordinal())
                .put(new Key<>(TAG_PRIORITY, Type.INTEGER), priority)
                .put(new Key<>(TAG_RATE, Type.INTEGER), rate).build());
    }

    private void publish(TileEntityRouter router, TileEntityController controller, int channel, String name) {
        runCommand(router, TileEntityRouter.CMD_UPDATENAME.name(), TypedMap.builder()
                .put(TileEntityRouter.PARAM_POS, controller.getBlockPos())
                .put(TileEntityRouter.PARAM_CHANNEL, channel)
                .put(TileEntityRouter.PARAM_NAME, name).build());
    }

    private void runCommand(GenericTileEntity entity, String command, TypedMap params) {
        if (!entity.executeServerCommand(command, player, params)) {
            throw new IllegalStateException("Missing " + command + " on " + entity.getBlockPos());
        }
    }

    private void cable(BlockPos pos, CableColor color, boolean connector) {
        Block block = connector ? CableModule.CONNECTOR.get() : CableModule.NETCABLE.get();
        place(pos, block.defaultBlockState().setValue(GenericCableBlock.COLOR, color));
    }

    private <T> T place(BlockPos offset, Block block, Class<T> entityType) {
        place(offset, block);
        return entityType.cast(level.getBlockEntity(origin.offset(offset)));
    }

    private void place(BlockPos offset, Block block) {
        place(offset, block.defaultBlockState());
    }

    private void place(BlockPos offset, BlockState state) {
        BlockPos pos = origin.offset(offset);
        if (!level.setBlockAndUpdate(pos, state)) {
            throw new IllegalStateException("Could not place " + state + " at " + pos);
        }
        placed.add(pos);
        // Run placement hooks so XNet allocates its normal network and connector IDs.
        state.getBlock().setPlacedBy(level, pos, level.getBlockState(pos), player, ItemStack.EMPTY);
    }
}
