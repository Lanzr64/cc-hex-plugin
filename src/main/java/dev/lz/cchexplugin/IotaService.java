package dev.lz.cchexplugin;

import at.petrak.hexcasting.api.addldata.ADIotaHolder;
import at.petrak.hexcasting.api.casting.iota.Iota;
import at.petrak.hexcasting.api.casting.iota.IotaType;
import at.petrak.hexcasting.api.casting.iota.ListIota;
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes;
import at.petrak.hexcasting.xplat.IXplatAbstractions;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import dan200.computercraft.api.lua.LuaException;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

final class IotaService {
    private static final int MAX_SNBT_LENGTH = 262_144;

    private IotaService() {}

    static Object[] read(ItemStack stack, ServerLevel level) {
        Object[] result = readValue(stack, level);
        if (result[0] == null) return result;
        return new Object[] { IotaLuaCodec.toLua((Iota) result[0]) };
    }

    private static Object[] readValue(ItemStack stack, ServerLevel level) {
        if (stack.isEmpty()) return failRead("empty_slot");
        ADIotaHolder holder = IXplatAbstractions.INSTANCE.findDataHolder(stack);
        if (holder == null) return failRead("not_iota_holder");

        CompoundTag tag = holder.readIotaTag();
        if (tag == null) {
            Iota empty = holder.emptyIota();
            if (empty == null) return failRead("empty_iota");
            tag = IotaType.serialize(empty);
        }
        IotaType<?> type = IotaType.getTypeFromTag(tag);
        if (type == null || !tag.contains(HexIotaTypes.KEY_DATA)) return failRead("invalid_iota");
        try {
            Iota decoded = IotaType.deserialize(tag, level);
            if (decoded == null || decoded.getType() != type) return failRead("invalid_iota");
            return new Object[] { decoded };
        } catch (RuntimeException ex) {
            return failRead("invalid_iota");
        }
    }

    static Object[] type(ItemStack stack, ServerLevel level) {
        Object[] result = readValue(stack, level);
        if (result[0] == null) return result;
        ResourceLocation id = HexIotaTypes.REGISTRY.getKey(((Iota) result[0]).getType());
        return id == null ? failRead("invalid_iota") : new Object[] { id.toString() };
    }

    static Object[] write(ItemStack original, ServerLevel level, Object value, boolean simulate,
                          Consumer<ItemStack> commit)
        throws LuaException {
        if (original.isEmpty()) return failWrite("empty_slot");
        if (original.getCount() != 1) return failWrite("stack_count_not_one");

        ItemStack copy = original.copy();
        ADIotaHolder holder = IXplatAbstractions.INSTANCE.findDataHolder(copy);
        if (holder == null) return failWrite("not_iota_holder");
        Iota iota = IotaLuaCodec.fromLua(value, level);
        if (!holder.writeIota(iota, true)) return failWrite("item_rejected_iota");
        if (simulate) return new Object[] { true };
        if (!holder.writeIota(iota, false)) return failWrite("item_rejected_iota");
        commit.accept(copy);
        return new Object[] { true };
    }

    static boolean isHolder(ItemStack stack) {
        return !stack.isEmpty() && IXplatAbstractions.INSTANCE.findDataHolder(stack) != null;
    }

    static Iota parse(String snbt, ServerLevel level) throws LuaException {
        if (snbt == null || snbt.isEmpty() || snbt.length() > MAX_SNBT_LENGTH)
            throw new LuaException("invalid_iota_snbt: expected 1 to " + MAX_SNBT_LENGTH + " characters");
        try {
            return decode(TagParser.parseTag(snbt), level, 0);
        } catch (CommandSyntaxException | RuntimeException ex) {
            throw new LuaException("invalid_iota_snbt: " + ex.getMessage());
        }
    }

    private static Iota decode(CompoundTag tag, ServerLevel level, int depth) throws LuaException {
        if (depth > 16) throw new LuaException("unsupported_iota_type");
        IotaType<?> type = IotaType.getTypeFromTag(tag);
        Tag data = tag.get(HexIotaTypes.KEY_DATA);
        if (type == null || data == null)
            throw new LuaException("invalid_iota_snbt: missing or unknown type/data");
        if (type == HexIotaTypes.LIST) {
            if (!(data instanceof ListTag list))
                throw new LuaException("invalid_iota_snbt: expected list data");
            List<Iota> elements = new ArrayList<>(list.size());
            for (Tag entry : list) {
                if (!(entry instanceof CompoundTag element))
                    throw new LuaException("invalid_iota_snbt: expected an Iota in the list");
                elements.add(decode(element, level, depth + 1));
            }
            return new ListIota(elements);
        }
        if (type != HexIotaTypes.NULL && type != HexIotaTypes.GARBAGE && type != HexIotaTypes.DOUBLE
            && type != HexIotaTypes.BOOLEAN && type != HexIotaTypes.VEC3 && type != HexIotaTypes.PATTERN)
            throw new LuaException("unsupported_iota_type");
        Iota iota = type.deserialize(data, level);
        if (iota == null || iota.getType() != type)
            throw new LuaException("invalid_iota_snbt: data does not match type");
        return iota;
    }

    private static Object[] failRead(String code) { return new Object[] { null, code }; }
    private static Object[] failWrite(String code) { return new Object[] { false, code }; }
}
