package dev.lz.cchexplugin;

import at.petrak.hexcasting.api.casting.iota.*;
import at.petrak.hexcasting.api.casting.math.HexDir;
import at.petrak.hexcasting.api.casting.math.HexPattern;
import at.petrak.hexcasting.common.lib.hex.HexIotaTypes;
import dan200.computercraft.api.lua.LuaException;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Map;
import java.util.List;

final class IotaLuaCodec {
    private IotaLuaCodec() {}

    static Object toLua(Iota iota) {
        if (iota instanceof ListIota list) {
            var result = new ArrayList<>();
            for (Iota element : list.getList()) result.add(toLua(element));
            return result;
        }
        if (iota instanceof DoubleIota number) return number.getDouble();
        if (iota instanceof BooleanIota bool) return bool.getBool();
        if (iota instanceof NullIota) return Map.of("null", true);
        if (iota instanceof GarbageIota) return Map.of("garbage", true);
        if (iota instanceof Vec3Iota vector) {
            Vec3 v = vector.getVec3();
            return Map.of("x", v.x, "y", v.y, "z", v.z);
        }
        if (iota instanceof PatternIota pattern) {
            HexPattern p = pattern.getPattern();
            return Map.of("startDir", p.getStartDir().toString(), "angles", p.anglesSignature());
        }
        return Map.of("type", HexIotaTypes.REGISTRY.getKey(iota.getType()).toString(),
            "snbt", IotaType.serialize(iota).toString());
    }

    static Iota fromLua(Object value, ServerLevel level) throws LuaException {
        Iota result = decode(value, level, 0, new int[] { 0 });
        if (IotaType.isTooLargeToSerialize(List.of(result))) throw invalid();
        return result;
    }

    private static Iota decode(Object value, ServerLevel level, int depth, int[] count) throws LuaException {
        if (depth > 16 || ++count[0] > HexIotaTypes.MAX_SERIALIZATION_TOTAL)
            throw new LuaException("invalid_iota_argument: Iota is too large or deeply nested");
        if (value == null) return new NullIota();
        if (value instanceof Number) return new DoubleIota(number(value));
        if (value instanceof Boolean bool) return new BooleanIota(bool);
        if (value instanceof String snbt) return IotaService.parse(snbt, level);
        if (!(value instanceof Map<?, ?> table)) throw invalid();
        if (table.get("snbt") instanceof String snbt) return IotaService.parse(snbt, level);
        if (table.size() == 1 && Boolean.TRUE.equals(table.get("null"))) return new NullIota();
        if (table.size() == 1 && Boolean.TRUE.equals(table.get("garbage"))) return new GarbageIota();
        if (table.size() == 3 && table.containsKey("x") && table.containsKey("y") && table.containsKey("z")) {
            return new Vec3Iota(new Vec3(number(table.get("x")), number(table.get("y")), number(table.get("z"))));
        }
        if (table.size() == 2 && table.get("startDir") instanceof String direction
            && table.get("angles") instanceof String angles) {
            if (angles.length() > 262_144) throw invalid();
            try {
                HexDir start = HexDir.fromString(direction);
                if (start == null) throw invalid();
                return new PatternIota(HexPattern.fromAngles(angles, start));
            } catch (IllegalArgumentException | IllegalStateException | IndexOutOfBoundsException e) {
                throw new LuaException("invalid_iota_argument: invalid pattern");
            }
        }
        for (Object key : table.keySet()) {
            if (!(key instanceof Number index) || index.doubleValue() % 1 != 0
                || index.doubleValue() < 1 || index.doubleValue() > table.size()) throw invalid();
        }
        var elements = new ArrayList<Iota>(table.size());
        for (int i = 1; i <= table.size(); i++) {
            if (!table.containsKey((double) i)) throw invalid();
            elements.add(decode(table.get((double) i), level, depth + 1, count));
        }
        return new ListIota(elements);
    }

    private static double number(Object value) throws LuaException {
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) throw invalid();
        return number.doubleValue();
    }

    private static LuaException invalid() {
        return new LuaException("invalid_iota_argument: expected an Iota value or a consecutive list starting at 1");
    }
}
