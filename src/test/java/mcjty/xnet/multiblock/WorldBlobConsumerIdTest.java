package mcjty.xnet.multiblock;

import mcjty.rftoolsbase.api.xnet.keys.ConsumerId;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.ChunkPos;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static mcjty.xnet.apiimpl.Constants.TAG_CHUNKS;
import static mcjty.xnet.apiimpl.Constants.TAG_CHUNK_X;
import static mcjty.xnet.apiimpl.Constants.TAG_CHUNK_Z;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorldBlobConsumerIdTest {

    @Test
    void repairsDuplicatesWithinAndAcrossChunksOnLoad() {
        var first = new BlockPos(1, -40, 0);
        var second = first.east();
        var third = first.east(16);
        var unique = third.east();
        var sharedId = new ConsumerId(3);
        var uniqueId = new ConsumerId(8);
        var color = new ColorId(1);
        var firstChunk = new ChunkBlob(ChunkPos.containing(first));
        firstChunk.createNetworkConsumer(first, color, sharedId);
        firstChunk.createNetworkConsumer(second, color, sharedId);
        var secondChunk = new ChunkBlob(ChunkPos.containing(third));
        secondChunk.createNetworkConsumer(third, color, sharedId);
        secondChunk.createNetworkConsumer(unique, color, uniqueId);

        var chunks = new ListTag();
        chunks.add(saveChunk(firstChunk));
        chunks.add(saveChunk(secondChunk));
        var saved = new CompoundTag();
        saved.put(TAG_CHUNKS, chunks);

        var dimension = ResourceKey.create(Registries.DIMENSION, Identifier.withDefaultNamespace("overworld"));
        var restored = new WorldBlob(dimension);
        assertTrue(restored.readFromNBT(saved));
        var firstId = restored.getConsumerAt(first);
        var secondId = restored.getConsumerAt(second);
        var thirdId = restored.getConsumerAt(third);
        assertEquals(3, Set.of(firstId, secondId, thirdId).size());
        assertTrue(Set.of(firstId, secondId, thirdId).contains(sharedId));
        assertEquals(first, restored.getConsumerPosition(firstId));
        assertEquals(second, restored.getConsumerPosition(secondId));
        assertEquals(third, restored.getConsumerPosition(thirdId));
        assertEquals(unique, restored.getConsumerPosition(uniqueId));
        assertEquals(uniqueId, restored.getConsumerAt(unique));

        var roundTrip = new WorldBlob(dimension);
        assertFalse(roundTrip.readFromNBT(restored.writeToNBT(new CompoundTag())));
        assertEquals(restored.getConsumerPosition(sharedId), roundTrip.getConsumerPosition(sharedId));
        assertEquals(firstId, roundTrip.getConsumerAt(first));
        assertEquals(secondId, roundTrip.getConsumerAt(second));
        assertEquals(thirdId, roundTrip.getConsumerAt(third));
    }

    private static CompoundTag saveChunk(ChunkBlob chunk) {
        var tag = new CompoundTag();
        tag.putInt(TAG_CHUNK_X, chunk.getChunkPos().x());
        tag.putInt(TAG_CHUNK_Z, chunk.getChunkPos().z());
        return chunk.writeToNBT(tag);
    }
}
