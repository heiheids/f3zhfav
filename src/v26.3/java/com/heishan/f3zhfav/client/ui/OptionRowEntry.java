package com.heishan.f3zhfav.client.ui;

import java.util.List;

import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.client.gui.components.debug.DebugScreenEntryStatus;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/**
 * 单个调试选项行（26.3 API 适配版）：
 *  左侧心形收藏按钮 + 选项名称（中文用户其下追加一行中文翻译）+ 右侧三个状态循环按钮。
 * 状态按钮的行为与原版一致（始终显示 / 仅调试叠加层 / 关闭）。
 * 26.3 与 26.4 的差异：条目来自 DebugScreenEntries.allEntries()（Identifier 键），
 * Entry.extractContent / AbstractWidget.extractRenderState 签名多 mouse/partialTick 参数。
 */
public class OptionRowEntry extends RowEntry {

    /** 宿主屏幕回调：状态变更 / 收藏变更。 */
    public interface Host {
        void onStatusChanged();

        void onFavoriteToggled(String path);
    }

    static final int BUTTON_W = 60;
    static final int BUTTON_H = 16;
    static final int NAME_OFFSET_X = 20;

    private static final int COLOR_ENABLED_ON = -2142128;
    private static final int COLOR_ENABLED_OFF = -4539718;
    private static final int COLOR_OVERLAY_ON = -171;
    private static final int COLOR_DISABLED_ON = -1;
    private static final int COLOR_NAME_OK = -1;
    private static final int COLOR_NAME_BLOCKED = -8355712;
    private static final int COLOR_ZH = 0xFFA8A8A8;

    private final Host host;
    private final Identifier id;
    private final String name;
    private final boolean isAllowed;
    private final String zhText;

    private final HeartButton heart;
    private final CycleButton<Boolean> always;
    private final CycleButton<Boolean> overlay;
    private final CycleButton<Boolean> never;

    public OptionRowEntry(Host host, Identifier id, String zhText) {
        this.host = host;
        this.id = id;
        this.zhText = zhText;
        DebugScreenEntry entry = DebugScreenEntries.allEntries().get(id);
        this.isAllowed = entry != null && entry.isAllowed(false);
        String path = id.getPath();
        this.name = isAllowed ? path : String.valueOf(ChatFormatting.ITALIC) + path;
        this.heart = new HeartButton(path,
                com.heishan.f3zhfav.client.config.FavStore.isFavorite(path),
                (p, fav) -> host.onFavoriteToggled(p));

        Component alwaysText = Component.translatable("debug.entry.always");
        Component overlayText = Component.translatable("debug.entry.overlay");
        Component neverText = CommonComponents.OPTION_OFF;
        Component message = Component.literal(path);

        this.always = CycleButton.booleanBuilder(
                        alwaysText.copy().withColor(COLOR_ENABLED_ON),
                        alwaysText.copy().withColor(COLOR_ENABLED_OFF), false)
                .displayOnlyValue()
                .create(0, 0, BUTTON_W, BUTTON_H, message,
                        (btn, v) -> setValue(id, DebugScreenEntryStatus.ALWAYS_ON));
        this.overlay = CycleButton.booleanBuilder(
                        overlayText.copy().withColor(COLOR_OVERLAY_ON),
                        overlayText.copy().withColor(COLOR_ENABLED_OFF), false)
                .displayOnlyValue()
                .create(0, 0, BUTTON_W, BUTTON_H, message,
                        (btn, v) -> setValue(id, DebugScreenEntryStatus.IN_OVERLAY));
        this.never = CycleButton.booleanBuilder(
                        neverText.copy().withColor(COLOR_DISABLED_ON),
                        neverText.copy().withColor(COLOR_ENABLED_OFF), false)
                .displayOnlyValue()
                .create(0, 0, BUTTON_W, BUTTON_H, message,
                        (btn, v) -> setValue(id, DebugScreenEntryStatus.NEVER));
        refreshEntry();
    }

    public String getPath() {
        return id.getPath();
    }

    private void setValue(Identifier id, DebugScreenEntryStatus status) {
        Minecraft.getInstance().debugEntries.setStatus(id, status);
        Minecraft.getInstance().debugEntries.save();
        host.onStatusChanged();
        refreshEntry();
    }

    /** 依据当前条目状态刷新三个循环按钮（与原版逻辑一致）。 */
    public void refreshEntry() {
        DebugScreenEntryStatus status = Minecraft.getInstance().debugEntries.getStatus(id);
        always.setValue(Boolean.valueOf(status == DebugScreenEntryStatus.ALWAYS_ON));
        overlay.setValue(Boolean.valueOf(status == DebugScreenEntryStatus.IN_OVERLAY));
        never.setValue(Boolean.valueOf(status == DebugScreenEntryStatus.NEVER));
        always.active = !always.getValue().booleanValue();
        overlay.active = !overlay.getValue().booleanValue();
        never.active = !never.getValue().booleanValue();
    }

    @Override
    public void extractContent(GuiGraphicsExtractor graphics, int mouseX, int mouseY,
            boolean blurred, float partialTick) {
        Minecraft mc = Minecraft.getInstance();
        int cx = getContentX();
        int cy = getContentY();
        int rowH = getHeight();

        heart.setX(cx + 2);
        heart.setY(cy + (rowH - heart.getHeight()) / 2);

        int btnY = cy + (rowH - BUTTON_H) / 2;
        int btnX = cx + getContentWidth() - BUTTON_W * 3;
        never.setX(btnX);
        overlay.setX(btnX + BUTTON_W);
        always.setX(btnX + BUTTON_W * 2);
        never.setY(btnY);
        overlay.setY(btnY);
        always.setY(btnY);

        int nameX = cx + NAME_OFFSET_X;
        int nameColor = isAllowed ? COLOR_NAME_OK : COLOR_NAME_BLOCKED;
        if (zhText != null) {
            graphics.text(mc.font, name, nameX, cy + 4, nameColor);
            graphics.text(mc.font, zhText, nameX, cy + 15, COLOR_ZH);
        } else {
            graphics.text(mc.font, name, nameX, cy + 5, nameColor);
        }

        if (!isAllowed && blurred && mouseX >= btnX) {
            graphics.setTooltipForNextFrame(
                    Component.translatable("debug.options.notAllowed.tooltip"),
                    mouseX, mouseY);
        }

        heart.extractRenderState(graphics, mouseX, mouseY, partialTick);
        never.extractRenderState(graphics, mouseX, mouseY, partialTick);
        overlay.extractRenderState(graphics, mouseX, mouseY, partialTick);
        always.extractRenderState(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public List<? extends GuiEventListener> children() {
        return List.of(heart, never, overlay, always);
    }

    @Override
    public List<? extends NarratableEntry> narratables() {
        return List.of(heart, never, overlay, always);
    }
}