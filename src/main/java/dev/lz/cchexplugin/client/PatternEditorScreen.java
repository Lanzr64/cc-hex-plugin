package dev.lz.cchexplugin.client;

import at.petrak.hexcasting.api.casting.math.HexDir;
import at.petrak.hexcasting.api.casting.math.HexPattern;
import at.petrak.hexcasting.client.gui.PatternTooltipComponent;
import at.petrak.hexcasting.common.misc.PatternTooltip;
import net.minecraft.ChatFormatting;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.ObjectSelectionList;
import net.minecraft.client.gui.screens.ConfirmScreen;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.util.tinyfd.TinyFileDialogs;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

final class PatternEditorScreen extends Screen {
    private static final String PREFIX = "gui.cc_hex_plugin.pattern.";
    private static final int MARGIN = 12;
    private static final int GAP = 6;
    private static final int BUTTON_HEIGHT = 20;
    private static final int TAB_TOP = 34;
    private static final int SEARCH_TOP = 62;
    private static final int LIST_TOP = 88;
    private static final int PREVIEW_TOP = 92;
    private static final int ROW_HEIGHT = 17;

    private final PatternTree tree;
    private final Map<String, PatternCatalog.Entry> patternsBySignature = new HashMap<>();
    private final Map<Tab, String> searches = new EnumMap<>(Tab.class);
    private final Set<String> expandedFolders = new HashSet<>();
    private final Set<String> collapsedMatches = new HashSet<>();
    private Path workspace;
    private HexMapFile file;
    private HexMapFile.Snapshot saved;
    private HexMapFile.Snapshot edited;
    private Component status;
    private Tab tab = Tab.ALL;
    private Selection selection;
    private String input = "";
    private String originalInput = "";
    private PatternList list;
    private Button save;
    private Button activeTab;
    private EditBox mapping;
    private int pathWidth;
    private int rightStart;
    private int rightWidth;
    private PatternTooltipComponent preview;

    PatternEditorScreen(List<PatternCatalog.Entry> catalog, Path workspace, Component status) {
        super(label("title"));
        this.status = status;
        this.tree = new PatternTree(catalog);
        for (var entry : catalog) {
            if (entry.signature() != null) patternsBySignature.putIfAbsent(entry.signature(), entry);
        }
        loadWorkspace(workspace);
    }

    private void loadWorkspace(Path directory) {
        workspace = directory;
        file = new HexMapFile(directory);
        saved = edited = null;
        try {
            saved = edited = file.read();
        } catch (IOException e) {
            showError("read_failed", e.getMessage());
        }
    }

    @Override
    protected void init() {
        int contentWidth = width - 2 * MARGIN;
        int listWidth = (contentWidth - MARGIN) / 2;
        rightStart = MARGIN + listWidth + MARGIN;
        rightWidth = width - rightStart - MARGIN;

        Component exitLabel = label("exit");
        Component saveLabel = label("save");
        Component folderLabel = label("open_folder");
        Component chooseLabel = label("choose_folder");
        int exitWidth = headerButtonWidth(exitLabel);
        int saveWidth = headerButtonWidth(saveLabel);
        int folderLimit = Math.max(1, (contentWidth - exitWidth - saveWidth - 4 * GAP - 24) / 2);
        int folderWidth = Math.min(headerButtonWidth(folderLabel), folderLimit);
        int chooseWidth = Math.min(headerButtonWidth(chooseLabel), folderLimit);
        int exitX = width - MARGIN - exitWidth;
        int saveX = exitX - GAP - saveWidth;
        int folderX = saveX - GAP - folderWidth;
        int chooseX = folderX - GAP - chooseWidth;
        pathWidth = chooseX - MARGIN - GAP;
        addRenderableWidget(Button.builder(chooseLabel, button -> chooseWorkspace())
            .bounds(chooseX, 8, chooseWidth, BUTTON_HEIGHT).build());
        addRenderableWidget(Button.builder(folderLabel, button -> openWorkspace())
            .bounds(folderX, 8, folderWidth, BUTTON_HEIGHT).build());
        save = addRenderableWidget(Button.builder(saveLabel, button -> saveChanges(() -> {}))
            .bounds(saveX, 8, saveWidth, BUTTON_HEIGHT).build());
        addRenderableWidget(Button.builder(exitLabel, button -> onClose())
            .bounds(exitX, 8, exitWidth, BUTTON_HEIGHT).build());

        int tabWidth = (contentWidth - GAP) / 2;
        addTab(Tab.ALL, "all_tab", MARGIN, tabWidth);
        addTab(Tab.MAP, "map_tab", MARGIN + tabWidth + GAP, contentWidth - tabWidth - GAP);

        EditBox search = addRenderableWidget(new EditBox(font, MARGIN, SEARCH_TOP, listWidth, BUTTON_HEIGHT,
            label("search")));
        search.setMaxLength(128);
        search.setHint(label(tab == Tab.ALL ? "search" : "search_map"));
        search.setValue(searches.getOrDefault(tab, ""));
        search.setResponder(query -> {
            searches.put(tab, query);
            collapsedMatches.clear();
            rebuildList(true);
        });

        list = addRenderableWidget(new PatternList(listWidth));
        mapping = addRenderableWidget(new EditBox(font, rightStart, height - 44, rightWidth, BUTTON_HEIGHT,
            label("key")));
        mapping.setHint(label("key"));
        mapping.setResponder(value -> {
            if (!value.equals(input)) status = null;
            input = value;
            updateSaveButton();
        });
        updateMappingBox();
        rebuildList(true);
        setInitialFocus(hasPendingInput() ? mapping : search);
    }

    private int headerButtonWidth(Component label) {
        return Math.max(40, font.width(label) + 14);
    }

    private void addTab(Tab target, String key, int x, int tabWidth) {
        Button button = addRenderableWidget(Button.builder(label(key), ignored -> changeTab(target))
            .bounds(x, TAB_TOP, tabWidth, BUTTON_HEIGHT).build());
        button.active = tab != target;
        if (!button.active) activeTab = button;
    }

    private void changeTab(Tab target) {
        applyInput(() -> {
            tab = target;
            setSelection(null);
            rebuildWidgets();
        });
    }

    private String searchQuery() {
        return searches.getOrDefault(tab, "").strip().toLowerCase(Locale.ROOT);
    }

    private void rebuildList(boolean resetScroll) {
        double scroll = resetScroll ? 0 : list.getScrollAmount();
        list.reset();
        String query = searchQuery();
        if (tab == Tab.ALL) {
            for (var row : tree.visibleRows(query, folder -> isExpanded(folder, query))) {
                if (row.folder() != null) {
                    list.append(new PatternRow(row.folder(), null, row.depth(), isExpanded(row.folder(), query)));
                } else {
                    var pattern = row.pattern();
                    list.append(new PatternRow(null, new Selection(null, pattern, pattern.signature()),
                        row.depth(), false));
                }
            }
        } else if (edited != null) {
            edited.mappings().entrySet().stream().sorted(Map.Entry.comparingByKey(String.CASE_INSENSITIVE_ORDER
                .thenComparing(String::compareTo))).forEach(mapping -> {
                    String key = mapping.getKey();
                    String signature = mapping.getValue();
                    var pattern = patternsBySignature.get(signature);
                    if (PatternTree.contains(key, query) || PatternTree.contains(signature, query)
                        || (pattern != null && PatternTree.matchesPattern(pattern, query))) {
                        list.append(new PatternRow(null, new Selection(key, pattern, signature), 0, false));
                    }
                });
        }
        for (var row : list.children()) {
            if (selection != null && selection.equals(row.selection)) {
                list.setSelected(row);
                break;
            }
        }
        list.setScrollAmount(scroll);
    }

    private boolean isExpanded(PatternTree.Folder folder, String query) {
        return query.isEmpty() ? expandedFolders.contains(folder.id()) : !collapsedMatches.contains(folder.id());
    }

    private void toggleFolder(PatternTree.Folder folder) {
        var toggled = searchQuery().isEmpty() ? expandedFolders : collapsedMatches;
        if (!toggled.add(folder.id())) toggled.remove(folder.id());
        rebuildList(false);
    }

    private void choose(Selection next, PatternRow row) {
        if (next.equals(selection)) {
            list.setSelected(row);
            return;
        }
        applyInput(() -> {
            setSelection(next);
            rebuildList(false);
            if (list.getSelected() != null) list.showSelected();
        });
    }

    private void setSelection(Selection selected) {
        selection = selected;
        originalInput = selected != null && selected.mappingKey() != null ? selected.mappingKey() : "";
        input = originalInput;
        updateMappingBox();
        rebuildPreview();
    }

    private void updateMappingBox() {
        mapping.setMaxLength(Math.max(128, input.length()));
        mapping.setValue(input);
        mapping.setEditable(canEdit());
        updateSaveButton();
    }

    private boolean canEdit() {
        return edited != null && selection != null
            && (selection.mappingKey() != null || selection.signature() != null);
    }

    private boolean hasPendingInput() {
        return canEdit() && !input.equals(originalInput) && !input.strip().equals(originalInput)
            && (selection.mappingKey() != null || !input.isBlank());
    }

    private boolean isDirty() {
        return edited != null && (!edited.source().equals(saved.source()) || hasPendingInput());
    }

    private void updateSaveButton() {
        save.active = isDirty();
    }

    private void openWorkspace() {
        try {
            Files.createDirectories(workspace);
            Util.getPlatform().openFile(workspace.toFile());
        } catch (IOException e) {
            showError("open_folder_failed", e.getMessage());
        }
    }

    private void chooseWorkspace() {
        Path initial = Files.isDirectory(workspace) ? workspace : minecraft.gameDirectory.toPath().toAbsolutePath();
        String chosen = TinyFileDialogs.tinyfd_selectFolderDialog(label("choose_folder").getString(), initial.toString());
        if (chosen == null) return;
        try {
            requestWorkspace(Path.of(chosen).toAbsolutePath().normalize());
        } catch (InvalidPathException e) {
            showError("invalid_folder", chosen);
        }
    }

    private void requestWorkspace(Path directory) {
        if (workspace.equals(directory)) return;
        if (!Files.isDirectory(directory) || !Files.isReadable(directory)) {
            showError("invalid_folder", directory.toString());
        } else if (isDirty()) {
            minecraft.setScreen(new UnsavedPrompt(() -> switchWorkspace(directory), true));
        } else {
            switchWorkspace(directory);
        }
    }

    private void switchWorkspace(Path directory) {
        try {
            CompilerWorkspace.selectDirectory(minecraft, directory);
        } catch (IOException e) {
            showError("switch_folder_failed", e.getMessage());
            return;
        }
        status = null;
        loadWorkspace(directory);
        setSelection(null);
        rebuildWidgets();
    }

    private void deleteMapping(String keyword) {
        try {
            edited = edited.withoutMapping(keyword);
            if (selection != null && keyword.equals(selection.mappingKey())) setSelection(null);
            status = null;
            updateSaveButton();
            rebuildList(false);
        } catch (IOException e) {
            showError("save_failed", e.getMessage());
        }
    }

    private void applyInput(Runnable applied) {
        if (!hasPendingInput()) {
            applied.run();
            return;
        }

        String key = input.strip();
        if (!HexMapFile.validKeyword(key)) {
            showError("bad_key");
            return;
        }
        var target = selection;
        String previous = edited.existingMapping(key);
        if (target.mappingKey() != null && previous != null) {
            showError("rename_exists", key);
            return;
        }
        if (target.mappingKey() == null && previous != null && !previous.equals(target.signature())) {
            minecraft.setScreen(new ConfirmScreen(confirmed -> {
                minecraft.setScreen(this);
                if (confirmed) stage(target, key, applied);
            }, label("replace_title"), Component.translatable(PREFIX + "replace", key,
                displayAngles(previous), displayAngles(target.signature()))));
            return;
        }
        stage(target, key, applied);
    }

    private void stage(Selection target, String key, Runnable applied) {
        try {
            if (target.mappingKey() == null) {
                edited = edited.withMapping(key, target.signature());
                originalInput = key;
                updateMappingBox();
            } else {
                edited = edited.renameMapping(target.mappingKey(), key);
                setSelection(new Selection(key, target.pattern(), target.signature()));
                rebuildList(false);
            }
            status = null;
            applied.run();
        } catch (IOException e) {
            showError("save_failed", e.getMessage());
        }
    }

    private void saveChanges(Runnable afterSave) {
        applyInput(() -> {
            try {
                if (!edited.source().equals(saved.source())) {
                    saved = edited = file.save(saved, edited);
                    status = label("saved").withStyle(ChatFormatting.GREEN);
                }
                updateSaveButton();
                afterSave.run();
            } catch (IOException e) {
                showError("save_failed", e.getMessage());
            }
        });
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if ((keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) && mapping.isFocused()) {
            applyInput(() -> {});
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void onClose() {
        if (isDirty()) minecraft.setScreen(new UnsavedPrompt(() -> minecraft.setScreen(null), false));
        else super.onClose();
    }

    private void showError(String key, Object... arguments) {
        status = Component.translatable(PREFIX + key, arguments).withStyle(ChatFormatting.RED);
    }

    private void rebuildPreview() {
        preview = null;
        if (selection == null || selection.signature() == null
            || !PatternCatalog.isSignature(selection.signature())) return;

        var pattern = HexPattern.fromAngles(selection.signature(), HexDir.EAST);
        var background = selection.pattern() != null && selection.pattern().perWorld()
            ? PatternTooltipComponent.ANCIENT_BG : PatternTooltipComponent.PRISTINE_BG;
        preview = new PatternTooltipComponent(new PatternTooltip(pattern, background));
    }

    private void renderPreview(GuiGraphics graphics) {
        int top = PREVIEW_TOP + 4;
        int availableHeight = height - 82 - top;
        if (preview == null || availableHeight <= 0) return;

        int nativeWidth = preview.getWidth(font);
        int nativeHeight = preview.getHeight();
        float scale = Math.min((rightWidth - 8) / (float) nativeWidth, availableHeight / (float) nativeHeight);
        float x = rightStart + (rightWidth - nativeWidth * scale) / 2;
        float y = top + (availableHeight - nativeHeight * scale) / 2;

        graphics.flush();
        var pose = graphics.pose();
        pose.pushPose();
        try {
            pose.translate(x, y, 0);
            pose.scale(scale, scale, 1);
            preview.renderImage(font, 0, 0, graphics);
        } finally {
            pose.popPose();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderEditor(graphics, mouseX, mouseY, partialTick, true);
    }

    private void renderEditor(GuiGraphics graphics, int mouseX, int mouseY, float partialTick, boolean drawPreview) {
        renderBackground(graphics);
        int listWidth = rightStart - 2 * MARGIN;
        graphics.fill(MARGIN, LIST_TOP, MARGIN + listWidth, height - 24, 0xa0000000);
        graphics.fill(rightStart, SEARCH_TOP, rightStart + rightWidth, height - 50, 0xa0000000);
        graphics.fill(activeTab.getX(), TAB_TOP + BUTTON_HEIGHT, activeTab.getX() + activeTab.getWidth(),
            TAB_TOP + BUTTON_HEIGHT + 2, 0xffdfc1ff);
        super.render(graphics, mouseX, mouseY, partialTick);
        renderWorkspacePath(graphics, mouseX, mouseY);

        if (list.children().isEmpty() && (tab != Tab.MAP || edited != null)) {
            graphics.drawString(font, label("no_results"), MARGIN + 5, LIST_TOP + 5, 0xb0b0b0);
        }

        if (selection == null) {
            graphics.drawWordWrap(font, label("select"), rightStart + 4, PREVIEW_TOP, rightWidth - 8, 0xb0b0b0);
        } else {
            renderDetails(graphics, mouseX, mouseY, drawPreview);
        }

        Component footer = status;
        if (footer == null && isDirty()) footer = label("unsaved").withStyle(ChatFormatting.YELLOW);
        if (footer != null) {
            int y = height - 15;
            var color = footer.getStyle().getColor();
            drawDetail(graphics, footer.getString(), MARGIN, y, width - 2 * MARGIN,
                color == null ? 0xffffff : color.getValue(), mouseX, mouseY);
        }
    }

    private void renderWorkspacePath(GuiGraphics graphics, int mouseX, int mouseY) {
        int ellipsis = font.width("…");
        if (pathWidth < ellipsis) return;
        String path = workspace.toString();
        boolean clipped = font.width(path) > pathWidth;
        String caption = clipped ? "…" + font.plainSubstrByWidth(path, pathWidth - ellipsis, true) : path;
        graphics.drawString(font, caption, MARGIN, 14, 0xd0d0d0);
        if (clipped && mouseX >= MARGIN && mouseX < MARGIN + pathWidth && mouseY >= 8 && mouseY < 28) {
            graphics.renderTooltip(font, font.split(Component.literal(path), width - 30), mouseX, mouseY);
        }
    }

    private void renderDetails(GuiGraphics graphics, int mouseX, int mouseY, boolean drawPreview) {
        int x = rightStart + 4;
        int detailWidth = rightWidth - 8;
        var pattern = selection.pattern();
        String name = pattern == null ? selection.mappingKey() : PatternTree.name(pattern);
        drawDetail(graphics, name, x, SEARCH_TOP + 6, detailWidth, 0xffffff, mouseX, mouseY);
        if (pattern != null) {
            drawDetail(graphics, pattern.id().toString(), x, SEARCH_TOP + 19, detailWidth, 0xb0b0b0, mouseX, mouseY);
        }
        if (selection.signature() == null) {
            graphics.drawWordWrap(font, label("unlearned"), x, PREVIEW_TOP, detailWidth, 0xffc883);
        } else if (preview == null) {
            graphics.drawWordWrap(font, label("invalid_angles"), x, PREVIEW_TOP, detailWidth, 0xffc883);
            drawDetail(graphics, selection.signature(), x, height - 65, detailWidth, 0xdfc1ff, mouseX, mouseY);
        } else {
            if (drawPreview) renderPreview(graphics);
            drawDetail(graphics, label("stroke_order").getString(), x, height - 77, detailWidth,
                0xb0b0b0, mouseX, mouseY);
            drawDetail(graphics, displayAngles(selection.signature()).getString(), x, height - 65, detailWidth,
                0xdfc1ff, mouseX, mouseY);
        }
    }

    private void drawDetail(GuiGraphics graphics, String value, int x, int y, int maxWidth, int color,
                            int mouseX, int mouseY) {
        graphics.drawString(font, fit(value, maxWidth), x, y, color);
        if (font.width(value) > maxWidth && mouseX >= x && mouseX < x + maxWidth
            && mouseY >= y && mouseY < y + font.lineHeight) {
            graphics.renderTooltip(font, Component.literal(value), mouseX, mouseY);
        }
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private String fit(String text, int available) {
        return font.width(text) <= available ? text : font.plainSubstrByWidth(text, available - font.width("…")) + "…";
    }

    private static Component displayAngles(String signature) {
        return signature.isEmpty() ? label("straight") : Component.literal(signature);
    }

    private static MutableComponent label(String key) {
        return Component.translatable(PREFIX + key);
    }

    private enum Tab { ALL, MAP }

    private record Selection(String mappingKey, PatternCatalog.Entry pattern, String signature) {}

    private final class PatternList extends ObjectSelectionList<PatternRow> {
        PatternList(int listWidth) {
            super(PatternEditorScreen.this.minecraft, listWidth, PatternEditorScreen.this.height, LIST_TOP,
                PatternEditorScreen.this.height - 24, ROW_HEIGHT);
            setLeftPos(MARGIN);
            setRenderBackground(false);
            setRenderTopAndBottom(false);
            centerListVertically = false;
        }

        void reset() {
            setFocused(null);
            clearEntries();
        }

        void append(PatternRow row) {
            addEntry(row);
        }

        void showSelected() {
            ensureVisible(getSelected());
        }

        @Override
        public boolean mouseClicked(double x, double y, int button) {
            var row = isMouseOver(x, y) ? getEntryAtPosition(x, y) : null;
            if (row != null && row.deleteButton != null) {
                row.placeDeleteButton(getRowTop(children().indexOf(row)));
                if (row.deleteButton.mouseClicked(x, y, button)) return true;
            }
            return super.mouseClicked(x, y, button);
        }

        @Override
        public int getRowWidth() {
            return getWidth() - 16;
        }

        @Override
        protected int getScrollbarPosition() {
            return getRight() - 6;
        }
    }

    private final class PatternRow extends ObjectSelectionList.Entry<PatternRow> {
        private final PatternTree.Folder folder;
        private final Selection selection;
        private final int depth;
        private final boolean expanded;
        private final String name;
        private final Button deleteButton;

        PatternRow(PatternTree.Folder folder, Selection selection, int depth, boolean expanded) {
            this.folder = folder;
            this.selection = selection;
            this.depth = depth;
            this.expanded = expanded;
            name = folder != null ? folder.name() : selection.mappingKey() != null
                ? selection.mappingKey() : PatternTree.name(selection.pattern());
            if (selection != null && selection.mappingKey() != null) {
                Component delete = label("delete");
                deleteButton = Button.builder(delete, ignored -> deleteMapping(selection.mappingKey()))
                    .bounds(0, 0, font.width(delete) + 10, ROW_HEIGHT - 4).build();
            } else {
                deleteButton = null;
            }
        }

        private void placeDeleteButton(int y) {
            deleteButton.setX(list.getRowRight() - deleteButton.getWidth() - 2);
            deleteButton.setY(y);
        }

        @Override
        public void render(GuiGraphics graphics, int index, int y, int x, int rowWidth, int rowHeight,
                           int mouseX, int mouseY, boolean hovered, float partialTick) {
            int inset = 4 + depth * 11;
            String caption = folder == null ? name : (expanded ? "▾ " : "▸ ") + name;
            int color = 0xffffff;
            if (folder != null) color = 0xffdc95;
            else if (selection.signature() == null) color = 0xa0a0a0;
            else if (selection.pattern() != null && selection.pattern().perWorld()) color = 0xdfc1ff;
            int textWidth = rowWidth - inset - 4;
            if (deleteButton != null) {
                placeDeleteButton(y);
                deleteButton.render(graphics, mouseX, mouseY, partialTick);
                textWidth = deleteButton.getX() - x - inset - 4;
            }
            graphics.drawString(font, fit(caption, textWidth), x + inset, y + 3, color);
        }

        @Override
        public boolean mouseClicked(double x, double y, int button) {
            if (button != GLFW.GLFW_MOUSE_BUTTON_LEFT) return false;
            if (folder != null) toggleFolder(folder);
            else choose(selection, this);
            return true;
        }

        @Override
        public Component getNarration() {
            if (folder == null) return Component.literal(name);
            return Component.translatable(PREFIX + (expanded ? "expanded" : "collapsed"), name);
        }
    }

    private final class UnsavedPrompt extends Screen {
        private final Runnable proceed;
        private final boolean switching;
        private int panelWidth;
        private int left;
        private int top;

        UnsavedPrompt(Runnable proceed, boolean switching) {
            super(label("exit_title"));
            this.proceed = proceed;
            this.switching = switching;
        }

        @Override
        protected void init() {
            panelWidth = Math.min(336, width - 2 * MARGIN);
            left = (width - panelWidth) / 2;
            top = (height - 82) / 2;
            int x = left + MARGIN;
            int buttonWidth = (panelWidth - 2 * MARGIN - 2 * GAP) / 3;
            int y = top + 50;
            addRenderableWidget(Button.builder(label(switching ? "save_switch" : "save_exit"), button -> {
                minecraft.setScreen(PatternEditorScreen.this);
                saveChanges(proceed);
            }).bounds(x, y, buttonWidth, BUTTON_HEIGHT).build());
            addRenderableWidget(Button.builder(label(switching ? "discard_switch" : "discard_exit"), button -> {
                if (switching) minecraft.setScreen(PatternEditorScreen.this);
                proceed.run();
            })
                .bounds(x + buttonWidth + GAP, y, buttonWidth, BUTTON_HEIGHT).build());
            Button cancel = addRenderableWidget(Button.builder(label("cancel_exit"), button -> onClose())
                .bounds(x + 2 * (buttonWidth + GAP), y, buttonWidth, BUTTON_HEIGHT).build());
            setInitialFocus(cancel);
        }

        @Override
        public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
            // The native strokes can render through an overlay regardless of GUI depth.
            renderEditor(graphics, -1, -1, partialTick, false);
            graphics.flush();
            var pose = graphics.pose();
            pose.pushPose();
            try {
                pose.translate(0, 0, 500);
                graphics.fill(0, 0, width, height, 0xb0000000);
                graphics.fill(left - 1, top - 1, left + panelWidth + 1, top + 83, 0xffa0a0a0);
                graphics.fill(left, top, left + panelWidth, top + 82, 0xff242424);
                graphics.drawCenteredString(font, title, width / 2, top + 13, 0xffffff);
                graphics.drawCenteredString(font, label(switching ? "switch_message" : "exit_message"),
                    width / 2, top + 29, 0xb0b0b0);
                super.render(graphics, mouseX, mouseY, partialTick);
            } finally {
                pose.popPose();
            }
        }

        @Override
        public void onClose() {
            minecraft.setScreen(PatternEditorScreen.this);
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }
    }
}
