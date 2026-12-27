package mcjty.xnet.utils;

import com.google.gson.JsonObject;
import com.google.gson.JsonSyntaxException;
import mcjty.lib.varia.JSonTools;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.item.ItemStack;

import java.util.Collection;

// One budget per connector, including all of its ghost slots or sensor filters.
public final class FilterDataLimits {

    private static final int MAX_DEPTH = 32;
    private static final int MAX_SIZE = 128 * 1024;
    private int remaining = MAX_SIZE;

    public static boolean acceptsUpdate(Collection<?> values) {
        FilterDataLimits limits = new FilterDataLimits();
        for (Object value : values) {
            if (value instanceof ItemStack stack && !limits.accepts(stack)) {
                return false;
            }
        }
        return true;
    }

    public ItemStack readFilter(JsonObject json) {
        if (json.has("nbt")) {
            checkDepth(json.get("nbt").getAsString());
        }
        ItemStack stack = JSonTools.jsonToItemStack(json);
        if (!accepts(stack)) {
            throw new JsonSyntaxException("Invalid connector filter");
        }
        return stack;
    }

    // Forge 1.20 stores the filter tag as SNBT. Bound nesting before the recursive parser runs.
    private static void checkDepth(String text) {
        int depth = 0;
        char quote = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (quote != 0) {
                if (c == '\\') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '{' || c == '[') {
                if (++depth > MAX_DEPTH) {
                    throw new JsonSyntaxException("Connector filter is too deep");
                }
            } else if (c == '}' || c == ']') {
                depth--;
            }
        }
    }

    private boolean accepts(ItemStack stack) {
        if (stack.getTag() != null && !withinDepth(stack.getTag(), MAX_DEPTH - 1)) {
            return false;
        }
        CompoundTag data = stack.save(new CompoundTag());
        if (!withinDepth(data, MAX_DEPTH)) {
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
