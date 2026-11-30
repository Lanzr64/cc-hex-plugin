package dev.lz.cchexplugin.client;

import com.mojang.blaze3d.platform.InputConstants;
import dan200.computercraft.client.gui.AbstractComputerScreen;
import dev.lz.cchexplugin.CcHexPlugin;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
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

import java.nio.file.Path;
import java.util.List;

@Mod.EventBusSubscriber(modid = CcHexPlugin.MOD_ID, value = Dist.CLIENT)
public final class ComputerUploadControls {
    private static final Component OPEN_BUTTON = Component.translatable("gui.cc_hex_plugin.upload.open");
    private static final int BUTTON_HEIGHT = 20;
    private static final int GAP = 6;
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
    public static void addUploadButton(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof AbstractComputerScreen<?> computer)) return;

        UploadFileBrowser active = browserFor(computer);
        if (active != null) {
            active.resize(computer.getMinecraft(), computer.width, computer.height);
        }

        Component label = OPEN_BUTTON;
        int width = computer.getMinecraft().font.width(label) + 16;
        int left = computer.getGuiLeft();
        int top = computer.getGuiTop();
        int right = left + computer.getXSize();
        int bottom = top + computer.getYSize();
        int rightSpace = computer.width - right;
        int bottomSpace = computer.height - bottom;
        int x;
        int y = Math.max(1, top);
        if (rightSpace >= width + 2) {
            x = right + gap(rightSpace - width);
        } else if (bottomSpace >= BUTTON_HEIGHT + 2 && computer.width >= width + 2) {
            x = Math.max(1, Math.min(left, computer.width - width - 1));
            y = bottom + gap(bottomSpace - BUTTON_HEIGHT);
        } else if (rightSpace >= BUTTON_HEIGHT + 2) {
            label = Component.literal("↑");
            width = BUTTON_HEIGHT;
            x = right + gap(rightSpace - width);
        } else {
            return;
        }
        if (y + BUTTON_HEIGHT >= computer.height) return;

        event.addListener(Button.builder(label, button -> openBrowser(computer))
            .bounds(x, y, width, BUTTON_HEIGHT)
            .createNarration(ignored -> Component.translatable("gui.narrate.button", OPEN_BUTTON))
            .tooltip(Tooltip.create(Component.translatable(
                "gui.cc_hex_plugin.upload.shortcut", OPEN_UPLOAD.getTranslatedKeyMessage()
            )))
            .build());
    }

    private static int gap(int remaining) {
        return Math.min(GAP, remaining / 2);
    }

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
        if (browserFor(event.getScreen()) != null) browser = null;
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
        if (event.phase == TickEvent.Phase.END && browser != null) browser.tick();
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

    static void closeBrowser(UploadFileBrowser active) {
        if (browser != active) return;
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
        closeBrowser(active);
        computer.onFilesDrop(List.of(selected));
    }
}
