package mcjty.xnet.port;

import com.google.gson.JsonSyntaxException;
import io.netty.buffer.Unpooled;
import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import mcjty.lib.varia.JSonTools;
import mcjty.rftoolsbase.api.xnet.channels.IControllerContext;
import mcjty.rftoolsbase.api.xnet.channels.IConnectorSettings;
import mcjty.rftoolsbase.api.xnet.helper.AbstractConnectorSettings;
import mcjty.rftoolsbase.api.xnet.keys.ConsumerId;
import mcjty.rftoolsbase.api.xnet.keys.SidedConsumer;
import mcjty.rftoolsbase.api.xnet.keys.SidedPos;
import mcjty.rftoolsbase.modules.tablet.TabletModule;
import mcjty.rftoolsbase.modules.tablet.items.TabletItem;
import mcjty.rftoolsbase.modules.tablet.items.TabletItemHandler;
import mcjty.xnet.XNet;
import mcjty.xnet.apiimpl.enums.ChannelMode;
import mcjty.xnet.apiimpl.enums.InsExtMode;
import mcjty.xnet.apiimpl.fluids.FluidChannelSettings;
import mcjty.xnet.apiimpl.fluids.FluidConnectorSettings;
import mcjty.xnet.apiimpl.items.ItemChannelSettings;
import mcjty.xnet.apiimpl.items.ItemConnectorSettings;
import mcjty.xnet.apiimpl.items.enums.StackMode;
import mcjty.xnet.client.ConnectorClientInfo;
import mcjty.xnet.client.ConnectorInfo;
import mcjty.xnet.modules.cables.CableColor;
import mcjty.xnet.modules.cables.CableModule;
import mcjty.xnet.modules.cables.blocks.ConnectorBlock;
import mcjty.xnet.modules.cables.blocks.ConnectorTileEntity;
import mcjty.xnet.modules.cables.blocks.GenericCableBlock;
import mcjty.xnet.modules.controller.ControllerModule;
import mcjty.xnet.modules.controller.blocks.TileEntityController;
import mcjty.xnet.modules.various.VariousModule;
import mcjty.xnet.multiblock.XNetBlobData;
import mcjty.xnet.utils.FilterDataLimits;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.component.DataComponents;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.resources.RegistryOps;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BarrelBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.FurnaceBlockEntity;
import net.minecraft.world.level.block.state.properties.AttachFace;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.BlockEvent.NeighborNotifyEvent;
import net.neoforged.neoforge.network.connection.ConnectionType;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.fluid.FluidResource;
import net.neoforged.neoforge.transfer.fluid.FluidStacksResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemStacksResourceHandler;
import net.neoforged.neoforge.transfer.transaction.Transaction;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import static mcjty.xnet.apiimpl.Constants.TAG_COUNT;
import static mcjty.xnet.apiimpl.Constants.TAG_EXTRACT_AMOUNT;
import static mcjty.xnet.apiimpl.Constants.TAG_FACING;
import static mcjty.xnet.apiimpl.Constants.TAG_FLT;
import static mcjty.xnet.apiimpl.Constants.TAG_MODE;
import static mcjty.xnet.apiimpl.Constants.TAG_PRIORITY;
import static mcjty.xnet.apiimpl.Constants.TAG_SPEED;
import static mcjty.xnet.apiimpl.Constants.TAG_STACK;

/** Exercise production channel code with real NeoForge handlers and loaded block capabilities. */
public final class PortGameTests {
    static final Map<BlockEntity, ResourceHandler<FluidResource>> tanks = new IdentityHashMap<>();

    public static void connectorSettings(GameTestHelper test) {
        var items = new ItemConnectorSettings(AbstractConnectorSettings.DEFAULT_SETTINGS, Direction.NORTH);
        var fluids = new FluidConnectorSettings(Direction.NORTH);
        for (IConnectorSettings settings : List.of(items, fluids)) {
            var json = settings.writeToJson();
            settings.readFromJson(json);
            json.addProperty(TAG_SPEED, 0);
            expectInvalidSettings(() -> settings.readFromJson(json));
        }

        var ops = test.getLevel().registryAccess().createSerializationContext(NbtOps.INSTANCE);
        var itemCodec = ItemConnectorSettings.CODEC.codec();
        var fluidCodec = FluidConnectorSettings.CODEC.codec();
        var oldItems = (CompoundTag) itemCodec.encodeStart(ops, items).getOrThrow();
        var oldFluids = (CompoundTag) fluidCodec.encodeStart(ops, fluids).getOrThrow();
        oldItems.putInt(TAG_SPEED, 0);
        oldFluids.putInt(TAG_SPEED, 0);
        test.assertTrue(itemCodec.parse(ops, oldItems).getOrThrow().getSpeed() > 0, "Invalid saved item speed");
        test.assertTrue(fluidCodec.parse(ops, oldFluids).getOrThrow().getSpeed() > 0, "Invalid saved fluid speed");

        ItemStack filter = new ItemStack(Items.STONE);
        var json = items.writeToJson();
        json.add(TAG_FLT + 0, JSonTools.itemStackToJson(filter));
        items.readFromJson(json);
        test.assertTrue(FilterDataLimits.acceptsUpdate(test.getLevel(), List.of(filter)), "Rejected ordinary filter");
        CompoundTag tag = new CompoundTag();
        for (int i = 0; i < 33; i++) {
            CompoundTag parent = new CompoundTag();
            parent.put("child", tag);
            tag = parent;
        }
        filter.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        json.add(TAG_FLT + 0, JSonTools.itemStackToJson(filter));
        expectInvalidSettings(() -> items.readFromJson(json));
        test.assertTrue(!FilterDataLimits.acceptsUpdate(test.getLevel(), List.of(filter)), "Accepted deep filter");
        test.succeed();
    }

    private static void expectInvalidSettings(Runnable paste) {
        try {
            paste.run();
        } catch (JsonSyntaxException expected) {
            return;
        }
        throw new AssertionError("Invalid connector settings were accepted");
    }

    public static void partialItemTransfer(GameTestHelper test) {
        itemTransfer(test, false);
    }

    public static void refusedItemExtraction(GameTestHelper test) {
        itemTransfer(test, true);
    }

    public static void roundRobinRejectedDestinations(GameTestHelper test) {
        roundRobinItems(test, true, new int[]{0, 0, 96, 96});
    }

    public static void roundRobinPartialInsert(GameTestHelper test) {
        roundRobinItems(test, false, new int[]{8, 8, 0, 0});
    }

    public static void sidedItemConnectorDiscovery(GameTestHelper test) {
        var target = new BlockPos(2, 2, 2);
        var connector = target.below();
        var wrongSide = target.above();
        test.setBlock(target, Blocks.ENCHANTING_TABLE);
        test.setBlock(connector, CableModule.CONNECTOR.get());
        test.setBlock(wrongSide, CableModule.CONNECTOR.get());

        var level = test.getLevel();
        var connectorPos = test.absolutePos(connector);
        test.assertTrue(ConnectorBlock.isConnectable(level, connectorPos, Direction.UP),
                "Connector did not discover an inventory exposed only on the adjacent face");
        test.assertTrue(!ConnectorBlock.isConnectable(level, test.absolutePos(wrongSide), Direction.DOWN),
                "Connector discovered the inventory from an unsupported face");

        var connectorEntity = test.getBlockEntity(connector, ConnectorTileEntity.class);
        connectorEntity.setEnabled(Direction.UP, false);
        test.assertTrue(!ConnectorBlock.isConnectable(level, connectorPos, Direction.UP),
                "Connector discovered the inventory through a disabled side");
        connectorEntity.setEnabled(Direction.UP, true);
        test.assertTrue(ConnectorBlock.isConnectable(level, connectorPos, Direction.UP),
                "Re-enabling the connector side did not restore the connection");
        test.succeed();
    }

    public static void droppedConnectorKeepsItsOwnId(GameTestHelper test) {
        var level = test.getLevel();
        var pos = test.absolutePos(new BlockPos(2, 1, 2)).atY(-40);
        var origin = Vec3.atCenterOf(pos);
        var neighbor = new BlockPos((int) origin.x, (int) origin.y, (int) origin.z);
        var duplicate = pos.south(2);
        var connector = CableModule.CONNECTOR.get();
        var state = connector.defaultBlockState();
        var blob = XNetBlobData.get(level).getWorldBlob(level);

        try {
            level.setBlockAndUpdate(neighbor, state);
            connector.createCableSegment(level, neighbor, ItemStack.EMPTY);
            var neighborId = blob.getConsumerAt(neighbor);
            level.setBlockAndUpdate(pos, state);
            connector.createCableSegment(level, pos, ItemStack.EMPTY);
            var originalId = blob.getConsumerAt(pos);

            var drops = Block.getDrops(state, level, pos, level.getBlockEntity(pos));
            test.assertTrue(drops.size() == 1, "The connector did not drop exactly one item");
            var drop = drops.getFirst();
            var data = drop.get(CableModule.ITEM_CABLE_ITEM_DATA);
            test.assertTrue(data != null && originalId.equals(data.id()), "The drop took the neighbor's connector ID");

            level.removeBlock(pos, false);
            level.setBlockAndUpdate(pos, state);
            connector.setPlacedBy(level, pos, state, null, drop);
            test.assertTrue(pos.equals(blob.getConsumerPosition(originalId)), "The dropped connector lost its ID when placed again");
            test.assertTrue(neighbor.equals(blob.getConsumerPosition(neighborId)), "The dropped connector interfered with the neighbor's ID");

            level.setBlockAndUpdate(duplicate, state);
            connector.createCableSegment(level, duplicate, drop.copy());
            var duplicateId = blob.getConsumerAt(duplicate);
            test.assertTrue(duplicateId != null && !originalId.equals(duplicateId), "Two placed connectors share the same ID");
            test.assertTrue(pos.equals(blob.getConsumerPosition(originalId)), "The duplicate item took over the original connector's ID");
            test.assertTrue(duplicate.equals(blob.getConsumerPosition(duplicateId)), "The second connector did not get its own position");
            test.succeed();
        } finally {
            level.removeBlock(pos, false);
            level.removeBlock(neighbor, false);
            level.removeBlock(duplicate, false);
        }
    }

    public static void cablesPlacedWithoutItemsJoinTheNetwork(GameTestHelper test) {
        findChestsAcrossChunkBorder(test, false);
    }

    public static void chunkLoadRestoresMissingCableSegments(GameTestHelper test) {
        findChestsAcrossChunkBorder(test, true);
    }

    private static void findChestsAcrossChunkBorder(GameTestHelper test, boolean recoverOnLoad) {
        var level = test.getLevel();
        var anchor = test.absolutePos(BlockPos.ZERO);
        var controllerPos = new BlockPos((anchor.getX() & ~15) + 12, recoverOnLoad ? -35 : -37, anchor.getZ());
        var near = controllerPos.east();
        var far = controllerPos.east(8);
        var nearChunk = level.getChunkAt(near);
        var farChunk = level.getChunkAt(far);
        var controllerBlock = ControllerModule.CONTROLLER.block().get();
        var connector = CableModule.CONNECTOR.get().defaultBlockState().setValue(GenericCableBlock.COLOR, CableColor.RED);
        var cable = CableModule.NETCABLE.get().defaultBlockState().setValue(GenericCableBlock.COLOR, CableColor.RED);
        int flags = recoverOnLoad ? Block.UPDATE_CLIENTS | Block.UPDATE_SKIP_ON_PLACE : Block.UPDATE_ALL;

        level.setBlockAndUpdate(controllerPos, controllerBlock.defaultBlockState());
        level.setBlockAndUpdate(near.south(), Blocks.CHEST.defaultBlockState());
        level.setBlockAndUpdate(far.south(), Blocks.CHEST.defaultBlockState());
        for (int i = 1; i <= 8; i++) {
            level.setBlock(controllerPos.east(i), i == 1 || i == 8 ? connector : cable, flags);
        }

        if (recoverOnLoad) {
            var blob = XNetBlobData.get(level).getWorldBlob(level);
            test.assertTrue(blob.getConsumerAt(far) == null, "The far connector should be missing before chunk recovery");
            XNetBlobData.onChunkLoad(level, nearChunk);
            XNetBlobData.onChunkLoad(level, farChunk);
        }

        test.runAfterDelay(3, () -> {
            try {
                var controller = (TileEntityController) level.getBlockEntity(controllerPos);
                var connected = controller.getConnectedBlockPositions();
                test.assertTrue(connected.contains(new SidedPos(near.south(), Direction.NORTH)), "The nearby chest is missing");
                test.assertTrue(connected.contains(new SidedPos(far.south(), Direction.NORTH)), "The chest across the chunk border is missing");
                var blob = XNetBlobData.get(level).getWorldBlob(level);
                var network = controller.getNetworkId();
                int version = blob.getNetworkVersion(network);
                var nearId = blob.getConsumerAt(near);
                var farId = blob.getConsumerAt(far);
                XNetBlobData.onChunkLoad(level, nearChunk);
                XNetBlobData.onChunkLoad(level, farChunk);
                XNetBlobData.registerPendingCables(level);
                test.assertTrue(network.equals(controller.getNetworkId()), "Chunk recovery replaced the Controller's network ID");
                test.assertTrue(version == blob.getNetworkVersion(network), "Healthy chunks triggered a network rebuild");
                test.assertTrue(nearId.equals(blob.getConsumerAt(near)) && farId.equals(blob.getConsumerAt(far)),
                        "Chunk recovery replaced existing connector IDs");
                test.succeed();
            } finally {
                level.removeBlock(controllerPos, false);
                for (int i = 1; i <= 8; i++) {
                    level.removeBlock(controllerPos.east(i), false);
                }
                level.removeBlock(near.south(), false);
                level.removeBlock(far.south(), false);
            }
        });
    }

    public static void basicItemConnectorFace(GameTestHelper test) {
        sidedItemTransfer(test, false, "north", 1);
    }

    public static void advancedItemConnectorDefaultFace(GameTestHelper test) {
        sidedItemTransfer(test, true, null, 1);
    }

    public static void advancedItemConnectorOverride(GameTestHelper test) {
        sidedItemTransfer(test, true, "north", 0);
    }

    private static void sidedItemTransfer(GameTestHelper test, boolean advanced, String override, int expected) {
        var sourcePos = new BlockPos(2, 2, 2);
        var destinationPos = new BlockPos(4, 2, 2);
        test.setBlock(sourcePos.below(), advanced ? CableModule.ADVANCED_CONNECTOR.get() : CableModule.CONNECTOR.get());
        test.setBlock(destinationPos.above(), CableModule.CONNECTOR.get());
        test.setBlock(sourcePos, Blocks.FURNACE);
        test.setBlock(destinationPos, Blocks.FURNACE);
        var source = test.getBlockEntity(sourcePos, FurnaceBlockEntity.class);
        var destination = test.getBlockEntity(destinationPos, FurnaceBlockEntity.class);
        source.setItem(2, new ItemStack(Items.IRON_INGOT));

        var sourceId = new SidedConsumer(new ConsumerId(1), Direction.UP);
        var destinationId = new SidedConsumer(new ConsumerId(2), Direction.DOWN);
        var sourceSettings = reloadItemConnector(test, sourceId, source.getBlockPos(), InsExtMode.EXT, advanced, override);
        var destinationSettings = reloadItemConnector(test, destinationId, destination.getBlockPos(), InsExtMode.INS, false, "north");
        var context = context(test, Map.of(sourceId, sourceSettings, destinationId, destinationSettings),
                Map.of(sourceId.consumerId(), source.getBlockPos().below(),
                        destinationId.consumerId(), destination.getBlockPos().above()));

        new ItemChannelSettings().tick(0, context);

        test.assertTrue(source.getItem(2).getCount() == 1 - expected, "Furnace output was accessed from the wrong face");
        test.assertTrue(destination.getItem(0).getCount() == expected, "Furnace input was accessed from the wrong face");
        test.succeed();
    }

    private static ItemConnectorSettings reloadItemConnector(GameTestHelper test, SidedConsumer id, BlockPos pos,
                                                              InsExtMode mode, boolean advanced, String override) {
        var type = XNet.setup.itemChannelType;
        var info = new ConnectorInfo(type, id, advanced);
        var settings = (ItemConnectorSettings) info.getConnectorSettings();
        var config = new HashMap<String, Object>();
        config.put(TAG_MODE, mode.ordinal());
        config.put(TAG_SPEED, "5");
        if (override != null) {
            config.put(TAG_FACING, override);
        }
        for (int slot = 0; slot < ItemConnectorSettings.FILTER_SIZE; slot++) {
            config.put(TAG_FLT + slot, ItemStack.EMPTY);
        }
        settings.update(config);

        var access = test.getLevel().registryAccess();
        var ops = RegistryOps.create(NbtOps.INSTANCE, access);
        var tag = ConnectorInfo.CODEC.encodeStart(ops, info).getOrThrow();
        var reloaded = (ItemConnectorSettings) ConnectorInfo.CODEC.parse(ops, tag).getOrThrow().getConnectorSettings();
        var side = id.side().getOpposite();
        test.assertTrue(reloaded.getSide() == side, "The saved connector lost its physical face");
        test.assertTrue(reloaded.getFacing() == settings.getFacing(), "The saved connector lost its configured face");

        var buf = new RegistryFriendlyByteBuf(Unpooled.buffer(), access, ConnectionType.OTHER);
        try {
            var clientInfo = new ConnectorClientInfo(new SidedPos(pos, side), id.consumerId(), type, reloaded);
            ConnectorClientInfo.STREAM_CODEC.encode(buf, clientInfo);
            var clientSettings = (ItemConnectorSettings) ConnectorClientInfo.STREAM_CODEC.decode(buf).getConnectorSettings();
            test.assertTrue(clientSettings.getSide() == side, "The synced connector lost its physical face");
            test.assertTrue(clientSettings.getFacing() == reloaded.getFacing(), "The synced connector lost its configured face");
        } finally {
            buf.release();
        }
        return reloaded;
    }

    private static void roundRobinItems(GameTestHelper test, boolean useFilters, int[] expected) {
        var connectors = new LinkedHashMap<SidedConsumer, IConnectorSettings>();
        var positions = new HashMap<ConsumerId, BlockPos>();
        var inventories = new BarrelBlockEntity[expected.length + 1];
        for (int i = 0; i < inventories.length; i++) {
            var pos = new BlockPos(i + 1, 2, 1);
            inventories[i] = barrel(test, pos);
            var id = new ConsumerId(i + 1);
            positions.put(id, test.absolutePos(pos.below()));

            var settings = new ItemConnectorSettings(AbstractConnectorSettings.DEFAULT_SETTINGS, Direction.UP);
            var config = new HashMap<String, Object>();
            config.put(TAG_MODE, (i == 0 ? InsExtMode.EXT : InsExtMode.INS).ordinal());
            config.put(TAG_PRIORITY, -i);
            config.put(TAG_SPEED, "5");
            config.put(TAG_STACK, StackMode.COUNT.ordinal());
            config.put(TAG_EXTRACT_AMOUNT, 16);
            for (int slot = 0; slot < ItemConnectorSettings.FILTER_SIZE; slot++) {
                config.put(TAG_FLT + slot, ItemStack.EMPTY);
            }
            if (i > 0) {
                if (!useFilters) {
                    config.put(TAG_COUNT, 8);
                } else if (i <= 2) {
                    config.put(TAG_FLT + "0", new ItemStack(Items.COBBLESTONE));
                }
            }
            settings.update(config);
            connectors.put(new SidedConsumer(id, Direction.UP), settings);
        }

        var source = inventories[0];
        if (useFilters) {
            for (int slot = 0; slot < 3; slot++) {
                source.setItem(slot, new ItemStack(Items.GRANITE, 64));
            }
        } else {
            source.setItem(0, new ItemStack(Items.GRANITE, 16));
        }

        var channel = new ItemChannelSettings(ChannelMode.ROUNDROBIN, Map.of());
        var context = context(test, connectors, positions);
        int ticks = useFilters ? 60 : 1;
        for (int i = 0; i < ticks; i++) {
            channel.tick(0, context);
        }
        int[] actual = new int[expected.length];
        for (int i = 0; i < actual.length; i++) {
            actual[i] = inventories[i + 1].countItem(Items.GRANITE);
        }
        test.assertTrue(source.countItem(Items.GRANITE) == 0, "Granite remained in the source barrel");
        test.assertTrue(Arrays.equals(actual, expected),
                "Expected " + Arrays.toString(expected) + ", got " + Arrays.toString(actual));
        test.succeed();
    }

    private static void itemTransfer(GameTestHelper test, boolean exactExtractionOnly) {
        var destination = barrel(test, new BlockPos(1, 2, 1));
        for (int i = 0; i < destination.getContainerSize(); i++) destination.setItem(i, new ItemStack(Items.IRON_INGOT, 64));
        destination.setItem(0, new ItemStack(Items.IRON_INGOT, 63));
        var iron = ItemResource.of(Items.IRON_INGOT);
        var source = new ItemStacksResourceHandler(1) {
            @Override public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) {
                return exactExtractionOnly && amount != 64 ? 0 : super.extract(index, resource, amount, transaction);
            }
        };
        source.set(0, iron, 64);
        var channel = new ItemChannelSettings();
        var settings = new ItemConnectorSettings(AbstractConnectorSettings.DEFAULT_SETTINGS, Direction.UP);
        var context = prepareConsumer(test, channel, destination, settings);
        set(channel, "consumerFull", new boolean[1]);
        int remaining = (int) invoke(channel, "insertStack",
                new Class<?>[]{IControllerContext.class, ItemStack.class, Level.class, int.class, ResourceHandler.class},
                context, iron.toStack(64), test.getLevel(), 0, source);
        int moved = exactExtractionOnly ? 0 : 1;
        test.assertTrue(remaining == 64 - moved, "Channel reported the wrong remainder");
        test.assertTrue(source.getAmountAsLong(0) == 64 - moved, "Source extraction did not match insertion");
        test.assertTrue(destination.getItem(0).getCount() == 63 + moved, "Partial insertion created or lost items");
        test.succeed();
    }

    public static void fullFluidDestination(GameTestHelper test) {
        fluidTransfer(test, 400, null, null, 0);
    }

    public static void partialFluidTransfer(GameTestHelper test) {
        fluidTransfer(test, 350, null, null, 50);
    }

    public static void fluidLimits(GameTestHelper test) {
        fluidTransfer(test, 0, 450, 30, 30);
    }

    private static void fluidTransfer(GameTestHelper test, int stored, Integer keep, Integer maximum, int moved) {
        var destination = barrel(test, new BlockPos(1, 2, 1));
        var water = FluidResource.of(Fluids.WATER);
        var source = tank(1000);
        source.set(0, water, 500);
        var target = tank(400);
        target.set(0, water, stored);
        tanks.put(destination, target);
        try {
            var channel = new FluidChannelSettings();
            var context = prepareConsumer(test, channel, destination, fluidSettings(maximum));
            invoke(channel, "tickFluidHandler",
                    new Class<?>[]{IControllerContext.class, FluidConnectorSettings.class, ResourceHandler.class},
                    context, fluidSettings(keep), source);
            test.assertTrue(source.getAmountAsLong(0) == 500 - moved, "Fluid source did not retain the unaccepted amount");
            test.assertTrue(target.getAmountAsLong(0) == stored + moved, "Fluid destination has the wrong amount");
        } finally {
            tanks.remove(destination);
        }
        test.succeed();
    }

    public static void tabletTransactions(GameTestHelper test) {
        var player = test.makeMockPlayer(net.minecraft.world.level.GameType.CREATIVE);
        player.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(TabletModule.TABLET.get()));
        var handler = new TabletItemHandler(player);
        var card = ItemResource.of(TestRegistration.tabletCard);
        try (var transaction = Transaction.openRoot()) {
            test.assertTrue(handler.insert(0, card, 5, transaction) == 1, "Tablet slot must hold one card");
            test.assertTrue(TabletItem.getContainingItem(player.getMainHandItem(), 0).isEmpty(), "Uncommitted transfer changed the held tablet");
        }
        test.assertTrue(handler.getResource(0).isEmpty(), "Aborted insertion retained a card");
        try (var transaction = Transaction.openRoot()) {
            handler.insert(0, card, 1, transaction);
            transaction.commit();
        }
        test.assertTrue(card.matches(TabletItem.getContainingItem(player.getMainHandItem(), 0)), "Committed card was not saved");
        try (var transaction = Transaction.openRoot()) {
            handler.extract(0, card, 1, transaction);
        }
        test.assertTrue(card.matches(TabletItem.getContainingItem(player.getMainHandItem(), 0)), "Aborted extraction removed the saved card");
        test.assertTrue(handler.getResource(0).equals(card), "Aborted extraction did not restore handler contents");
        test.succeed();
    }

    public static void legacyFacade(GameTestHelper test) {
        var oldState = new net.minecraft.nbt.CompoundTag();
        oldState.putString("Name", "minecraft:oak_stairs");
        var properties = new net.minecraft.nbt.CompoundTag();
        properties.putString("facing", "east");
        properties.putString("half", "top");
        oldState.put("Properties", properties);
        var saved = new net.minecraft.nbt.CompoundTag();
        saved.put("mimic", oldState);
        var expected = Blocks.OAK_STAIRS.defaultBlockState()
                .setValue(net.minecraft.world.level.block.StairBlock.FACING, Direction.EAST)
                .setValue(net.minecraft.world.level.block.StairBlock.HALF, net.minecraft.world.level.block.state.properties.Half.TOP);
        var decoded = mcjty.xnet.modules.facade.MimicBlockSupport.readFromNBT(test.getLevel().registryAccess(), saved);
        test.assertTrue(decoded.equals(expected), "Legacy facade NBT lost its block or properties");
        var component = new net.minecraft.nbt.CompoundTag();
        component.put("state", oldState);
        var codec = mcjty.xnet.modules.facade.data.MimicData.CODEC;
        var data = codec.parse(net.minecraft.nbt.NbtOps.INSTANCE, component).getOrThrow();
        test.assertTrue(data.state().equals(expected), "Legacy facade component lost its block or properties");
        var encoded = (net.minecraft.nbt.CompoundTag) codec.encodeStart(net.minecraft.nbt.NbtOps.INSTANCE, data).getOrThrow();
        test.assertTrue(encoded.getCompoundOrEmpty("state").contains("id"), "Facade should write the 26.3 state format");
        test.assertTrue(codec.parse(net.minecraft.nbt.NbtOps.INSTANCE, encoded).getOrThrow().equals(data), "26.3 facade component did not round trip");
        test.succeed();
    }

    public static void adjacentRedstoneProxies(GameTestHelper test) {
        var level = test.getLevel();
        var proxy = test.absolutePos(new BlockPos(2, 1, 2));
        var adjacentProxy = test.absolutePos(new BlockPos(2, 1, 3));
        var lamp = new BlockPos(3, 1, 2);
        var lever = proxy.above();
        var proxyState = VariousModule.REDSTONE_PROXY_UPD.get().defaultBlockState();
        level.setBlock(proxy, proxyState, Block.UPDATE_CLIENTS);
        level.setBlock(adjacentProxy, proxyState, Block.UPDATE_CLIENTS);
        level.setBlock(test.absolutePos(lamp), Blocks.REDSTONE_LAMP.defaultBlockState(), Block.UPDATE_CLIENTS);

        var adjacentUpdates = new AtomicInteger();
        Consumer<NeighborNotifyEvent> onNeighborNotify = event -> {
            if (event.getLevel() == level && event.getPos().equals(adjacentProxy)) {
                adjacentUpdates.incrementAndGet();
            }
        };
        NeoForge.EVENT_BUS.addListener(NeighborNotifyEvent.class, onNeighborNotify);
        try {
            // Deliver a single input notification directly to the proxy, as an XNet connector does.
            level.setBlock(lever, Blocks.LEVER.defaultBlockState()
                    .setValue(BlockStateProperties.ATTACH_FACE, AttachFace.FLOOR)
                    .setValue(BlockStateProperties.POWERED, true), Block.UPDATE_CLIENTS);
            level.neighborChanged(proxy, Blocks.LEVER, null);
        } finally {
            NeoForge.EVENT_BUS.unregister(onNeighborNotify);
        }

        test.assertTrue(adjacentUpdates.get() == 0, "Adjacent proxy rebroadcast a proxy's update");
        test.assertBlockProperty(lamp, BlockStateProperties.LIT, true);
        test.succeed();
    }

    private static BarrelBlockEntity barrel(GameTestHelper test, BlockPos pos) {
        test.setBlock(pos.below(), CableModule.CONNECTOR.get());
        test.setBlock(pos, Blocks.BARREL);
        return test.getBlockEntity(pos, BarrelBlockEntity.class);
    }

    private static FluidStacksResourceHandler tank(int capacity) {
        return new FluidStacksResourceHandler(1, capacity);
    }

    private static FluidConnectorSettings fluidSettings(Integer minmax) {
        return new FluidConnectorSettings(AbstractConnectorSettings.DEFAULT_SETTINGS, Direction.UP, InsExtMode.INS,
                Optional.empty(), Optional.of(100), Optional.ofNullable(minmax), 2, ItemStack.EMPTY);
    }

    private static IControllerContext prepareConsumer(GameTestHelper test, Object channel, BlockEntity destination,
            IConnectorSettings settings) {
        var id = new ConsumerId(1);
        var context = context(test, Map.of(new SidedConsumer(id, Direction.UP), settings),
                Map.of(id, destination.getBlockPos().below()));
        invoke(channel, "updateCache", new Class<?>[]{int.class, IControllerContext.class}, 0, context);
        return context;
    }

    private static IControllerContext context(GameTestHelper test, Map<SidedConsumer, IConnectorSettings> connectors,
            Map<ConsumerId, BlockPos> positions) {
        return (IControllerContext) Proxy.newProxyInstance(IControllerContext.class.getClassLoader(),
                new Class<?>[]{IControllerContext.class}, (proxy, method, args) -> switch (method.getName()) {
                    case "getControllerWorld" -> test.getLevel();
                    case "getConnectors" -> connectors;
                    case "getRoutedConnectors" -> Map.of();
                    case "findConsumerPosition" -> positions.get(args[0]);
                    case "checkAndConsumeRF", "matchColor" -> true;
                    default -> throw new AssertionError("Unexpected context call: " + method.getName());
                });
    }

    private static void set(Object target, String name, Object value) {
        try {
            var field = target.getClass().getDeclaredField(name);
            field.setAccessible(true);
            field.set(target, value);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static Object invoke(Object target, String name, Class<?>[] parameters, Object... arguments) {
        try {
            var method = target.getClass().getDeclaredMethod(name, parameters);
            method.setAccessible(true);
            return method.invoke(target, arguments);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }
}
