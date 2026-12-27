package mcjty.xnet.utils;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import mcjty.lib.varia.JSonTools;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;

import java.util.Collection;

// One budget per connector, including all of its ghost slots or sensor filters.
public final class FilterDataLimits {

    private static final int MAX_DEPTH = 32;
    private static final int MAX_SIZE = 128 * 1024;
    private int remaining = MAX_SIZE;

    public static boolean acceptsUpdate(Level level, Collection<?> values) {
        FilterDataLimits limits = new FilterDataLimits();
        var ops = level.registryAccess().createSerializationContext(NbtOps.INSTANCE);
        for (Object value : values) {
            if (value instanceof ItemStack stack && !stack.isEmpty()) {
                if (!limits.accepts(ItemStack.CODEC.encodeStart(ops, stack).result().orElse(null))) {
                    return false;
                }
            }
        }
        return true;
    }

    public ItemStack readFilter(JsonObject json) {
        // Check before decoding recursive components, then check what will actually be saved.
        checkDepth(json, MAX_DEPTH);
        ItemStack stack = JSonTools.jsonToItemStack(json);
        if (!accepts(ItemStack.CODEC.encodeStart(NbtOps.INSTANCE, stack).result().orElse(null))) {
            throw new JsonSyntaxException("Invalid connector filter");
        }
        return stack;
    }

    private static void checkDepth(JsonElement element, int depth) {
        if (depth < 0) {
            throw new JsonSyntaxException("Connector filter is too deep");
        }
        if (element.isJsonObject()) {
            for (var entry : element.getAsJsonObject().entrySet()) {
                checkDepth(entry.getValue(), depth - 1);
            }
        } else if (element.isJsonArray()) {
            for (JsonElement child : element.getAsJsonArray()) {
                checkDepth(child, depth - 1);
            }
        }
    }

    private boolean accepts(Tag data) {
        if (data == null || !withinDepth(data, MAX_DEPTH)) {
            return false;
        }
        remaining -= data.sizeInBytes();
        return remaining >= 0;
    }

    private static boolean withinDepth(Tag tag, int remaining) {
        if (remaining < 0) {
            return false;
        }
        if (tag instanceof CompoundTag compound) {
            for (String key : compound.getAllKeys()) {
                if (!withinDepth(compound.get(key), remaining - 1)) {
                    return false;
                }
            }
        } else if (tag instanceof ListTag list) {
            for (Tag child : list) {
                if (!withinDepth(child, remaining - 1)) {
                    return false;
                }
            }
        }
        return true;
    }
}
