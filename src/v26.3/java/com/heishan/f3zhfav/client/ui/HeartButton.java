package com.heishan.f3zhfav.client.ui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.client.gui.narration.NarrationElementOutput;
import net.minecraft.network.chat.Component;

/**
 * 心形收藏按钮：绘制在每行选项左侧。
 * 点击切换收藏状态（收藏后该选项在列表中置顶显示）。
 * 用 fill 像素绘制心形，不依赖任何贴图资源。
 */
public class HeartButton extends AbstractWidget {

    /** 心形点击回调。 */
    public interface OnToggle {
        void onToggle(String entryPath, boolean favorite);
    }

    /** 像素心形图案（7 列 x 6 行）。 */
    private static final String[][] HEART = {
        {".", "X", "X", ".", "X", "X", "."},
        {"X", "X", "X", "X", "X", "X", "X"},
        {"X", "X", "X", "X", "X", "X", "X"},
        {".", "X", "X", "X", "X", "X", "."},
        {".", ".", "X", "X", "X", ".", "."},
        {".", ".", ".", "X", ".", ".", "."},
    };

    private static final int SCALE = 2;
    private static final int OFF_COLOR = 0xFF8F8F8F;
    private static final int OFF_HOVER_COLOR = 0xFFB8B8B8;
    private static final int ON_COLOR = 0xFFE25555;
    private static final int ON_HOVER_COLOR = 0xFFFF7B7B;

    private final String entryPath;
    private final OnToggle callback;
    private boolean favorite;

    public HeartButton(String entryPath, boolean favorite, OnToggle callback) {
        super(0, 0, 16, 16, Component.translatable("f3zhfav.heart"));
        this.entryPath = entryPath;
        this.favorite = favorite;
        this.callback = callback;
        refreshTooltip();
    }

    public boolean isFavorite() {
        return favorite;
    }

    private void refreshTooltip() {
        setTooltip(Tooltip.create(Component.translatable(
                favorite ? "f3zhfav.heart.on" : "f3zhfav.heart.off")));
    }

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        // 26.3 用 isValidClickButton(buttonInfo()) 判定有效点击（button() 语义不同）
        if (event.buttonInfo() != null
                && isValidClickButton(event.buttonInfo())
                && isMouseOver(event.x(), event.y())) {
            playDownSound(Minecraft.getInstance().getSoundManager());
            favorite = !favorite;
            refreshTooltip();
            callback.onToggle(entryPath, favorite);
            return true;
        }
        return false;
    }

    @Override
    protected void extractWidgetRenderState(GuiGraphicsExtractor graphics,
            int mouseX, int mouseY, float partialTick) {
        int color = favorite
                ? (isHovered() ? ON_HOVER_COLOR : ON_COLOR)
                : (isHovered() ? OFF_HOVER_COLOR : OFF_COLOR);
        int baseX = getX() + 1;
        int baseY = getY() + 2;
        for (int row = 0; row < HEART.length; row++) {
            for (int col = 0; col < HEART[row].length; col++) {
                if ("X".equals(HEART[row][col])) {
                    int x1 = baseX + col * SCALE;
                    int y1 = baseY + row * SCALE;
                    // 本版本 fill 为角点坐标 (x1, y1, x2, y2, color)
                    graphics.fill(x1, y1, x1 + SCALE, y1 + SCALE, color);
                }
            }
        }
    }

    @Override
    protected void updateWidgetNarration(NarrationElementOutput output) {
        defaultButtonNarrationText(output);
    }
}