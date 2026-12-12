package com.heishan.f3zhfav;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 双加载器共享常量：modId 与日志器。
 * NeoForge 与 Fabric 两个变体都引用本类。
 */
public final class F3ZhFav {

    public static final String MOD_ID = "f3zhfav";
    public static final Logger LOG = LoggerFactory.getLogger("[f3zhfav]");

    private F3ZhFav() {
    }
}