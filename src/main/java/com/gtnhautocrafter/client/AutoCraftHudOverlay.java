package com.gtnhautocrafter.client;

import com.gtnhautocrafter.config.AutoCrafterConfig;
import com.gtnhautocrafter.core.MissingRequirement;
import com.gtnhautocrafter.execution.AutoCraftJob;
import com.gtnhautocrafter.execution.AutoCraftManager;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.List;

/**
 * Renders a compact, GTNH-inspired progress bar while autocrafting is running
 * and an icon-annotated missing-ingredients / machine-step summary banner when a job finishes.
 */
public final class AutoCraftHudOverlay {

    private static final int MAX_VISIBLE_MISSING = 6;
    private static final int PADDING = 6;
    private static final int BG_COLOR = 0xE212161F;
    private static final int BORDER_COLOR = 0xFF2D3748;
    private static final int ACCENT_RUNNING = 0xFF38BDF8;
    private static final int ACCENT_SUCCESS = 0xFF22C55E;
    private static final int ACCENT_PARTIAL = 0xFFF59E0B;
    private static final int ACCENT_WARNING = 0xFFEAB308;
    private static final int ACCENT_ERROR = 0xFFEF4444;

    @SubscribeEvent
    public void onScreenRender(ScreenEvent.Render.Post event) {
        if (!AutoCrafterConfig.HUD_OVERLAY_ENABLED.get()) {
            return;
        }

        Minecraft mc = Minecraft.getInstance();
        Font font = mc.font;
        GuiGraphics graphics = event.getGuiGraphics();
        int screenWidth = event.getScreen().width;

        AutoCraftManager manager = AutoCraftManager.getInstance();
        AutoCraftJob activeJob = manager.getActiveJob();
        if (activeJob != null) {
            renderActiveJobPanel(graphics, font, screenWidth, activeJob);
            return;
        }

        AutoCraftManager.StatusBanner banner = manager.getActiveBanner();
        if (banner != null) {
            renderStatusBanner(graphics, font, screenWidth, banner);
        }
    }

    private void renderActiveJobPanel(
            GuiGraphics graphics,
            Font font,
            int screenWidth,
            AutoCraftJob job) {

        Component title = Component.translatable("hud.gtnhautocrafterjei.title", job.getGoalName());
        Component cancelHint = Component.translatable("hud.gtnhautocrafterjei.cancel_hint");

        int totalSteps = Math.max(job.getTotalInitialSteps(), job.getExecutedSteps() + 1);
        int displayStep = Math.min(totalSteps, job.getExecutedSteps() + 1);
        Component stepLine;
        if (job.getPhase() == AutoCraftJob.Phase.CLEARING_GRID
                || job.getPhase() == AutoCraftJob.Phase.WAITING_FOR_CLEAR_SYNC
                || job.getPhase() == AutoCraftJob.Phase.RESTORING_LAYOUT) {
            stepLine = Component.translatable("hud.gtnhautocrafterjei.restoring");
        } else {
            stepLine = Component.translatable(
                    "hud.gtnhautocrafterjei.step",
                    displayStep,
                    totalSteps,
                    job.getCurrentStepName(),
                    Math.max(1L, job.getCurrentStepBatches())
            );
        }

        int titleRowWidth = 22 + font.width(title) + 12 + font.width(cancelHint);
        int stepRowWidth = 22 + font.width(stepLine);
        int panelWidth = Math.max(210, Math.min(screenWidth - 20, Math.max(titleRowWidth, stepRowWidth) + PADDING * 2 + 4));
        int panelHeight = 36;

        int x = (screenWidth - panelWidth) / 2;
        int y = 6;

        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);

        drawPanelBox(graphics, x, y, panelWidth, panelHeight, ACCENT_RUNNING);

        if (!job.getGoalDisplayItem().isEmpty()) {
            graphics.renderItem(job.getGoalDisplayItem(), x + PADDING + 2, y + 6);
        }

        int textX = x + PADDING + 22;
        graphics.drawString(font, title, textX, y + 6, 0xFFF8FAFC, true);
        graphics.drawString(font, cancelHint, x + panelWidth - PADDING - font.width(cancelHint), y + 6, 0xFF94A3B8, false);
        graphics.drawString(font, stepLine, textX, y + 17, 0xFFBAE6FD, false);

        int barX = x + PADDING + 2;
        int barY = y + panelHeight - 6;
        int barW = panelWidth - PADDING * 2 - 2;
        graphics.fill(barX, barY, barX + barW, barY + 3, 0xFF1E293B);
        float progress = Math.min(1.0F, (float) job.getExecutedSteps() / (float) Math.max(1, totalSteps));
        int fillW = Math.max(6, (int) (barW * progress));
        graphics.fill(barX, barY, barX + fillW, barY + 3, ACCENT_RUNNING);

        graphics.pose().popPose();
    }

    private void renderStatusBanner(
            GuiGraphics graphics,
            Font font,
            int screenWidth,
            AutoCraftManager.StatusBanner banner) {

        int accent = switch (banner.kind()) {
            case SUCCESS -> ACCENT_SUCCESS;
            case PARTIAL -> ACCENT_PARTIAL;
            case WARNING -> ACCENT_WARNING;
            case ERROR -> ACCENT_ERROR;
        };

        List<MissingRequirement<ItemStack>> missing = banner.missing();
        int visibleMissing = Math.min(missing.size(), MAX_VISIBLE_MISSING);
        boolean hasOverflow = missing.size() > MAX_VISIBLE_MISSING;

        int maxLineWidth = font.width(banner.headline());
        for (int i = 0; i < visibleMissing; i++) {
            Component line = formatMissingLine(missing.get(i));
            maxLineWidth = Math.max(maxLineWidth, 20 + font.width(line));
        }
        if (hasOverflow) {
            Component more = Component.translatable("status.gtnhautocrafterjei.more_items", missing.size() - MAX_VISIBLE_MISSING);
            maxLineWidth = Math.max(maxLineWidth, 20 + font.width(more));
        }

        int panelWidth = Math.max(180, Math.min(screenWidth - 20, maxLineWidth + PADDING * 2 + 8));
        int panelHeight = PADDING * 2 + 10
                + (visibleMissing > 0 ? 4 + visibleMissing * 18 : 0)
                + (hasOverflow ? 12 : 0);

        int x = (screenWidth - panelWidth) / 2;
        int y = 6;

        graphics.pose().pushPose();
        graphics.pose().translate(0.0F, 0.0F, 400.0F);

        drawPanelBox(graphics, x, y, panelWidth, panelHeight, accent);

        int textX = x + PADDING + 4;
        int curY = y + PADDING;
        graphics.drawString(font, banner.headline(), textX, curY, 0xFFF8FAFC, true);
        curY += 13;

        for (int i = 0; i < visibleMissing; i++) {
            MissingRequirement<ItemStack> req = missing.get(i);
            if (req.getItem() != null && !req.getItem().isEmpty()) {
                graphics.renderItem(req.getItem(), textX, curY);
            }
            Component line = formatMissingLine(req);
            int color = req.isMachineStep() ? 0xFF7DD3FC : 0xFFFCA5A5;
            graphics.drawString(font, line, textX + 20, curY + 4, color, false);
            curY += 18;
        }

        if (hasOverflow) {
            Component more = Component.translatable("status.gtnhautocrafterjei.more_items", missing.size() - MAX_VISIBLE_MISSING);
            graphics.drawString(font, more, textX + 20, curY + 1, 0xFF94A3B8, false);
        }

        graphics.pose().popPose();
    }

    private Component formatMissingLine(MissingRequirement<ItemStack> req) {
        if (req.isMachineStep()) {
            return Component.translatable(
                    "status.gtnhautocrafterjei.missing_machine",
                    req.getAmount(),
                    req.getItemName(),
                    req.getMachineCategory()
            );
        }
        return Component.translatable(
                "status.gtnhautocrafterjei.missing_item",
                req.getAmount(),
                req.getItemName()
        );
    }

    private void drawPanelBox(GuiGraphics graphics, int x, int y, int width, int height, int accentColor) {
        graphics.fill(x, y, x + width, y + height, BG_COLOR);
        graphics.fill(x, y, x + width, y + 1, BORDER_COLOR);
        graphics.fill(x, y + height - 1, x + width, y + height, BORDER_COLOR);
        graphics.fill(x, y, x + 1, y + height, BORDER_COLOR);
        graphics.fill(x + width - 1, y, x + width, y + height, BORDER_COLOR);
        graphics.fill(x, y, x + 3, y + height, accentColor);
    }
}
