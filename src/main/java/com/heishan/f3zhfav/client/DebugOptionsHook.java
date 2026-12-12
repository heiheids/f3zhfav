package com.heishan.f3zhfav.client;

import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.debug.DebugOptionsScreen;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ScreenEvent;

import com.heishan.f3zhfav.client.ui.F3DebugOptionsScreen;

/**
 * 监听界面打开事件：当原版调试选项页面（F3+F6 打开）即将显示时，
 * 替换为本模组的增强版页面（保留原版类继承关系，F6 开关等原版行为不变）。
 *
 * 注意：本版本 NeoForge 的 setScreen 流程为——事件取消则不打开任何界面，
 * 未取消则使用 getNewScreen() 的结果，因此这里只替换、不取消。
 */
public class DebugOptionsHook {

    @SubscribeEvent
    public void onScreenOpening(ScreenEvent.Opening event) {
        Screen next = event.getNewScreen();
        if (next instanceof F3DebugOptionsScreen) {
            return;
        }
        if (next instanceof DebugOptionsScreen) {
            event.setNewScreen(new F3DebugOptionsScreen());
        }
    }
}