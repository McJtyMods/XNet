package mcjty.xnet.multiblock;

import mcjty.lib.varia.LevelTools;
import mcjty.lib.varia.OrientationTools;
import mcjty.lib.worlddata.AbstractWorldData;
import mcjty.xnet.modules.controller.blocks.TileEntityController;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.chunk.ChunkAccess;

import javax.annotation.Nonnull;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

import static mcjty.xnet.apiimpl.Constants.TAG_DIMTYPE;
import static mcjty.xnet.apiimpl.Constants.TAG_WORLDS;

public class XNetBlobData extends AbstractWorldData<XNetBlobData> {

    private static final String NAME = "XNetBlobData";

    // Placements can precede setPlacedBy, which supplies the connector item ID.
    private static final Map<ServerLevel, Set<BlockPos>> PENDING_CABLES = new WeakHashMap<>();

    private final Map<ResourceKey<Level>, WorldBlob> worldBlobMap = new HashMap<>();

    public XNetBlobData() {
    }

    public XNetBlobData(CompoundTag tag) {
        if (tag.contains(TAG_WORLDS)) {
            ListTag worlds = (ListTag) tag.get(TAG_WORLDS);
            for (net.minecraft.nbt.Tag world : worlds) {
                CompoundTag tc = (CompoundTag) world;
                ResourceKey<Level> dim = LevelTools.getId(tc.getStringOr(TAG_DIMTYPE, ""));
                WorldBlob blob = new WorldBlob(dim);
                if (blob.readFromNBT(tc)) {
                    setDirty();
                }
                worldBlobMap.put(dim, blob);
            }
        }
    }

    @Nonnull
    public static XNetBlobData get(Level world) {
        return mcjty.rftoolsbase.tools.LegacyWorldData.get(world, XNetBlobData::new, XNetBlobData::new,
                "xnet:blob_data", NAME);
    }

    public WorldBlob getWorldBlob(Level world) {
        return getWorldBlob(world.dimension());
    }

    public WorldBlob getWorldBlob(ResourceKey<Level> type) {
        if (!worldBlobMap.containsKey(type)) {
            worldBlobMap.put(type, new WorldBlob(type));
        }
        return worldBlobMap.get(type);
    }

    public void saveTopology(Level level) {
        save();
        XNetWirelessChannels.get(level).updateGlobalChannelVersion();
    }

    public static void deferCableRegistration(ServerLevel level, BlockPos pos) {
        PENDING_CABLES.computeIfAbsent(level, key -> new HashSet<>()).add(pos.immutable());
    }

    public static void finishCableRegistration(ServerLevel level, BlockPos pos) {
        Set<BlockPos> pending = PENDING_CABLES.get(level);
        if (pending != null) {
            pending.remove(pos);
        }
    }

    public static void registerPendingCables(ServerLevel level) {
        Set<BlockPos> pending = PENDING_CABLES.get(level);
        if (pending == null || pending.isEmpty()) {
            return;
        }
        PENDING_CABLES.remove(level);

        XNetBlobData data = get(level);
        Set<BlockPos> restoredConnectors = new HashSet<>();
        if (data.getWorldBlob(level).restoreMissingCables(level, pending, restoredConnectors)) {
            data.saveTopology(level);
            for (BlockPos pos : restoredConnectors) {
                for (Direction side : OrientationTools.DIRECTION_VALUES) {
                    BlockPos neighbor = pos.relative(side);
                    if (level.hasChunkAt(neighbor) && level.getBlockEntity(neighbor) instanceof TileEntityController controller) {
                        controller.checkRedstone(level, neighbor);
                    }
                }
            }
        }
    }

    public static void onChunkLoad(ServerLevel level, ChunkAccess chunk) {
        if (LevelTools.getOverworld(level) == null) {
            return;
        }
        WorldBlob blob = get(level).getWorldBlob(level);
        blob.findMissingCables(chunk, pos -> deferCableRegistration(level, pos));
        if (blob.hasEndpointsNearChunk(chunk.getPos())) {
            XNetWirelessChannels.get(level).updateGlobalChannelVersion();
        }
    }

    public static void onChunkAvailabilityChanged(Level level, ChunkPos pos) {
        if (LevelTools.getOverworld(level) == null) {
            return;
        }
        WorldBlob blob = get(level).worldBlobMap.get(level.dimension());
        if (blob != null && blob.hasEndpointsNearChunk(pos)) {
            XNetWirelessChannels.get(level).updateGlobalChannelVersion();
        }
    }

    @Nonnull
    @Override
    public CompoundTag save(@Nonnull CompoundTag compound, HolderLookup.Provider provider) {
        ListTag list = new ListTag();
        for (var entry : worldBlobMap.entrySet()) {
            WorldBlob blob = entry.getValue();
            CompoundTag tc = new CompoundTag();
            tc.putString(TAG_DIMTYPE, blob.getDimensionType().identifier().toString());
            blob.writeToNBT(tc);
            list.add(tc);
        }
        compound.put(TAG_WORLDS, list);

        return compound;
    }
}
