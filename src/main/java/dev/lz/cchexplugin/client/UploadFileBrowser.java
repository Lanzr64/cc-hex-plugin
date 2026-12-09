package dev.lz.cchexplugin.client;

import com.mojang.logging.LogUtils;
import dan200.computercraft.client.gui.AbstractComputerScreen;
import dan200.computercraft.shared.computer.core.ComputerFamily;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Checkbox;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

final class UploadFileBrowser extends Screen {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int PADDING = 12;
    private static final int SEARCH_TOP = 29;
    private static final int SEARCH_HEIGHT = 18;
    private static final int LIST_TOP = 75;
    private static final int FOOTER_HEIGHT = 35;
    private static final int ROW_HEIGHT = 13;
    private static final int BUTTON_HEIGHT = 17;
    private static final int TERMINAL = 0xff111311;
    private static final int CONTROL = 0xff1b201b;
    private static final int DIVIDER = 0xff3c4138;
    private static final int TEXT = 0xffe9ece7;
    private static final int MUTED = 0xffa2a99f;
    private static final int WARNING = 0xffffb074;
    private static final Palette NORMAL = new Palette(0xff8f9690, 0xffc8cec6, 0xff454d46, 0xffdbe8d8, 0xff333e34);
    private static final Palette ADVANCED = new Palette(0xffa6a452, 0xffd7d789, 0xff545525, 0xfff3e87a, 0xff403d22);
    private static final String TRANSLATION_PREFIX = "gui.cc_hex_plugin.upload.";

    private final AbstractComputerScreen<?> computer;
    private final Path directory;
    private final GuiEventListener previousFocus;
    private final Palette palette;
    private final Path searchSettingsFile;
    private final Set<Path> expanded = new HashSet<>();
    private final Set<Path> collapsedResults = new HashSet<>();
    private List<WorkspaceEntry> entries = List.of();
    private Path selected;
    private Component error;
    private String query = "";
    private boolean rememberSearch;
    private boolean searchSettingsChanged;
    private boolean started;
    private boolean loading;
    private FileList list;
    private EditBox search;
    private Button cancel;
    private Button upload;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;

    UploadFileBrowser(AbstractComputerScreen<?> computer, Path directory, GuiEventListener previousFocus) {
        super(label("title"));
        this.computer = computer;
        this.directory = directory.toAbsolutePath().normalize();
        this.previousFocus = previousFocus;
        this.palette = computer.getMenu().getFamily() == ComputerFamily.ADVANCED ? ADVANCED : NORMAL;
        this.searchSettingsFile = computer.getMinecraft().gameDirectory.toPath()
            .resolve("config/cc-hex-plugin-upload-search.json");
        var settings = UploadSearchSettings.load(searchSettingsFile);
        this.rememberSearch = settings.enabled();
        this.query = settings.query();
    }

    AbstractComputerScreen<?> computer() {
        return computer;
    }

    GuiEventListener previousFocus() {
        return previousFocus;
    }

    Path directory() {
        return directory;
    }

    private void loadWorkspace(Component previousError, boolean initial) {
        loading = true;
        upload.active = false;
        CompletableFuture.supplyAsync(() -> {
            try {
                Files.createDirectories(directory);
                return readDirectory(directory);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }, Util.ioPool()).whenCompleteAsync((result, failure) -> {
            loading = false;
            if (failure == null) {
                entries = result;
                error = previousError;
            } else {
                LOGGER.warn("Could not read the HexCastCompiler workspace {}", directory, failure);
                entries = List.of();
                error = label("read_failed");
            }
            if (initial && panelHeight() != panelHeight) resize(minecraft, width, height);
            else list.loadFiles(false);
        }, minecraft);
    }

    private static List<WorkspaceEntry> readDirectory(Path folder) throws IOException {
        List<Path> paths;
        try (var stream = Files.list(folder)) {
            paths = stream.toList();
        }
        List<WorkspaceEntry> result = new ArrayList<>();
        for (Path path : paths) {
            var attributes = attributes(path);
            if (attributes == null || attributes.isOther()) continue;
            if (attributes.isDirectory()) {
                String name = fileName(path);
                if (name.startsWith(".") || name.equalsIgnoreCase("node_modules")) continue;
                List<WorkspaceEntry> children;
                try { children = readDirectory(path); }
                catch (IOException | UncheckedIOException | SecurityException e) {
                    LOGGER.debug("Could not read the HexCastCompiler directory {}", path, e);
                    children = List.of();
                }
                result.add(new WorkspaceEntry(path, children));
            } else if (attributes.isRegularFile() && isUploadableName(path)) {
                result.add(new WorkspaceEntry(path, null));
            }
        }
        result.sort(Comparator.comparing(WorkspaceEntry::isFile)
            .thenComparing(entry -> fileName(entry.path()), String.CASE_INSENSITIVE_ORDER)
            .thenComparing(entry -> fileName(entry.path())));
        return result;
    }

    private static String fileName(Path file) {
        return file.getFileName().toString();
    }

    private static BasicFileAttributes attributes(Path path) {
        try { return Files.readAttributes(path, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS); }
        catch (IOException | SecurityException e) { return null; }
    }

    private static boolean isUploadableName(Path file) {
        String name = fileName(file);
        return name.equals("hexMap") || name.toLowerCase(Locale.ROOT).endsWith(".hex");
    }

    private boolean isAvailable(Path file) {
        if (!file.startsWith(directory) || !isUploadableName(file)
            || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS) || !Files.isReadable(file)) return false;
        for (Path parent = file.getParent(); !parent.equals(directory); parent = parent.getParent()) {
            var attributes = attributes(parent);
            if (attributes == null || !attributes.isDirectory() || attributes.isOther()) return false;
        }
        return true;
    }

    private int panelHeight() {
        int rows = Math.min(12, Math.max(5, entries.size()));
        return Math.min(height - 16, LIST_TOP + 4 + rows * ROW_HEIGHT + FOOTER_HEIGHT);
    }

    @Override
    protected void init() {
        panelWidth = Math.min(width - 16, 334);
        panelHeight = panelHeight();
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;

        int buttonWidth = Math.min(74, (panelWidth - 3 * PADDING) / 2);
        int buttonY = top + panelHeight - PADDING - BUTTON_HEIGHT;
        int uploadX = left + panelWidth - PADDING - buttonWidth;
        upload = new TerminalButton(uploadX, buttonY, buttonWidth, label("send"), button -> uploadSelected(), true);
        cancel = new TerminalButton(uploadX - buttonWidth - 7, buttonY, buttonWidth,
            Component.translatable("gui.cancel"), button -> onClose(), false);

        search = addRenderableWidget(new EditBox(font, left + PADDING + 15, top + SEARCH_TOP + 5,
            panelWidth - 2 * PADDING - 20, 12, label("search")));
        search.setBordered(false);
        search.setTextColor(TEXT);
        search.setMaxLength(UploadSearchSettings.MAX_QUERY_LENGTH);
        search.setHint(label("search"));
        search.setValue(query);
        search.setResponder(value -> {
            query = value;
            if (rememberSearch) searchSettingsChanged = true;
            collapsedResults.clear();
            list.loadFiles(true);
        });

        list = addRenderableWidget(new FileList());
        list.loadFiles(false);
        addRenderableWidget(new Checkbox(left + PADDING, top + SEARCH_TOP + SEARCH_HEIGHT + 3,
            panelWidth - 2 * PADDING, 20, label("remember_search"), rememberSearch) {
            @Override
            public void onPress() {
                super.onPress();
                rememberSearch = selected();
                searchSettingsChanged = true;
            }
        });
        addRenderableWidget(cancel);
        addRenderableWidget(upload);
        setInitialFocus(search);
        if (!started) {
            started = true;
            loadWorkspace(null, true);
        }
    }

    @Override
    public void tick() {
        search.tick();
    }

    private void uploadSelected() {
        if (selected == null || loading) return;

        if (!isAvailable(selected)) {
            String name = fileName(selected);
            selected = null;
            loadWorkspace(label("file_unavailable", name), false);
            return;
        }
        ComputerUploadControls.upload(this, selected);
    }

    @Override
    public void onClose() {
        ComputerUploadControls.closeBrowser(this);
    }

    void saveSearch() {
        if (!searchSettingsChanged) return;
        try {
            new UploadSearchSettings(rememberSearch, query).save(searchSettingsFile);
            searchSettingsChanged = false;
        } catch (IOException e) {
            LOGGER.warn("Could not save upload search settings", e);
            if (minecraft.player != null) minecraft.player.displayClientMessage(label("search_save_failed"), false);
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderFrame(graphics);
        int x = left + PADDING;
        int textWidth = panelWidth - 2 * PADDING;
        int searchY = top + SEARCH_TOP;
        int footerTop = top + panelHeight - FOOTER_HEIGHT;
        graphics.drawString(font, fit(title.getString(), textWidth), x, top + PADDING + 2, palette.accent());
        graphics.fill(x, searchY, x + textWidth, searchY + SEARCH_HEIGHT, CONTROL);
        graphics.renderOutline(x, searchY, textWidth, SEARCH_HEIGHT, search.isFocused() ? palette.accent() : DIVIDER);
        graphics.drawString(font, ">", x + 5, searchY + 5, palette.accent(), false);
        graphics.fill(x, footerTop, x + textWidth, footerTop + 1, DIVIDER);
        super.render(graphics, mouseX, mouseY, partialTick);

        if (list.children().isEmpty() && (loading || error == null)) {
            graphics.drawWordWrap(font, label(loading ? "loading" : entries.isEmpty() ? "empty" : "no_results"),
                x + 5, top + LIST_TOP + 6, textWidth - 10, MUTED);
        }

        int statusY = cancel.getY() + 5;
        int statusWidth = cancel.getX() - x - 7;
        Component footer = error != null ? error : label("file_count", list.visibleFiles);
        graphics.drawString(font, fit(footer.getString(), statusWidth), x, statusY, error == null ? MUTED : WARNING);
        if (error != null && font.width(error) > statusWidth && mouseX >= x && mouseX < x + statusWidth
            && mouseY >= statusY && mouseY < statusY + font.lineHeight) {
            graphics.renderTooltip(font, error, mouseX, mouseY);
        }
    }

    private void renderFrame(GuiGraphics graphics) {
        int right = left + panelWidth;
        int bottom = top + panelHeight;
        graphics.fill(0, 0, width, height, 0x88000000);
        graphics.fill(left + 3, top + 3, right + 3, bottom + 3, 0x70000000);
        graphics.fill(left + 2, top, right - 2, bottom, palette.face());
        graphics.fill(left, top + 2, right, bottom - 2, palette.face());
        graphics.fill(left + 2, top, right - 2, top + 1, palette.highlight());
        graphics.fill(left, top + 2, left + 1, bottom - 2, palette.highlight());
        graphics.fill(left + 2, bottom - 1, right - 2, bottom, palette.shadow());
        graphics.fill(right - 1, top + 2, right, bottom - 2, palette.shadow());
        graphics.renderOutline(left + 4, top + 4, panelWidth - 8, panelHeight - 8, palette.shadow());
        graphics.fill(left + 5, top + 5, right - 5, bottom - 5, TERMINAL);
    }

    private String fit(String text, int maxWidth) {
        if (maxWidth < font.width("…")) return "";
        return font.width(text) <= maxWidth ? text : font.plainSubstrByWidth(text, maxWidth - font.width("…")) + "…";
    }

    private static Component label(String key, Object... args) {
        return Component.translatable(TRANSLATION_PREFIX + key, args);
    }

    private record Palette(int face, int highlight, int shadow, int accent, int selection) {}

    private record WorkspaceEntry(Path path, List<WorkspaceEntry> children) {
        boolean isFile() { return children == null; }
    }

    private final class TerminalButton extends Button {
        private final boolean primary;

        TerminalButton(int x, int y, int width, Component label, OnPress press, boolean primary) {
            super(x, y, width, BUTTON_HEIGHT, label, press, DEFAULT_NARRATION);
            this.primary = primary;
        }

        @Override
        protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            boolean highlighted = active && isHoveredOrFocused();
            int textColor = !active ? MUTED : primary || highlighted ? palette.accent() : TEXT;
            int border = active && (primary || highlighted) ? palette.accent() : DIVIDER;
            graphics.fill(getX(), getY(), getX() + getWidth(), getY() + getHeight(),
                highlighted ? palette.selection() : CONTROL);
            graphics.renderOutline(getX(), getY(), getWidth(), getHeight(), border);
            renderString(graphics, font, textColor);
        }
    }

    private final class FileList extends ObjectSelectionList<FileEntry> {
        private int visibleFiles;

        FileList() {
            super(UploadFileBrowser.this.minecraft, panelWidth - 2 * PADDING, UploadFileBrowser.this.height,
                UploadFileBrowser.this.top + LIST_TOP, UploadFileBrowser.this.top + panelHeight - FOOTER_HEIGHT,
                ROW_HEIGHT);
            setLeftPos(left + PADDING);
            setRenderBackground(false);
            setRenderTopAndBottom(false);
            setRenderSelection(false);
            centerListVertically = false;
        }

        void loadFiles(boolean resetScroll) {
            Path previous = selected;
            double scroll = resetScroll ? 0 : getScrollAmount();
            setFocused(null);
            clearEntries();
            setSelected(null);
            String needle = query.strip().replace('\\', '/').toLowerCase(Locale.ROOT);
            List<FileEntry> rows = new ArrayList<>();
            for (WorkspaceEntry entry : entries) append(rows, entry, 0, needle);
            visibleFiles = 0;
            for (FileEntry entry : rows) {
                addEntry(entry);
                if (entry.node.isFile()) visibleFiles++;
                if (entry.node.path().equals(previous)) setSelected(entry);
            }
            setScrollAmount(scroll);
            if (resetScroll && getSelected() != null) ensureVisible(getSelected());
        }

        private void append(List<FileEntry> rows, WorkspaceEntry node, int depth, String needle) {
            boolean matching = relativePath(node.path()).toLowerCase(Locale.ROOT).contains(needle);
            if (node.isFile()) {
                if (matching) rows.add(new FileEntry(node, depth, false));
                return;
            }
            var path = node.path();
            boolean searching = !needle.isEmpty();
            boolean open = searching ? !collapsedResults.contains(path) : expanded.contains(path);
            int row = rows.size();
            rows.add(new FileEntry(node, depth, open));
            if (open || searching) {
                for (WorkspaceEntry child : node.children()) append(rows, child, depth + 1, needle);
            }
            if (!matching && rows.size() == row + 1) rows.remove(row);
            else if (!open) rows.subList(row + 1, rows.size()).clear();
        }

        private void toggleFolder(FileEntry entry) {
            var path = entry.node.path();
            if (query.isBlank()) {
                if (entry.open) expanded.remove(path);
                else expanded.add(path);
            } else {
                if (entry.open) collapsedResults.add(path);
                else collapsedResults.remove(path);
            }
            loadFiles(false);
            for (FileEntry row : children()) {
                if (!row.node.path().equals(path)) continue;
                setSelected(row);
                setFocused(row);
                break;
            }
        }

        @Override
        public boolean mouseClicked(double x, double y, int button) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT && isMouseOver(x, y)) {
                FileEntry entry = getEntryAtPosition(x, y);
                if (entry != null && !entry.node.isFile()) {
                    toggleFolder(entry);
                    return true;
                }
            }
            return super.mouseClicked(x, y, button);
        }

        @Override
        public boolean keyPressed(int key, int scanCode, int modifiers) {
            FileEntry row = getSelected();
            if (row != null && !row.node.isFile() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_SPACE
                || (key == GLFW.GLFW_KEY_LEFT && row.open) || (key == GLFW.GLFW_KEY_RIGHT && !row.open))) {
                toggleFolder(row);
                return true;
            }
            return super.keyPressed(key, scanCode, modifiers);
        }

        @Override
        public void setSelected(FileEntry entry) {
            super.setSelected(entry);
            selected = entry == null || !entry.node.isFile() ? null : entry.node.path();
            upload.active = selected != null && !loading;
        }

        @Override
        public int getRowWidth() {
            return getWidth() - 12;
        }

        @Override
        protected int getScrollbarPosition() {
            return getRight() - 6;
        }
    }

    private String relativePath(Path path) {
        return directory.relativize(path).toString().replace(path.getFileSystem().getSeparator(), "/");
    }

    private final class FileEntry extends ObjectSelectionList.Entry<FileEntry> {
        private final WorkspaceEntry node;
        private final int depth;
        private final boolean open;

        FileEntry(WorkspaceEntry node, int depth, boolean open) {
            this.node = node;
            this.depth = depth;
            this.open = open;
        }

        @Override
        public void render(GuiGraphics graphics, int index, int y, int x, int rowWidth, int rowHeight,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            boolean current = list.getSelected() == this;
            if (current || hovered) {
                graphics.fill(x, y - 1, x + rowWidth, y + ROW_HEIGHT - 2,
                    current ? palette.selection() : 0xff242a24);
            }
            int indent = Math.min(depth * 10, Math.max(0, rowWidth - 68));
            if (!node.isFile() || current) {
                String marker = node.isFile() ? ">" : open ? "-" : "+";
                graphics.drawString(font, marker, x + indent + 3, y + 1, palette.accent(), false);
            }
            graphics.drawString(font, fit(fileName(node.path()), rowWidth - indent - 18), x + indent + 14, y + 1,
                current || !node.isFile() ? palette.accent() : TEXT, false);
        }

        @Override
        public boolean mouseClicked(double x, double y, int button) {
            if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
            list.setSelected(this);
            return true;
        }

        @Override
        public Component getNarration() {
            String name = relativePath(node.path());
            return node.isFile() ? Component.literal(name) : label(open ? "directory_expanded" : "directory_collapsed", name);
        }
    }
}
