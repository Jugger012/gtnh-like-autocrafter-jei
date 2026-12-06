package com.gtnhautocrafter.client;

import com.gtnhautocrafter.core.CraftAmountMath;
import com.gtnhautocrafter.core.CraftingPlan;
import com.gtnhautocrafter.core.MissingRequirement;
import com.gtnhautocrafter.execution.AutoCraftManager;
import com.gtnhautocrafter.jei.InventoryPool;
import com.gtnhautocrafter.jei.JeiRecipeNode;
import com.gtnhautocrafter.jei.JeiTreeBuilder;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.List;

/**
 * AE2 / GTNH-style Craft Amount Picker modal overlay for JEI.
 */
public final class CraftAmountScreen extends Screen {

    private static final int PANEL_WIDTH = 224;
    private static final int PANEL_HEIGHT = 152;
    private static final int BG_COLOR = 0xEE12161F;
    private static final int BORDER_COLOR = 0xFF334155;
    private static final int ACCENT_COLOR = 0xFF38BDF8;

    private final AbstractContainerScreen<?> containerScreen;
    private final Screen returnScreen;
    private final JeiRecipeNode<?> recipeNode;
    private final ItemStack displayItem;
    private final String itemName;
    private final long outputPerBatch;
    private final long ownedCount;
    private final InventoryPool livePool;

    private int panelX;
    private int panelY;
    private int currentAmount;

    private EditBox amountBox;
    private Button craftButton;

    private Component previewBatchLine = Component.empty();
    private Component previewStatusLine = Component.empty();
    private int previewStatusColor = 0xFF94A3B8;
    private boolean inputValid = true;

    public CraftAmountScreen(
            AbstractContainerScreen<?> containerScreen,
            Screen returnScreen,
            JeiRecipeNode<?> recipeNode,
            int initialItems) {
        super(Component.translatable("gui.gtnhautocrafterjei.amount.title"));
        this.containerScreen = containerScreen;
        this.returnScreen = returnScreen;
        this.recipeNode = recipeNode;
        this.displayItem = recipeNode.getPrimaryOutput();
        this.itemName = JeiTreeBuilder.formatStackName(displayItem);
        this.outputPerBatch = Math.max(1L, recipeNode.getOutputCount());
        this.livePool = InventoryPool.fromScreen(containerScreen);
        this.ownedCount = livePool.countMatching(displayItem);
        int start = initialItems > 0 ? initialItems : (int) Math.min(CraftAmountMath.MAX_AMOUNT, outputPerBatch);
        this.currentAmount = CraftAmountMath.clamp(start);
    }

    @Override
    protected void init() {
        super.init();
        this.panelX = (this.width - PANEL_WIDTH) / 2;
        this.panelY = (this.height - PANEL_HEIGHT) / 2;

        int innerX = panelX + 10;
        int innerW = PANEL_WIDTH - 20;

        int inputY = panelY + 34;
        this.amountBox = new EditBox(
                this.font,
                innerX,
                inputY,
                innerW,
                18,
                Component.translatable("gui.gtnhautocrafterjei.amount.title")
        );
        this.amountBox.setMaxLength(24);
        this.amountBox.setValue(String.valueOf(currentAmount));
        this.amountBox.setResponder(this::onAmountTextChanged);
        this.addRenderableWidget(this.amountBox);
        this.setInitialFocus(this.amountBox);
        this.amountBox.setFocused(true);
        this.amountBox.moveCursorToEnd();
        this.amountBox.setHighlightPos(0);

        int adjustY = inputY + 24;
        int[] deltas = {-64, -10, -1, 1, 10, 64};
        String[] labels = {"-64", "-10", "-1", "+1", "+10", "+64"};
        int gap = 2;
        int btnW = (innerW - gap * (deltas.length - 1)) / deltas.length;
        for (int i = 0; i < deltas.length; i++) {
            int delta = deltas[i];
            int bx = innerX + i * (btnW + gap);
            this.addRenderableWidget(Button.builder(Component.literal(labels[i]), b -> adjustBy(delta))
                    .bounds(bx, adjustY, btnW, 18)
                    .build());
        }

        int presetY = adjustY + 22;
        int[] presets = {1, 8, 16, 32, 64};
        int presetW = (innerW - gap * (presets.length - 1)) / presets.length;
        for (int i = 0; i < presets.length; i++) {
            int val = presets[i];
            int bx = innerX + i * (presetW + gap);
            this.addRenderableWidget(Button.builder(Component.literal("x" + val), b -> setAmount(val))
                    .bounds(bx, presetY, presetW, 16)
                    .build());
        }

        int actionY = panelY + PANEL_HEIGHT - 26;
        int halfW = (innerW - 6) / 2;
        this.craftButton = this.addRenderableWidget(
                Button.builder(Component.translatable("gui.gtnhautocrafterjei.amount.craft"), b -> confirmCraft())
                        .bounds(innerX, actionY, halfW, 18)
                        .build()
        );
        this.addRenderableWidget(
                Button.builder(Component.translatable("gui.gtnhautocrafterjei.amount.cancel"), b -> onClose())
                        .bounds(innerX + halfW + 6, actionY, halfW, 18)
                        .build()
        );

        refreshPreview();
    }

    private void onAmountTextChanged(String text) {
        int parsed = CraftAmountMath.parseAmount(text);
        if (parsed > 0) {
            this.currentAmount = parsed;
            this.inputValid = true;
            if (this.craftButton != null) {
                this.craftButton.active = true;
            }
        } else {
            this.inputValid = false;
            if (this.craftButton != null) {
                this.craftButton.active = false;
            }
        }
        refreshPreview();
    }

    private void adjustBy(int delta) {
        setAmount(CraftAmountMath.adjustAmount(currentAmount, delta));
    }

    private void setAmount(int value) {
        this.currentAmount = CraftAmountMath.clamp(value);
        this.inputValid = true;
        if (this.amountBox != null) {
            this.amountBox.setValue(String.valueOf(this.currentAmount));
            this.amountBox.moveCursorToEnd();
        }
        if (this.craftButton != null) {
            this.craftButton.active = true;
        }
        refreshPreview();
    }

    private void refreshPreview() {
        if (!inputValid) {
            this.previewBatchLine = Component.translatable("gui.gtnhautocrafterjei.amount.invalid");
            this.previewStatusLine = Component.empty();
            this.previewStatusColor = 0xFFEF4444;
            return;
        }

        long batches = CraftAmountMath.batchesForItems(currentAmount, outputPerBatch);
        long totalProduced = batches * outputPerBatch;

        if (outputPerBatch > 1L) {
            this.previewBatchLine = Component.translatable(
                    "gui.gtnhautocrafterjei.amount.batches_preview",
                    batches,
                    totalProduced,
                    ownedCount
            );
        } else {
            this.previewBatchLine = Component.translatable(
                    "gui.gtnhautocrafterjei.amount.items_preview",
                    totalProduced,
                    ownedCount
            );
        }

        try {
            CraftingPlan<JeiRecipeNode<?>, ItemStack> plan =
                    JeiTreeBuilder.evaluatePlan(recipeNode, batches, containerScreen, livePool, ownedCount);
            applyPlanPreview(plan);
        } catch (Exception e) {
            this.previewStatusLine = Component.empty();
            this.previewStatusColor = 0xFF94A3B8;
        }
    }

    private void applyPlanPreview(CraftingPlan<JeiRecipeNode<?>, ItemStack> plan) {
        if (plan.isGoalSatisfied()) {
            this.previewStatusLine = Component.translatable("gui.gtnhautocrafterjei.amount.status_satisfied");
            this.previewStatusColor = 0xFF22C55E;
            return;
        }

        List<MissingRequirement<ItemStack>> missing = plan.getMissingRequirements();
        if (missing.isEmpty()) {
            this.previewStatusLine = Component.translatable(
                    "gui.gtnhautocrafterjei.amount.status_ready",
                    plan.countTotalSteps()
            );
            this.previewStatusColor = 0xFF22C55E;
            return;
        }

        MissingRequirement<ItemStack> first = missing.get(0);
        String summary = first.getAmount() + "x " + first.getItemName();
        if (first.isMachineStep()) {
            summary += " [" + first.getMachineCategory() + "]";
        }
        if (missing.size() > 1) {
            summary += " (+" + (missing.size() - 1) + ")";
        }

        if (plan.selectNextCraftableStep() != null) {
            this.previewStatusLine = Component.translatable("gui.gtnhautocrafterjei.amount.status_partial", summary);
            this.previewStatusColor = 0xFFF59E0B;
        } else {
            this.previewStatusLine = Component.translatable("gui.gtnhautocrafterjei.amount.status_missing", summary);
            this.previewStatusColor = 0xFFF87171;
        }
    }

    private void confirmCraft() {
        if (!inputValid) {
            return;
        }
        long batches = CraftAmountMath.batchesForItems(currentAmount, outputPerBatch);
        Minecraft.getInstance().setScreen(containerScreen);
        AutoCraftManager.getInstance().startJob(containerScreen, recipeNode, batches);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            confirmCraft();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (delta != 0.0) {
            int step = Screen.hasControlDown() ? 64 : (Screen.hasShiftDown() ? 16 : 1);
            adjustBy(delta > 0 ? step : -step);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        this.renderBackground(graphics);

        graphics.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + PANEL_HEIGHT, BG_COLOR);
        graphics.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + 1, BORDER_COLOR);
        graphics.fill(panelX, panelY + PANEL_HEIGHT - 1, panelX + PANEL_WIDTH, panelY + PANEL_HEIGHT, BORDER_COLOR);
        graphics.fill(panelX, panelY, panelX + 1, panelY + PANEL_HEIGHT, BORDER_COLOR);
        graphics.fill(panelX + PANEL_WIDTH - 1, panelY, panelX + PANEL_WIDTH, panelY + PANEL_HEIGHT, BORDER_COLOR);
        graphics.fill(panelX, panelY, panelX + PANEL_WIDTH, panelY + 2, ACCENT_COLOR);

        int iconX = panelX + 10;
        int iconY = panelY + 10;
        if (!displayItem.isEmpty()) {
            graphics.renderItem(displayItem, iconX, iconY);
        }

        int textX = iconX + 22;
        int maxTitleW = PANEL_WIDTH - 40;
        String trimmedName = this.font.plainSubstrByWidth(itemName, maxTitleW);
        graphics.drawString(this.font, this.title, textX, panelY + 8, 0xFF94A3B8, false);
        graphics.drawString(this.font, trimmedName, textX, panelY + 18, 0xFFF8FAFC, true);

        int previewY = panelY + 101;
        String batchStr = this.font.plainSubstrByWidth(previewBatchLine.getString(), PANEL_WIDTH - 20);
        graphics.drawString(this.font, batchStr, panelX + 10, previewY, 0xFFCBD5E1, false);

        String statusStr = this.font.plainSubstrByWidth(previewStatusLine.getString(), PANEL_WIDTH - 20);
        graphics.drawString(this.font, statusStr, panelX + 10, previewY + 11, previewStatusColor, false);

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(returnScreen);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
