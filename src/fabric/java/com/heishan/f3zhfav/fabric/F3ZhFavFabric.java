package com.heishan.f3zhfav.fabric;

import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.loader.api.FabricLoader;

import com.heishan.f3zhfav.F3ZhFav;
import com.heishan.f3zhfav.client.config.FavStore;

/**
 * Fabric 客户端入口（fabric.mod.json entrypoints.client）。
 * 注入配置目录并加载收藏数据；页面替换由 GuiMixin 完成。
 */
public final class F3ZhFavFabric implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        FavStore.initConfigDir(FabricLoader.getInstance().getConfigDir());
        FavStore.load();
        F3ZhFav.LOG.info("client init done (fabric)");
    }
}