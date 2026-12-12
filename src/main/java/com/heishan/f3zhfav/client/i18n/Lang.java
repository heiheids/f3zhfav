package com.heishan.f3zhfav.client.i18n;

import java.util.Locale;

import net.minecraft.client.Minecraft;

/**
 * 语言检测：根据游戏当前语言代码判断用户语言。
 * 规则：语言代码以 zh 开头（zh_cn / zh_tw / zh_hk 等）视为中文用户。
 */
public final class Lang {

    private Lang() {
    }

    /** 当前游戏语言代码，获取失败时返回空串。 */
    public static String currentCode() {
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.options == null || mc.options.languageCode == null) {
            return "";
        }
        return mc.options.languageCode.toLowerCase(Locale.ROOT);
    }

    /** 是否为中文用户：中文用户显示中文标注，英文等其他用户只启用心形标记。 */
    public static boolean isChinese() {
        return currentCode().startsWith("zh");
    }
}