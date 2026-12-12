package com.heishan.f3zhfav.client.ui;

import java.util.Optional;

import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.events.ContainerEventHandler;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.input.MouseButtonEvent;

/**
 * 选项行公共基类：使“分类标题行”与“选项行”能共存于同一个列表。
 * （对应原版 DebugOptionsScreen$AbstractOptionEntry 的角色。）
 * 列表的 getChildAt 只返回 Entry 本身，故鼠标事件需在此向行内
 * 子控件（心形按钮、状态循环按钮）委托分发。
 */
public abstract class RowEntry extends ContainerObjectSelectionList.Entry<RowEntry> {

    @Override
    public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
        for (GuiEventListener child : children()) {
            if (child.mouseClicked(event, doubleClick)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public Optional<GuiEventListener> getChildAt(double x, double y) {
        for (GuiEventListener child : children()) {
            if (child instanceof ContainerEventHandler container) {
                Optional<GuiEventListener> hit = container.getChildAt(x, y);
                if (hit.isPresent()) {
                    return hit;
                }
            }
        }
        return Optional.empty();
    }
}