package dev.lz.cchexplugin.client;

import at.petrak.hexcasting.common.lib.HexItems;
import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dev.lz.cchexplugin.CcHexPlugin;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.util.Map;

@Mod.EventBusSubscriber(modid = CcHexPlugin.MOD_ID, value = Dist.CLIENT)
public final class PatternEditorControls {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final KeyMapping OPEN_EDITOR = new KeyMapping(
        "key.cc_hex_plugin.pattern_editor", KeyConflictContext.IN_GAME, InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_F9, "key.categories.cc_hex_plugin"
    );

    private static ClientLevel level;
    private static String worldKey;
    private static ItemStack previousScroll = ItemStack.EMPTY;
    private static LearnedPatterns learned;

    private PatternEditorControls() {}

    @Mod.EventBusSubscriber(modid = CcHexPlugin.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class KeyRegistration {
        private KeyRegistration() {}

        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent event) {
            event.register(OPEN_EDITOR);
        }
    }

    @SubscribeEvent
    public static void tick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        Minecraft minecraft = Minecraft.getInstance();
        if (level != minecraft.level) {
            level = minecraft.level;
            worldKey = null;
            previousScroll = ItemStack.EMPTY;
        }
        if (level == null || minecraft.player == null) return;
        if (worldKey == null) worldKey = PatternCatalog.worldKey(minecraft);

        collectScroll(minecraft);
        while (OPEN_EDITOR.consumeClick()) {
            if (minecraft.screen == null) openEditor(minecraft);
        }
    }

    private static void collectScroll(Minecraft minecraft) {
        ItemStack held = minecraft.player.getOffhandItem();
        if (!held.is(HexItems.SCROLL_LARGE) || worldKey == null) {
            previousScroll = ItemStack.EMPTY;
            return;
        }
        if (ItemStack.isSameItemSameTags(held, previousScroll)) return;
        var scroll = PatternCatalog.readScroll(held);
        if (scroll == null) return;
        previousScroll = held.copy();

        try {
            if (learned(minecraft).remember(worldKey, scroll)) {
                minecraft.player.displayClientMessage(
                    Component.translatable("gui.cc_hex_plugin.pattern.learned", scroll.name()), true);
            }
        } catch (IOException e) {
            LOGGER.warn("Could not record the great spell {}", scroll.id(), e);
            minecraft.player.displayClientMessage(
                Component.translatable("gui.cc_hex_plugin.pattern.learn_failed"), true);
        }
    }

    private static void openEditor(Minecraft minecraft) {
        Map<String, String> signatures = Map.of();
        Component warning = null;
        try {
            signatures = learned(minecraft).inWorld(worldKey);
        } catch (IOException e) {
            LOGGER.warn("Could not read recorded great spells", e);
            warning = Component.translatable("gui.cc_hex_plugin.pattern.learn_failed");
        }

        var categories = PatternCategories.read(minecraft.getResourceManager(), minecraft.getLanguageManager().getSelected());
        minecraft.setScreen(new PatternEditorScreen(
            PatternCatalog.entries(signatures, categories), CompilerWorkspace.directory(minecraft), warning));
    }

    private static LearnedPatterns learned(Minecraft minecraft) {
        if (learned == null) learned = new LearnedPatterns(CompilerWorkspace.defaultDirectory(minecraft));
        return learned;
    }
}
