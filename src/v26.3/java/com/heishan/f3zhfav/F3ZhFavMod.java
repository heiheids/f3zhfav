package com.heishan.f3zhfav;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.common.NeoForge;

import com.heishan.f3zhfav.client.F3ZhFavClient;

/**
 * F3中文翻译与收藏管理 —— NeoForge 入口。
 *
 * 功能：增强 F3+F6 调试选项页面：
 *  1. 每行选项左侧增加心形标记，勾选后该选项置顶显示；
 *  2. 中文用户每行选项下方显示对应中文名称翻译；
 *  3. 英文用户仅启用心形标记功能。
 *
 * 作者：黑山大叔
 * 主页：https://space.bilibili.com/19428259
 * GitHub：https://github.com/heiheids
 */
@Mod(F3ZhFav.MOD_ID)
public final class F3ZhFavMod {

    public F3ZhFavMod(IEventBus modBus, ModContainer container) {
        if (FMLEnvironment.getDist().isClient()) {
            F3ZhFavClient.init(modBus, NeoForge.EVENT_BUS);
        }
        F3ZhFav.LOG.info("initialized (neoforge)");
    }
}