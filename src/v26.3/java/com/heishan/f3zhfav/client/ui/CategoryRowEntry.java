package com.heishan.f3zhfav.client.ui;

import java.util.List;

import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.FocusableTextWidget;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.network.chat.Component;

/**
 * 分类标题行（也用于“收藏置顶”分组标题）。
 * 与原版分类标题同样式：水平居中、聚焦时显示背景。
 */
public class CategoryRowEntry extends RowEntry {

    private final FocusableTextWidget widget;

    public CategoryRowEntry(Component label, net.minecraft.client.gui.Font font) {
        this.widget = FocusableTextWidget.builder(label, font)
                .alwaysShowBorder(false)
                .backgroundFill(FocusableTextWidget.BackgroundFill.ON_FOCUS)
                .build();
    }

    @Override
    public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
            boolean blurred, float partialTick) {
        widget.setPosition(
                getContentX() + (getContentWidth() / 2) - (widget.getWidth() / 2),
                getContentYMiddle() - (widget.getHeight() / 2));
        widget.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public List<? extends GuiEventListener> children() {
        return List.of(widget);
    }

    @Override
    public List<? extends NarratableEntry> narratables() {
        return List.of(widget);
    }
}