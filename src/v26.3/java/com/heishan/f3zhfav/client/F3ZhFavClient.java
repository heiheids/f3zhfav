package com.heishan.f3zhfav.client;

import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.loading.FMLPaths;

import com.heishan.f3zhfav.F3ZhFav;
import com.heishan.f3zhfav.client.config.FavStore;

/**
 * NeoForge 客户端初始化：注入配置目录、加载收藏数据、注册界面事件监听。
 */
public final class F3ZhFavClient {

    private F3ZhFavClient() {
    }

    public static void init(IEventBus modBus, IEventBus gameBus) {
        FavStore.initConfigDir(FMLPaths.CONFIGDIR.get());
        FavStore.load();
        gameBus.register(new DebugOptionsHook());
        F3ZhFav.LOG.info("client init done (neoforge)");
    }
}