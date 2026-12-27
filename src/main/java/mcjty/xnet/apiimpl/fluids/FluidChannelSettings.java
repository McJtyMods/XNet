package mcjty.xnet.apiimpl.fluids;

import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import mcjty.lib.varia.LevelTools;
import mcjty.rftoolsbase.api.xnet.channels.IChannelSettings;
import mcjty.rftoolsbase.api.xnet.channels.IChannelType;
import mcjty.rftoolsbase.api.xnet.channels.IConnectorSettings;
import mcjty.rftoolsbase.api.xnet.channels.IControllerContext;
import mcjty.rftoolsbase.api.xnet.gui.IEditorGui;
import mcjty.rftoolsbase.api.xnet.gui.IndicatorIcon;
import mcjty.rftoolsbase.api.xnet.helper.DefaultChannelSettings;
import mcjty.rftoolsbase.api.xnet.keys.SidedConsumer;
import mcjty.xnet.XNet;
import mcjty.xnet.apiimpl.ConnectedEntity;
import mcjty.xnet.apiimpl.EnumStringTranslators;
import mcjty.xnet.apiimpl.enums.ChannelMode;
import mcjty.xnet.apiimpl.enums.InsExtMode;
import mcjty.xnet.logic.LogicTools;
import mcjty.xnet.modules.cables.blocks.ConnectorTileEntity;
import mcjty.xnet.setup.Config;
import mcjty.xnet.utils.CastTools;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import mcjty.lib.varia.FluidStack;
import mcjty.lib.varia.IFluidHandler;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static mcjty.xnet.apiimpl.Constants.TAG_MODE;

public class FluidChannelSettings extends DefaultChannelSettings implements IChannelSettings {

    public static final Identifier iconGuiElements = Identifier.fromNamespaceAndPath(XNet.MODID, "textures/gui/guielements.png");
    private ChannelMode channelMode = ChannelMode.ROUNDROBIN;
    private int delay = 0;
    private int roundRobinOffset = 0;

    public static final StreamCodec<RegistryFriendlyByteBuf, FluidChannelSettings> STREAM_CODEC = StreamCodec.composite(
            ChannelMode.STREAM_CODEC, FluidChannelSettings::getChannelMode,
            FluidChannelSettings::new
    );
    public static final MapCodec<FluidChannelSettings> CODEC = RecordCodecBuilder.mapCodec(instance -> instance.group(
            ChannelMode.CODEC.fieldOf("mode").forGetter(FluidChannelSettings::getChannelMode)
    ).apply(instance, FluidChannelSettings::new));

    public FluidChannelSettings() {
    }

    public FluidChannelSettings(ChannelMode channelMode) {
        this.channelMode = channelMode;
    }

    // Cache data
    private List<ConnectedEntity<FluidConnectorSettings>> fluidExtractors = null;
    private List<ConnectedEntity<FluidConnectorSettings>> fluidConsumers = null;

    public ChannelMode getChannelMode() {
        return channelMode;
    }

    @Override
    public IChannelType getType() {
        return XNet.setup.fluidChannelType;
    }

    @Override
    public JsonObject writeToJson() {
        JsonObject object = new JsonObject();
        object.add(TAG_MODE, new JsonPrimitive(channelMode.name()));
        return object;
    }

    @Override
    public void readFromJson(JsonObject data) {
        channelMode = EnumStringTranslators.getFluidChannelMode(data.get(TAG_MODE).getAsString());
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

    @Override
    public void tick(int channel, IControllerContext context) {
        delay--;
        if (delay <= 0) {
            delay = 200 * 6;      // Multiply of the different speeds we have
        }
        if (delay % 10 != 0) {
            return;
        }
        int d = delay / 10;

        updateCache(channel, context);
        Level world = context.getControllerWorld();
        for (ConnectedEntity<FluidConnectorSettings> extractor : fluidExtractors) {
            FluidConnectorSettings settings = extractor.settings();
            int speed = settings.getSpeed();
            if (speed <= 0 || d % speed != 0) {
                continue;
            }

            if (!extractor.isLoaded()) {
                continue;
            }
            if (!checkRedstone(settings, extractor.getConnectorEntity(), context)) {
                continue;
            }

            IFluidHandler handler = getFluidHandlerAt(extractor.getConnectedEntity(), extractor.settings().getFacing());
            if (handler == null) {
                continue;
            }
            var storage = net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage.SIDED.find(
                    extractor.getConnectedEntity().getLevel(), extractor.getConnectedEntity().getBlockPos(), settings.getFacing());
            if (storage != null) tickFluidHandler(context, settings, handler, storage);
        }

    }

    private void tickFluidHandler(IControllerContext context, FluidConnectorSettings settings, IFluidHandler handler,
            net.fabricmc.fabric.api.transfer.v1.storage.Storage<net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant> source) {
        if (!context.checkAndConsumeRF(Config.controllerOperationRFT.get())) {
            return;
        }
        FluidStack extractMatcher = settings.getMatcher();

        int toextract = settings.getRate();

        Integer count = settings.getMinmax();
        if (count != null) {
            int amount = countFluid(handler, extractMatcher);
            int canextract = amount-count;
            if (canextract <= 0) {
                return;
            }
            toextract = Math.min(toextract, canextract);
        }

        FluidStack stack = fetchFluid(handler, true, extractMatcher, toextract);
        if (stack.isEmpty()) return;
        try (var transaction = net.fabricmc.fabric.api.transfer.v1.transaction.Transaction.openOuter()) {
            int remaining = insertFluid(context, stack, transaction);
            long moved = (long)(stack.getAmount() - remaining) * 81;
            if (moved == 0) return;
            if (source.extract(stack.variant(), moved, transaction) != moved) {
                throw new IllegalStateException("Fluid source changed during an XNet transaction");
            }
            transaction.commit();
        }
    }


    @Override
    public void cleanCache() {
        fluidExtractors = null;
        fluidConsumers = null;
    }

    @Nonnull
    private FluidStack fetchFluid(IFluidHandler handler, boolean simulate, @Nullable FluidStack matcher, int rate) {
        IFluidHandler.FluidAction action = simulate ? IFluidHandler.FluidAction.SIMULATE : IFluidHandler.FluidAction.EXECUTE;
        if (matcher == null || matcher.isEmpty()) {
            return handler.drain(rate, action);
        } else {
            matcher = matcher.copy();
            matcher.setAmount(rate);
            return handler.drain(matcher, action);
        }
    }

    private int insertFluid(@Nonnull IControllerContext context, @Nonnull FluidStack stack, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext transaction) {
        boolean roundRobin = channelMode == ChannelMode.ROUNDROBIN;
        if (!roundRobin) {
            roundRobinOffset = 0;
        }
        int startOffset = roundRobinOffset;
        int amount = stack.getAmount();
        int consumersSize = fluidConsumers.size();
        for (int j = 0; j < consumersSize; j++) {
            int i = (j + startOffset) % consumersSize;
            ConnectedEntity<FluidConnectorSettings> consumer = fluidConsumers.get(i);
            FluidConnectorSettings settings = consumer.settings();
            if (!consumer.isLoaded()) {
                continue;
            }
            IFluidHandler destination = getFluidHandlerAt(consumer.getConnectedEntity(), consumer.settings().getFacing());
            if (destination == null) {
                continue;
            }
            FluidStack matcher = settings.getMatcher();
            if (matcher != null && !FluidStack.isSameFluidSameComponents(matcher, stack)) {
                continue;
            }
            if (!checkRedstone(settings, consumer.getConnectorEntity(), context)) {
                continue;
            }

            // @todo ugly code!
            int toinsert = Math.min(settings.getRate(), amount);

            Integer count = settings.getMinmax();
            if (count != null) {
                int a = countFluid(destination, settings.getMatcher());
                int caninsert = count - a;
                if (caninsert <= 0) {
                    continue;
                }
                toinsert = Math.min(toinsert, caninsert);
            }

            FluidStack copy = stack.copy();
            copy.setAmount(toinsert);

            var target = net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage.SIDED.find(
                    consumer.getConnectedEntity().getLevel(), consumer.getConnectedEntity().getBlockPos(), settings.getFacing());
            int filled = target == null ? 0 : insertWholeMillibuckets(target, copy, transaction);
            if (filled > 0) {
                if (roundRobin) {
                    roundRobinOffset = (i + 1) % consumersSize;
                }
                amount -= filled;
                if (amount <= 0) {
                    return 0;
                }
            }
        }
        return amount;
    }

    private static int insertWholeMillibuckets(
            net.fabricmc.fabric.api.transfer.v1.storage.Storage<net.fabricmc.fabric.api.transfer.v1.fluid.FluidVariant> target,
            FluidStack stack, net.fabricmc.fabric.api.transfer.v1.transaction.TransactionContext parent) {
        long moved;
        try (var nested = parent.openNested()) {
            moved = target.insert(stack.variant(), (long)stack.getAmount() * 81, nested);
            if (moved % 81 == 0) { nested.commit(); return (int)(moved / 81); }
        }
        // XNet configuration is in millibuckets; leave fractional droplets untouched.
        try (var nested = parent.openNested()) {
            long whole = target.insert(stack.variant(), moved / 81 * 81, nested);
            if (whole % 81 != 0) return 0;
            nested.commit();
            return (int)(whole / 81);
        }
    }

    private int countFluid(IFluidHandler handler, @Nullable FluidStack matcher) {
        int cnt = 0;
        for (int i = 0; i < handler.getTanks(); i++) {
            if (!handler.getFluidInTank(i).isEmpty() && (matcher == null || FluidStack.isSameFluidSameComponents(matcher, handler.getFluidInTank(i)))) {
                cnt += handler.getFluidInTank(i).getAmount();
            }
        }
        return cnt;
    }

    private void updateCache(int channel, IControllerContext context) {
        if (fluidExtractors == null) {
            fluidExtractors = new ArrayList<>();
            fluidConsumers = new ArrayList<>();
            Level world = context.getControllerWorld();
            Map<SidedConsumer, IConnectorSettings> connectors = context.getConnectors(channel);
            for (var entry : connectors.entrySet()) {
                FluidConnectorSettings con = (FluidConnectorSettings) entry.getValue();
                ConnectedEntity<FluidConnectorSettings> connectedEntity;
                connectedEntity = getConnectedEntityInfo(context, entry, world, con);
                if (connectedEntity == null) {
                    continue;
                }
                if (con.getFluidMode() == InsExtMode.EXT) {
                    fluidExtractors.add(connectedEntity);
                } else {
                    fluidConsumers.add(connectedEntity);
                }
            }

            LogicTools.routedConnectors(context, channel).forEach((remoteLevel, routed) -> {
                for (var entry : routed.entrySet()) {
                    FluidConnectorSettings con = (FluidConnectorSettings) entry.getValue();
                    if (con.getFluidMode() == InsExtMode.INS) {
                        ConnectedEntity<FluidConnectorSettings> connectedEntity;
                        connectedEntity = getConnectedEntityInfo(context, entry, remoteLevel, con);
                        if (connectedEntity == null) {
                            continue;
                        }
                        fluidConsumers.add(connectedEntity);
                    }
                }
            });

            fluidConsumers.sort((o1, o2) -> o2.settings().getPriority().compareTo(o1.settings().getPriority()));
        }
    }

    @Nullable
    private ConnectedEntity<FluidConnectorSettings> getConnectedEntityInfo(
            IControllerContext context, Map.Entry<SidedConsumer, IConnectorSettings> entry, @Nonnull Level world, @Nonnull FluidConnectorSettings con
    ) {
        BlockPos connectorPos = LogicTools.findConsumerPosition(context, world, entry.getKey().consumerId());
        if (!LevelTools.isLoaded(world, connectorPos)
                || !(world.getBlockEntity(connectorPos) instanceof ConnectorTileEntity connectorTileEntity)) {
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

        return  new ConnectedEntity<>(entry.getKey(), con, connectorPos, connectedBlockPos, connectedEntity, connectorTileEntity);
    }

    @Override
    public boolean isEnabled(String tag) {
        return true;
    }

    @Nullable
    @Override
    public IndicatorIcon getIndicatorIcon() {
        return new IndicatorIcon(iconGuiElements, 22, 80, 11, 10);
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
    }

    @Override
    public int getColors() {
        return 0;
    }

    @Nullable
    public static IFluidHandler getFluidHandlerAt(@Nullable BlockEntity te, Direction intSide) {
        if (te != null) {
            return mcjty.lib.varia.CapabilityTools.fluidHandler(net.fabricmc.fabric.api.transfer.v1.fluid.FluidStorage.SIDED.find(te.getLevel(), te.getBlockPos(), intSide));
        } else {
            return null;
        }
    }
}
