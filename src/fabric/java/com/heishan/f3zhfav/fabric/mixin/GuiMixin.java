package com.heishan.f3zhfav.fabric.mixin;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.debug.DebugOptionsScreen;

import com.heishan.f3zhfav.client.ui.F3DebugOptionsScreen;

/**
 * Fabric 钩子：在 Gui.setScreen 入口拦截原版调试选项页面。
 * 命中原版页面时以增强版页面递归调用 setScreen，并 ci.cancel() 取消
 * 本次原版逻辑（裸 return 在该注入点不能跳过原方法体，必须用 cancel）。
 * 递归进入时守卫条件不再命中，不会无限循环。
 */
@Mixin(Gui.class)
public abstract class GuiMixin {

    @Inject(method = "setScreen", at = @At("HEAD"), cancellable = true)
    private void f3zhfav$replaceDebugOptionsScreen(Screen screen, CallbackInfo ci) {
        if (screen instanceof DebugOptionsScreen vanilla
                && !(vanilla instanceof F3DebugOptionsScreen)) {
            ((Gui) (Object) this).setScreen(new F3DebugOptionsScreen());
            ci.cancel();
        }
    }
}