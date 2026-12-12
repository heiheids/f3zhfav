package com.heishan.f3zhfav.client.ui;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.ContainerObjectSelectionList;
import net.minecraft.client.gui.components.debug.DebugEntryCategory;
import net.minecraft.client.gui.components.debug.DebugScreenEntry;
import net.minecraft.client.gui.components.debug.DebugScreenEntries;
import net.minecraft.resources.Identifier;
import net.minecraft.network.chat.Component;

import com.heishan.f3zhfav.client.config.FavStore;
import com.heishan.f3zhfav.client.i18n.EntryZh;
import com.heishan.f3zhfav.client.i18n.Lang;

/**
 * 选项列表（26.3 API 适配版）：负责构建行、排序（收藏置顶）、搜索过滤。
 * 26.3 条目来源为 DebugScreenEntries.allEntries()（Identifier 键的 Map）。
 * 排序规则：收藏条目在前（按收藏先后），其后按 分类排序键 -> 条目路径 排序，与原版一致。
 */
public class OptionRowList extends ContainerObjectSelectionList<RowEntry>
        implements OptionRowEntry.Host {

    static final int ROW_DEFAULT = 20;
    static final int ROW_WITH_ZH = 30;

    private final F3DebugOptionsScreen screen;
    private String search = "";

    public OptionRowList(F3DebugOptionsScreen screen) {
        super(Minecraft.getInstance(),
                screen.width,
                screen.layout().getContentHeight(),
                screen.layout().getHeaderHeight(),
                ROW_DEFAULT);
        this.screen = screen;
        rebuild();
    }

    @Override
    public int getRowWidth() {
        return 350;
    }

    /** 搜索词变化时由屏幕调用。 */
    public void setSearch(String text) {
        this.search = text == null ? "" : text;
        rebuild();
    }

    public void rebuild() {
        clearEntries();
        boolean zh = Lang.isChinese();
        net.minecraft.client.gui.Font font = Minecraft.getInstance().font;

        List<Map.Entry<Identifier, DebugScreenEntry>> all =
                new ArrayList<>(DebugScreenEntries.allEntries().entrySet());
        // 与原版一致的排序：分类排序键 -> 条目路径
        all.sort((a, b) -> {
            int c = Float.compare(a.getValue().category().sortKey(),
                    b.getValue().category().sortKey());
            return c != 0 ? c : a.getKey().compareTo(b.getKey());
        });

        List<Map.Entry<Identifier, DebugScreenEntry>> favs = new ArrayList<>();
        List<Map.Entry<Identifier, DebugScreenEntry>> rest = new ArrayList<>();
        for (Map.Entry<Identifier, DebugScreenEntry> h : all) {
            if (!h.getValue().isAllowed(false)) {
                continue;
            }
            String path = h.getKey().getPath();
            if (!path.contains(search)) {
                continue;
            }
            if (FavStore.isFavorite(path)) {
                favs.add(h);
            } else {
                rest.add(h);
            }
        }

        Map<String, Integer> order = new HashMap<>();
        List<String> favOrder = FavStore.favorites();
        for (int i = 0; i < favOrder.size(); i++) {
            order.put(favOrder.get(i), i);
        }
        favs.sort(Comparator.comparingInt(
                h -> order.getOrDefault(h.getKey().getPath(), Integer.MAX_VALUE)));

        if (!favs.isEmpty()) {
            addEntry(new CategoryRowEntry(Component.translatable("f3zhfav.favorites"), font),
                    ROW_DEFAULT);
            for (Map.Entry<Identifier, DebugScreenEntry> h : favs) {
                addEntry(newOptionEntry(h, zh), rowHeight(h, zh));
            }
        }

        DebugEntryCategory lastCategory = null;
        for (Map.Entry<Identifier, DebugScreenEntry> h : rest) {
            DebugEntryCategory category = h.getValue().category();
            if (lastCategory == null || !category.equals(lastCategory)) {
                addEntry(new CategoryRowEntry(category.label(), font), ROW_DEFAULT);
                lastCategory = category;
            }
            addEntry(newOptionEntry(h, zh), rowHeight(h, zh));
        }

        refreshScrollAmount();
        screen.triggerImmediateNarration(true);
    }

    private OptionRowEntry newOptionEntry(Map.Entry<Identifier, DebugScreenEntry> h, boolean zh) {
        String path = h.getKey().getPath();
        String zhText = zh ? EntryZh.zhOf(path) : null;
        return new OptionRowEntry(this, h.getKey(), zhText);
    }

    private static int rowHeight(Map.Entry<Identifier, DebugScreenEntry> h, boolean zh) {
        return (zh && EntryZh.zhOf(h.getKey().getPath()) != null)
                ? ROW_WITH_ZH : ROW_DEFAULT;
    }

    /** 刷新所有行的按钮状态（应用配置档后调用）。 */
    public void refreshEntries() {
        for (RowEntry entry : children()) {
            if (entry instanceof OptionRowEntry option) {
                option.refreshEntry();
            }
        }
    }

    @Override
    public void onStatusChanged() {
        screen.deactivateProfileButtons();
    }

    @Override
    public void onFavoriteToggled(String path) {
        FavStore.toggle(path);
        rebuild();
    }
}