package dev.lz.cchexplugin.client;

import at.petrak.hexcasting.api.HexAPI;
import at.petrak.hexcasting.api.casting.ActionRegistryEntry;
import at.petrak.hexcasting.api.casting.math.HexPattern;
import at.petrak.hexcasting.api.mod.HexTags;
import at.petrak.hexcasting.api.utils.HexUtils;
import at.petrak.hexcasting.common.items.storage.ItemScroll;
import at.petrak.hexcasting.common.lib.HexItems;
import at.petrak.hexcasting.xplat.IXplatAbstractions;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.storage.LevelResource;

import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class PatternCatalog {
    private PatternCatalog() {}

    static List<Entry> entries(Map<String, String> learned,
                               Map<ResourceLocation, Set<PatternCategories.Category>> categories) {
        var registry = IXplatAbstractions.INSTANCE.getActionRegistry();
        return registry.entrySet().stream()
            .map(action -> {
                var key = action.getKey();
                var id = key.location();
                String recorded = learned.get(id.toString());
                boolean perWorld = recorded != null || HexUtils.isOfTag(registry, key, HexTags.Actions.PER_WORLD_PATTERN);
                String signature = perWorld ? recorded : action.getValue().prototype().anglesSignature();
                var groups = new HashSet<>(categories.getOrDefault(id, Set.of()));
                if (perWorld) groups.add(PatternCategories.GREAT_SPELLS);
                if (groups.isEmpty()) groups.add(PatternCategories.UNCATEGORIZED);
                return new Entry(id, name(key), signature, perWorld, Set.copyOf(groups));
            })
            .sorted(Comparator.comparing((Entry entry) -> entry.name().getString(), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(entry -> entry.id().toString()))
            .toList();
    }

    static Scroll readScroll(ItemStack stack) {
        var tag = stack.getTag();
        if (!stack.is(HexItems.SCROLL_LARGE) || tag == null || !tag.contains(ItemScroll.TAG_OP_ID, Tag.TAG_STRING)
            || !tag.contains(ItemScroll.TAG_PATTERN, Tag.TAG_COMPOUND)) return null;

        ResourceLocation id = ResourceLocation.tryParse(tag.getString(ItemScroll.TAG_OP_ID));
        if (id == null) return null;
        var registry = IXplatAbstractions.INSTANCE.getActionRegistry();
        var key = ResourceKey.create(registry.key(), id);
        var action = registry.getHolder(key).orElse(null);
        if (action == null) return null;
        // Some 0.11.1 prereleases omit the action tag. A large scroll with an op ID still supplies its signature.
        var perWorld = HexTags.Actions.PER_WORLD_PATTERN;
        if (!action.is(perWorld) && registry.getTag(perWorld).filter(tagged -> tagged.size() > 0).isPresent()) return null;

        var patternTag = tag.getCompound(ItemScroll.TAG_PATTERN);
        if (!HexPattern.isPattern(patternTag)) return null;
        try {
            String signature = HexPattern.fromNBT(patternTag).anglesSignature();
            return isSignature(signature) ? new Scroll(id, name(key), signature) : null;
        } catch (IllegalArgumentException | IndexOutOfBoundsException e) {
            return null;
        }
    }

    static String worldKey(Minecraft minecraft) {
        if (minecraft.getSingleplayerServer() != null) {
            return "save:" + minecraft.getSingleplayerServer().getWorldPath(LevelResource.ROOT)
                .toAbsolutePath().normalize().getFileName();
        }
        var server = minecraft.getCurrentServer();
        if (server == null || server.ip.isBlank()) return null;
        var address = ServerAddress.parseString(server.ip);
        return "server:" + address.getHost().toLowerCase(Locale.ROOT) + "/" + address.getPort();
    }

    static boolean isSignature(String signature) {
        return signature.chars().allMatch(angle -> "qweasd".indexOf(angle) >= 0);
    }

    private static Component name(ResourceKey<ActionRegistryEntry> key) {
        String translation = HexAPI.instance().getActionI18nKey(key);
        return Component.translatableWithFallback(translation, key.location().toString());
    }

    record Entry(ResourceLocation id, Component name, String signature, boolean perWorld,
                 Set<PatternCategories.Category> categories) {}

    record Scroll(ResourceLocation id, Component name, String signature) {}
}
