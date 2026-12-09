package dev.lz.cchexplugin.client;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import dan200.computercraft.client.gui.AbstractComputerScreen;
import dev.lz.cchexplugin.CcHexPlugin;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.client.settings.KeyConflictContext;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.EventPriority;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.List;

@Mod.EventBusSubscriber(modid = CcHexPlugin.MOD_ID, value = Dist.CLIENT)
public final class ComputerUploadControls {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final Component OPEN_BUTTON = Component.translatable("gui.cc_hex_plugin.upload.open");
    private static final Component MAP_BUTTON = Component.translatable("gui.cc_hex_plugin.upload.hex_map");
    private static final Component AUTO_MAP = Component.translatable("gui.cc_hex_plugin.upload.auto_hex_map");
    private static final Component EDITOR_BUTTON = Component.translatable("gui.cc_hex_plugin.editor.open");
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 6;
    private static final int ROW_GAP = 4;
    private static final KeyMapping OPEN_UPLOAD = new KeyMapping(
        "key.cc_hex_plugin.upload", KeyConflictContext.GUI, InputConstants.Type.KEYSYM,
        GLFW.GLFW_KEY_F8, "key.categories.cc_hex_plugin"
    );

    private static UploadFileBrowser browser;

    private ComputerUploadControls() {}

    @Mod.EventBusSubscriber(modid = CcHexPlugin.MOD_ID, value = Dist.CLIENT, bus = Mod.EventBusSubscriber.Bus.MOD)
    public static final class KeyRegistration {
        private KeyRegistration() {}

        @SubscribeEvent
        public static void register(RegisterKeyMappingsEvent event) {
            event.register(OPEN_UPLOAD);
        }
    }

    @SubscribeEvent
    public static void addComputerButtons(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AbstractComputerScreen<?> computer)) return;

        UploadFileBrowser active = browserFor(computer);
        if (active != null) {
            active.resize(computer.getMinecraft(), computer.width, computer.height);
        }

        var font = computer.getMinecraft().font;
        int uploadWidth = font.width(OPEN_BUTTON) + 16;
        int uploadRowWidth = uploadWidth + ROW_GAP + font.width(MAP_BUTTON) + 16;
        boolean withEditor = DesktopEditor.isAvailable();
        int width = Math.max(uploadRowWidth, font.width(AUTO_MAP) + 24);
        if (withEditor) width = Math.max(width, font.width(EDITOR_BUTTON) + 16);
        ActionArea area = actionArea(computer, width, withEditor ? 3 : 2);
        if (area == null && withEditor) {
            withEditor = false;
            area = actionArea(computer, width, 2);
        }
        if (area == null) return;

        int fileButtonWidth = area.compact() ? BUTTON_HEIGHT : uploadWidth;
        event.addListener(Button.builder(area.compact() ? Component.literal("↑") : OPEN_BUTTON,
                button -> openBrowser(computer))
            .bounds(area.x(), area.y(), fileButtonWidth, BUTTON_HEIGHT)
            .createNarration(ignored -> Component.translatable("gui.narrate.button", OPEN_BUTTON))
            .tooltip(Tooltip.create(Component.translatable(
                "gui.cc_hex_plugin.upload.shortcut", OPEN_UPLOAD.getTranslatedKeyMessage()
            )))
            .build());
        event.addListener(Button.builder(area.compact() ? Component.literal("M") : MAP_BUTTON,
                button -> uploadHexMap(computer))
            .bounds(area.x() + fileButtonWidth + ROW_GAP, area.y(),
                area.width() - fileButtonWidth - ROW_GAP, BUTTON_HEIGHT)
            .createNarration(ignored -> Component.translatable("gui.narrate.button", MAP_BUTTON))
            .tooltip(Tooltip.create(MAP_BUTTON))
            .build());
        Checkbox automatic = new Checkbox(area.x(), area.y() + BUTTON_HEIGHT + ROW_GAP,
            area.width(), BUTTON_HEIGHT, AUTO_MAP, HexMapUploads.enabled(computer.getMinecraft()), !area.compact()) {
            @Override
            public void onPress() {
                super.onPress();
                try {
                    HexMapUploads.setEnabled(computer.getMinecraft(), selected());
                } catch (IOException e) {
                    LOGGER.warn("Could not save automatic hexMap upload setting", e);
                    super.onPress();
                    computer.getMinecraft().player.displayClientMessage(Component.translatable(
                        "gui.cc_hex_plugin.upload.auto_save_failed"), false);
                }
            }
        };
        automatic.setTooltip(Tooltip.create(AUTO_MAP));
        event.addListener(automatic);
        if (withEditor) {
            boolean compact = area.compact();
            Component label = compact ? Component.literal("✎") : EDITOR_BUTTON;
            event.addListener(Button.builder(label, button -> openEditor(computer, button, label, compact))
                .bounds(area.x(), area.y() + 2 * (BUTTON_HEIGHT + ROW_GAP), area.width(), BUTTON_HEIGHT)
                .createNarration(ignored -> Component.translatable("gui.narrate.button", EDITOR_BUTTON))
                .tooltip(Tooltip.create(EDITOR_BUTTON))
                .build());
        }
    }

    private static ActionArea actionArea(AbstractComputerScreen<?> computer, int width, int rows) {
        int left = computer.getGuiLeft();
        int right = left + computer.getXSize();
        int bottom = computer.getGuiTop() + computer.getYSize();
        int rightSpace = computer.width - right;
        int bottomSpace = computer.height - bottom;
        int stackHeight = rows * BUTTON_HEIGHT + (rows - 1) * ROW_GAP;
        if (computer.height < stackHeight + 2) return null;
        int y = Math.max(1, Math.min(computer.getGuiTop(), computer.height - stackHeight - 1));
        if (rightSpace >= width + 2) {
            return new ActionArea(right + gap(rightSpace - width), y, width, false);
        }
        int compactWidth = 2 * BUTTON_HEIGHT + ROW_GAP;
        if (rightSpace >= compactWidth + 2) {
            return new ActionArea(right + gap(rightSpace - compactWidth), y, compactWidth, true);
        }
        if (bottomSpace >= stackHeight + 2 && computer.width >= width + 2) {
            int x = Math.max(1, Math.min(left, computer.width - width - 1));
            return new ActionArea(x, bottom + gap(bottomSpace - stackHeight), width, false);
        }
        if (bottomSpace >= stackHeight + 2 && computer.width >= compactWidth + 2) {
            int x = Math.max(1, Math.min(left, computer.width - compactWidth - 1));
            return new ActionArea(x, bottom + gap(bottomSpace - stackHeight), compactWidth, true);
        }
        return null;
    }

    private static int gap(int remaining) {
        return Math.min(GAP, remaining / 2);
    }

    private static void openEditor(AbstractComputerScreen<?> computer, Button button, Component label, boolean compact) {
        Minecraft minecraft = computer.getMinecraft();
        Component opening = Component.translatable("gui.cc_hex_plugin.editor.opening");
        button.active = false;
        button.setMessage(compact ? Component.literal("…") : opening);
        button.setTooltip(Tooltip.create(opening));
        DesktopEditor.open(minecraft).whenComplete((ignored, error) -> minecraft.execute(() -> {
            button.active = true;
            button.setMessage(label);
            if (error == null) {
                button.setTooltip(Tooltip.create(EDITOR_BUTTON));
                return;
            }
            LOGGER.warn("Could not open HexCast Editor", error);
            Component failure = Component.translatable("gui.cc_hex_plugin.editor.failed");
            button.setTooltip(Tooltip.create(failure));
            if (minecraft.player != null) minecraft.player.displayClientMessage(failure, false);
        }));
    }

    private record ActionArea(int x, int y, int width, boolean compact) {}

    @SubscribeEvent
    public static void renderBrowser(ScreenEvent.Render.Post event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active == null) return;

        var pose = event.getGuiGraphics().pose();
        pose.pushPose();
        try {
            pose.translate(0, 0, 500);
            active.renderWithTooltip(event.getGuiGraphics(), event.getMouseX(), event.getMouseY(), event.getPartialTick());
        } finally {
            pose.popPose();
        }
    }

    @SubscribeEvent
    public static void discardBrowser(ScreenEvent.Closing event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active != null) {
            active.saveSearch();
            browser = null;
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void keyPressed(ScreenEvent.KeyPressed.Pre event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active != null) {
            event.setCanceled(true);
            active.keyPressed(event.getKeyCode(), event.getScanCode(), event.getModifiers());
        } else if (event.getScreen() instanceof AbstractComputerScreen<?> computer
            && OPEN_UPLOAD.isActiveAndMatches(InputConstants.getKey(event.getKeyCode(), event.getScanCode()))) {
            event.setCanceled(true);
            openBrowser(computer);
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void keyReleased(ScreenEvent.KeyReleased.Pre event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active == null) return;
        event.setCanceled(true);
        active.keyReleased(event.getKeyCode(), event.getScanCode(), event.getModifiers());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void characterTyped(ScreenEvent.CharacterTyped.Pre event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active == null) return;
        event.setCanceled(true);
        active.charTyped(event.getCodePoint(), event.getModifiers());
    }

    @SubscribeEvent
    public static void tickBrowser(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        if (browser != null) browser.tick();
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mousePressed(ScreenEvent.MouseButtonPressed.Pre event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active == null) return;
        event.setCanceled(true);
        active.mouseClicked(event.getMouseX(), event.getMouseY(), event.getButton());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mouseReleased(ScreenEvent.MouseButtonReleased.Pre event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active == null) return;
        event.setCanceled(true);
        active.mouseReleased(event.getMouseX(), event.getMouseY(), event.getButton());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mouseDragged(ScreenEvent.MouseDragged.Pre event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active == null) return;
        event.setCanceled(true);
        active.mouseDragged(event.getMouseX(), event.getMouseY(), event.getMouseButton(),
            event.getDragX(), event.getDragY());
    }

    @SubscribeEvent(priority = EventPriority.HIGHEST)
    public static void mouseScrolled(ScreenEvent.MouseScrolled.Pre event) {
        UploadFileBrowser active = browserFor(event.getScreen());
        if (active == null) return;
        event.setCanceled(true);
        active.mouseScrolled(event.getMouseX(), event.getMouseY(), event.getScrollDelta());
    }

    private static UploadFileBrowser browserFor(Screen screen) {
        return browser != null && browser.computer() == screen ? browser : null;
    }

    private static void openBrowser(AbstractComputerScreen<?> computer) {
        if (browserFor(computer) != null) return;

        Minecraft minecraft = computer.getMinecraft();
        GuiEventListener focused = computer.getFocused();
        computer.setFocused(null);
        browser = new UploadFileBrowser(computer, CompilerWorkspace.directory(minecraft), focused);
        browser.init(minecraft, computer.width, computer.height);
    }

    private static void uploadHexMap(AbstractComputerScreen<?> computer) {
        Minecraft minecraft = computer.getMinecraft();
        if (minecraft.screen != computer || minecraft.player == null
            || minecraft.player.containerMenu != computer.getMenu()) return;
        Path map = CompilerWorkspace.directory(minecraft).resolve("hexMap");
        if (available(minecraft, map)) computer.onFilesDrop(List.of(map));
    }

    private static boolean available(Minecraft minecraft, Path file) {
        if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) && Files.isReadable(file)) return true;
        minecraft.player.displayClientMessage(Component.translatable(
            "gui.cc_hex_plugin.upload.file_unavailable", file.toString()), false);
        return false;
    }

    static void closeBrowser(UploadFileBrowser active) {
        if (browser != active) return;
        active.saveSearch();
        browser = null;

        AbstractComputerScreen<?> computer = active.computer();
        computer.setDragging(false);
        GuiEventListener focused = active.previousFocus();
        if (focused == null || computer.children().contains(focused)) computer.setFocused(focused);
    }

    static void upload(UploadFileBrowser active, Path selected) {
        AbstractComputerScreen<?> computer = active.computer();
        Minecraft minecraft = computer.getMinecraft();
        if (browser != active || minecraft.screen != computer || minecraft.player == null
            || minecraft.player.containerMenu != computer.getMenu()) {
            closeBrowser(active);
            return;
        }
        Path map = active.directory().resolve("hexMap");
        boolean sendMap = HexMapUploads.enabled(minecraft) && HexMapUploads.hasEdits(map) && !map.equals(selected);
        if (sendMap && !available(minecraft, map)) return;
        closeBrowser(active);
        computer.onFilesDrop(sendMap ? List.of(map, selected) : List.of(selected));
    }
}
