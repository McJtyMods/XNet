package mcjty.xnet.apiimpl.items;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import java.util.*;
import java.util.function.Predicate;
import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import mcjty.lib.varia.InventoryTools;
import mcjty.lib.varia.LevelTools;
import mcjty.rftoolsbase.api.xnet.channels.IChannelSettings;
import mcjty.rftoolsbase.api.xnet.channels.IChannelType;
import mcjty.rftoolsbase.api.xnet.channels.IConnectorSettings;
import mcjty.rftoolsbase.api.xnet.channels.IControllerContext;
import mcjty.rftoolsbase.api.xnet.gui.IEditorGui;
import mcjty.rftoolsbase.api.xnet.gui.IndicatorIcon;
import mcjty.rftoolsbase.api.xnet.helper.DefaultChannelSettings;
import mcjty.rftoolsbase.api.xnet.keys.ConsumerId;
import mcjty.rftoolsbase.api.xnet.keys.SidedConsumer;
import mcjty.xnet.XNet;
import mcjty.xnet.apiimpl.ConnectedEntity;
import mcjty.xnet.apiimpl.EnumStringTranslators;
import mcjty.xnet.apiimpl.enums.ChannelMode;
import mcjty.xnet.apiimpl.enums.InsExtMode;
import mcjty.xnet.apiimpl.items.enums.StackMode;
import mcjty.xnet.compat.RFToolsSupport;
import mcjty.xnet.logic.LogicTools;
import mcjty.xnet.modules.cables.blocks.ConnectorBlock;
import mcjty.xnet.modules.cables.blocks.ConnectorTileEntity;
import mcjty.xnet.modules.controller.blocks.TileEntityController;
import mcjty.xnet.setup.Config;
import mcjty.xnet.utils.CastTools;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.RangedResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandlerUtil;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.ItemUtil;

import static mcjty.xnet.apiimpl.Constants.TAG_MODE;
import static mcjty.xnet.compat.RFToolsSupport.isStorageScanner;

public class ItemChannelSettings extends DefaultChannelSettings implements IChannelSettings {

    public static final Identifier iconGuiElements = Identifier.fromNamespaceAndPath(XNet.MODID, "textures/gui/guielements.png");

    // Cache data
    private List<ConnectedEntity<ItemConnectorSettings>> itemExtractors = null;
    private List<ItemConsumer> itemConsumers = null;
    private boolean[] consumerFull; // Array of filled consumers in which you don't have to try to insert

    public List<Integer> getIndicesAsList() {
        List<Integer> list = new ArrayList<>();
        for (Map.Entry<ConsumerId, Integer> entry : extractIndices.entrySet()) {
            list.add(entry.getKey().id());
            list.add(entry.getValue());
        }
        return list;
    }

    public Map<Integer, Integer> getIndicesAsMap() {
        Map<Integer, Integer> map = new HashMap<>();
        for (Map.Entry<ConsumerId, Integer> entry : extractIndices.entrySet()) {
            map.put(entry.getKey().id(), entry.getValue());
        }
        return map;
    }

    public void setIndicesFromList(List<Integer> list) {
        extractIndices.clear();
        for (int i = 0; i < list.size(); i += 2) {
            extractIndices.put(new ConsumerId(list.get(i)), list.get(i + 1));
        }
    }

    private ChannelMode channelMode = ChannelMode.PRIORITY;
    private int delay = 0;
    private int roundRobinOffset = 0;
    public final Map<ConsumerId, Integer> extractIndices = new HashMap<>();

    public static final MapCodec<ItemChannelSettings> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            ChannelMode.CODEC.fieldOf("mode").forGetter(ItemChannelSettings::getChannelMode),
            Codec.INT.listOf().fieldOf("extidx").forGetter(ItemChannelSettings::getIndicesAsList)
    ).apply(instance, ItemChannelSettings::new));

    public static final StreamCodec<RegistryFriendlyByteBuf, ItemChannelSettings> STREAM_CODEC = StreamCodec.composite(
            ChannelMode.STREAM_CODEC, ItemChannelSettings::getChannelMode,
            ByteBufCodecs.map(HashMap::new, ByteBufCodecs.INT, ByteBufCodecs.INT), ItemChannelSettings::getIndicesAsMap,
            ItemChannelSettings::new);

    public ItemChannelSettings() {
    }

    public ItemChannelSettings(ChannelMode channelMode, List<Integer> itemExtractors) {
        this.channelMode = channelMode;
        setIndicesFromList(itemExtractors);
    }

    public ItemChannelSettings(ChannelMode channelMode, Map<Integer, Integer> itemExtractors) {
        this.channelMode = channelMode;
        itemExtractors.forEach((k, v) -> extractIndices.put(new ConsumerId(k), v));
    }

    private record ItemConsumer(ConnectedEntity<ItemConnectorSettings> endpoint, IControllerContext filterContext) {
    }

    public ChannelMode getChannelMode() {
        return channelMode;
    }

    @Override
    public IChannelType getType() {
        return XNet.setup.itemChannelType;
    }

    @Override
    public int getColors() {
        return 0;
    }

    @Override
    public JsonObject writeToJson() {
        JsonObject object = new JsonObject();
        object.add(TAG_MODE, new JsonPrimitive(channelMode.name()));
        return object;
    }

    @Override
    public void readFromJson(JsonObject data) {
        channelMode = EnumStringTranslators.getItemChannelMode(data.get(TAG_MODE).getAsString());
    }


    @Override
    public void readFromNBT(CompoundTag tag) {
        delay = tag.getIntOr("delay", 0);
        roundRobinOffset = tag.getIntOr("offset", 0);
    }

    @Override
    public void writeToNBT(CompoundTag tag) {
        tag.putInt("delay", delay);
        tag.putInt("offset", roundRobinOffset);
    }

    private int getExtractIndex(ConsumerId consumer) {
        return extractIndices.getOrDefault(consumer, 0);
    }

    private void rememberExtractIndex(ConsumerId consumer, int index) {
        extractIndices.put(consumer, index);
    }

    private static class MInteger {
        private int i;

        public MInteger(int i) {
            this.i = i;
        }

        // This can return an index out of bounds!
        public int get() {
            return i;
        }

        // Safe get that is always in bounds
        public int getSafe(int bounds) {
            return bounds <= 0 ? i : (i % bounds);
        }

        public void set(int i) {
            this.i = i;
        }

        public void inc() {
            i++;
        }
    }

    private static final Random random = new Random();

    @Override
    public void tick(int channel, IControllerContext context) {
        delay--;
        if (delay <= 0) {
            delay = 200 * 6;      // Multiply of the different speeds we have
        }
        if (delay % 5 != 0) {
            return;
        }
        int d = delay / 5;

        updateCache(channel, context);
        Level world = context.getControllerWorld();
        consumerFull = new boolean[itemConsumers.size()];
        for (int i = 0; i < itemExtractors.size(); i++) {
            ConnectedEntity<ItemConnectorSettings> extractor = itemExtractors.get(i);
            ItemConnectorSettings settings = extractor.settings();
            int speed = settings.getSpeed();
            if (speed <= 0 || d % speed != 0) {
                continue;
            }

            ConsumerId consumerId = extractor.sidedConsumer().consumerId();

            if (!extractor.isLoaded()) {
                continue;
            }

            if (!checkRedstone(settings, extractor.getConnectorEntity(), context)) {
                continue;
            }

            if (isStorageScanner(extractor.getConnectedEntity())) {
                RFToolsSupport.tickStorageScanner(context, settings, extractor.getConnectedEntity(), this, world);
            } else {
                ResourceHandler<ItemResource> handler = getItemHandlerAt(extractor.getConnectedEntity(), getAccessSide(extractor));
                if (handler == null) {
                    continue;
                }
                int idx = getStartExtractIndex(settings, consumerId, handler);
                idx = tickItemHandler(context, settings, handler, world, idx, i);
                if (handler.size() > 0) {
                    rememberExtractIndex(consumerId, (idx + 1) % handler.size());
                }
            }
        }
    }

    private int getStartExtractIndex(ItemConnectorSettings settings, ConsumerId consumerId, ResourceHandler<ItemResource> handler) {
        switch (settings.getExtractMode()) {
            case FIRST:
                return 0;
            case RND: {
                if (handler.size() <= 0) {
                    return 0;
                }
                // Try 5 times to find a non empty slot
                for (int i = 0; i < 5; i++) {
                    int idx = random.nextInt(handler.size());
                    if (!ItemUtil.getStack(handler, idx).isEmpty()) {
                        return idx;
                    }
                }
                // Otherwise use a more complicated algorithm
                List<Integer> slots = new ArrayList<>();
                for (int i = 0; i < handler.size(); i++) {
                    if (!ItemUtil.getStack(handler, i).isEmpty()) {
                        slots.add(i);
                    }
                }
                if (slots.isEmpty()) {
                    return 0;
                }
                return slots.get(random.nextInt(slots.size()));
            }
            case ORDER:
                return getExtractIndex(consumerId);
        }
        return 0;
    }


    private int tickItemHandler(@Nonnull IControllerContext context, @Nonnull ItemConnectorSettings settings,
                                @Nonnull ResourceHandler<ItemResource> handler, @Nonnull Level world, int startIdx, int extractorIdx) {
        Predicate<ItemStack> extractMatcher = settings.getMatcher(context);

        Integer count = settings.getCount();
        int amount = 0;
        if (count != null) {
            amount = countItems(handler, extractMatcher);
            if (amount < count) {
                return startIdx;
            }
        }

        MInteger index = new MInteger(startIdx);
        while (true) {
            ItemStack stack = simulateItemExtraction(handler, extractMatcher, settings.getStackMode(),
                    settings.getExtractAmount(), 64, index, startIdx);
            if (stack.isEmpty()) {
                break;
            }

            // Now that we have a stack we first reduce the amount of the stack if we want to keep a certain
            // number of items
            int toextract = stack.getCount();
            if (count != null) {
                int canextract = amount - count;
                if (canextract <= 0) {
                    index.inc();
                    continue;
                }
                if (canextract < toextract) {
                    toextract = canextract;
                    stack = stack.copy();
                    stack.setCount(toextract);
                }
            }

            if (context.checkAndConsumeRF(Config.controllerOperationRFT.get())) {
                int remaining = insertStack(context, stack, world, extractorIdx,
                        RangedResourceHandler.ofSingleIndex(handler, index.getSafe(handler.size())));
                if (remaining != toextract) {
                    break;
                } else {
                    index.inc();
                }

            } else {
                break;
            }
        }
        return index.getSafe(handler.size());
    }

    public int insertStack(@Nonnull IControllerContext context, @Nonnull ItemStack source, @Nonnull Level world, int extractorIdx) {
        return insertStack(context, source, world, extractorIdx, null);
    }

    private int insertStack(IControllerContext context, ItemStack source, Level world, int extractorIdx,
                            @Nullable ResourceHandler<ItemResource> extracting) {
        boolean roundRobin = channelMode == ChannelMode.ROUNDROBIN;
        if (!roundRobin) {
            roundRobinOffset = 0;
        }
        int startOffset = roundRobinOffset;
        int total = source.getCount();
        int consumersSize = itemConsumers.size();
        int extractorsSize = itemExtractors.size();
        for (int j = 0; j < consumersSize; j++) {
            int i = (j + startOffset) % consumersSize;
            if (consumerFull[i]) {
                continue;
            }
            ItemConsumer target = itemConsumers.get(i);
            ConnectedEntity<ItemConnectorSettings> consumer = target.endpoint();
            ItemConnectorSettings settings = consumer.settings();

            if (!consumer.isLoaded()) {
                continue;
            }

            ItemStack remaining;

            ResourceHandler<ItemResource> destination = getItemHandlerAt(consumer.getConnectedEntity(), getAccessSide(consumer));
            if (destination == null) {
                continue;
            }

            Predicate<ItemStack> matcher = settings.getMatcher(target.filterContext());
            if (!matcher.test(source) || !checkRedstone(settings, consumer.getConnectorEntity(), context)) {
                continue;
            }
            BlockEntity te = consumer.getConnectedEntity();
            int toinsert = total;
            Integer count = settings.getCount();
            if (count != null) {
                int amount = isStorageScanner(te)
                                     ? RFToolsSupport.countItems(te, matcher, count)
                                     : countItems(destination, matcher);
                int caninsert = count - amount;
                if (caninsert <= 0) {
                    continue;
                }
                toinsert = Math.min(toinsert, caninsert);
                source = source.copy();
                source.setCount(toinsert);
            }

            ItemStack offered = source.copyWithCount(toinsert);
            if (isStorageScanner(te)) {
                // The optional scanner API still transfers stacks rather than resource handlers.
                remaining = RFToolsSupport.insertItem(te, offered, false);
                if (extracting != null) {
                    InventoryTools.extractItem(extracting, 0, toinsert - remaining.getCount(), false);
                }
            } else if (extracting != null) {
                ItemResource resource = ItemResource.of(offered);
                int moved = ResourceHandlerUtil.move(
                        extracting, destination, resource::equals, toinsert, null);
                remaining = offered.copyWithCount(toinsert - moved);
            } else {
                remaining = InventoryTools.insertItem(destination, offered, false);
            }

            int actuallyinserted = toinsert - remaining.getCount();
            if (count == null) {
                // If we are not using a count then we restore 'stack' here as that is what
                // we actually have to keep inserting until it is empty. If we are using a count
                // then we don't do this as we don't want to risk stack getting null (on 1.10.2)
                // from the insertItem() and then not being able to set stacksize a few lines
                // above this
                source = remaining;
            }
            if (actuallyinserted > 0) {
                if (roundRobin) {
                    roundRobinOffset = (i + 1) % consumersSize;
                }
                total -= actuallyinserted;
                if (total <= 0) {
                    return 0;
                }
            } else if (extractorsSize > 2 && (extractorIdx == 0 || extractorIdx == extractorsSize / 2 - 1)) {
                // If we have more than 1 extractor it would be useful to cache full consumer inventories
                // to avoid useless processing.
                // It will be enough to do it twice: at the beginning and in the middle of processing
                if (isFull(destination)) {
                    consumerFull[i] = true;// We will ignore this consumer for next extractor (if any)
                }
            }
        }
        return total;
    }

    private boolean isFull(ResourceHandler<ItemResource> itemHandler) {
        return ResourceHandlerUtil.isFull(itemHandler);
    }

    private Integer countItems(ResourceHandler<ItemResource> h, Predicate<ItemStack> matcher) {
        int cnt = 0;
        for (int i = 0; i < h.size(); i++) {
            ItemStack s = ItemUtil.getStack(h, i);
            if (!s.isEmpty() && matcher.test(s)) {
                cnt += s.getCount();
            }
        }
        return cnt;
    }


    private ItemStack simulateItemExtraction(ResourceHandler<ItemResource> handler, Predicate<ItemStack> matcher,
                                StackMode stackMode, int extractAmount, int maxamount, MInteger index, int startIdx) {
        if (handler.size() <= 0) {
            return ItemStack.EMPTY;
        }
        for (int i = index.get(); i < handler.size() + startIdx; i++) {
            int j = i % handler.size();
            ItemStack stack = ItemUtil.getStack(handler, j);
            if (!stack.isEmpty()) {
                int s = switch (stackMode) {
                    case SINGLE -> 1;
                    case STACK -> stack.getMaxStackSize();
                    case COUNT -> extractAmount;
                };
                s = Math.min(s, maxamount);
                stack = InventoryTools.extractItem(handler, j, s, true);
                if (!stack.isEmpty() && matcher.test(stack)) {
                    index.set(i);
                    return stack;
                }
            }
        }
        return ItemStack.EMPTY;
    }


    private void updateCache(int channel, IControllerContext context) {
        if (itemExtractors == null) {
            itemExtractors = new ArrayList<>();
            itemConsumers = new ArrayList<>();
            Level world = context.getControllerWorld();
            Map<SidedConsumer, IConnectorSettings> connectors = context.getConnectors(channel);
            for (Map.Entry<SidedConsumer, IConnectorSettings> entry : connectors.entrySet()) {
                ItemConnectorSettings con = (ItemConnectorSettings) entry.getValue();
                ConnectedEntity<ItemConnectorSettings> connectedEntity;
                connectedEntity = getConnectedEntityInfo(context, entry, world, con);
                if (connectedEntity == null) {
                    continue;
                }
                if (con.getItemMode() == InsExtMode.EXT) {
                    itemExtractors.add(connectedEntity);
                } else {
                    itemConsumers.add(new ItemConsumer(connectedEntity, context));
                }

            }
            LogicTools.routedConnectors(context, channel).forEach((remoteLevel, routed) -> {
                for (Map.Entry<SidedConsumer, IConnectorSettings> entry : routed.entrySet()) {
                    ItemConnectorSettings con = (ItemConnectorSettings) entry.getValue();
                    if (con.getItemMode() == InsExtMode.INS) {
                        ConnectedEntity<ItemConnectorSettings> connectedEntity;
                        connectedEntity = getConnectedEntityInfo(context, entry, remoteLevel, con);
                        if (connectedEntity == null) {
                            continue;
                        }
                        // Numbered filters belong to the controller on the destination connector's network.
                        IControllerContext filterContext = con.getFilterIndex() != -1 && context instanceof TileEntityController
                                ? LogicTools.getControllerForConnector(remoteLevel, connectedEntity.connectorPos())
                                : context;
                        if (filterContext != null) {
                            itemConsumers.add(new ItemConsumer(connectedEntity, filterContext));
                        }
                    }
                }
            });

            itemConsumers.sort((first, second) -> second.endpoint().settings().getPriority()
                    .compareTo(first.endpoint().settings().getPriority()));
        }
    }

    @Nullable
    private ConnectedEntity<ItemConnectorSettings> getConnectedEntityInfo(
            IControllerContext context, Map.Entry<SidedConsumer, IConnectorSettings> entry, Level world, ItemConnectorSettings con
    ) {
        BlockPos connectorPos = LogicTools.findConsumerPosition(context, world, entry.getKey().consumerId());
        if (!LevelTools.isLoaded(world, connectorPos)
                || !(world.getBlockEntity(connectorPos) instanceof ConnectorTileEntity connectorEntity)) {
            return null;
        }
        BlockPos connectedBlockPos = connectorPos.relative(entry.getKey().side());
        if (!LevelTools.isLoaded(world, connectedBlockPos)) {
            return null;
        }
        BlockEntity connectedEntity = world.getBlockEntity(connectedBlockPos);
        if (connectedEntity == null) {
            return null;
        }

        return new ConnectedEntity<>(entry.getKey(), con, connectorPos, connectedBlockPos, connectedEntity, connectorEntity);
    }

    @Override
    public void cleanCache() {
        itemExtractors = null;
        itemConsumers = null;
    }

    @Override
    public boolean isEnabled(String tag) {
        return true;
    }

    @Nullable
    @Override
    public IndicatorIcon getIndicatorIcon() {
        return new IndicatorIcon(iconGuiElements, 0, 80, 11, 10);
    }

    @Nullable
    @Override
    public String getIndicator() {
        return null;
    }

    @Override
    public void createGui(IEditorGui gui) {
        gui.nl();
        gui.translatableChoices(TAG_MODE, channelMode, ChannelMode.values());
    }

    @Override
    public void update(Map<String, Object> data) {
        channelMode = CastTools.safeChannelMode(data.get(TAG_MODE));
        roundRobinOffset = 0;
    }

    private static Direction getAccessSide(ConnectedEntity<ItemConnectorSettings> endpoint) {
        if (endpoint.getConnectorEntity().getBlockState().getBlock() instanceof ConnectorBlock connector
                && connector.isAdvancedConnector()) {
            return endpoint.settings().getFacing();
        }
        return endpoint.sidedConsumer().side().getOpposite();
    }

    @Nullable
    public static ResourceHandler<ItemResource> getItemHandlerAt(@Nullable BlockEntity te, Direction intSide) {
        if (te != null) {
            return mcjty.lib.varia.CapabilityTools.itemHandler(te.getLevel().getCapability(Capabilities.Item.BLOCK, te.getBlockPos(), intSide));
        }
        return null;
    }


}
