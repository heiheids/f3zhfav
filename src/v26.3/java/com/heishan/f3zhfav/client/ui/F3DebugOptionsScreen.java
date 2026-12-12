package com.heishan.f3zhfav.client.ui;

import java.util.ArrayList;
import java.util.List;

import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.MultiLineTextWidget;
import net.minecraft.client.gui.components.StringWidget;
import net.minecraft.client.gui.components.debug.DebugScreenProfile;
import net.minecraft.client.gui.layouts.HeaderAndFooterLayout;
import net.minecraft.client.gui.layouts.LinearLayout;
import net.minecraft.client.gui.layouts.SpacerElement;
import net.minecraft.client.gui.screens.debug.DebugOptionsScreen;
import net.minecraft.network.chat.CommonComponents;
import net.minecraft.network.chat.Component;

/**
 * F3+F6 调试选项页面的增强版（继承原版页面类，保持原版键盘行为）：
 *  1. 每行左侧心形标记：勾选后该选项置顶显示（收藏）；
 *  2. 中文用户：每行选项下追加一行中文名称翻译；
 *  3. 其余布局、搜索、配置档、缩放按钮与原版一致。
 */
public class F3DebugOptionsScreen extends DebugOptionsScreen {

    private static final Component TITLE = Component.translatable("debug.options.title");
    private static final Component SUBTITLE =
            Component.translatable("debug.options.warning").withColor(-2142128);
    private static final Component SEARCH =
            Component.translatable("debug.options.search").withStyle(EditBox.SEARCH_HINT_STYLE);

    private HeaderAndFooterLayout layout;
    private OptionRowList optionList;
    private EditBox searchBox;
    private final List<Button> profileButtons = new ArrayList<>();

    public F3DebugOptionsScreen() {
        super();
    }

    public HeaderAndFooterLayout layout() {
        return layout;
    }

    @Override
    protected void init() {
        profileButtons.clear();
        layout = new HeaderAndFooterLayout(this, 61, 33);
        LinearLayout header =
                (LinearLayout) layout.addToHeader(LinearLayout.vertical().spacing(8));
        optionList = new OptionRowList(this);
        int rowWidth = optionList.getRowWidth();

        LinearLayout titleRow = LinearLayout.horizontal().spacing(8);
        titleRow.addChild(new SpacerElement(rowWidth / 3, 1));
        StringWidget titleWidget = new StringWidget(TITLE, font);
        titleRow.addChild(titleWidget, titleRow.newCellSettings().alignVerticallyMiddle());
        searchBox = new EditBox(font, 0, 0, rowWidth / 3, 20, SEARCH);
        searchBox.setResponder(optionList::setSearch);
        titleRow.addChild(searchBox);
        header.addChild(titleRow);
        MultiLineTextWidget subtitle =
                new MultiLineTextWidget(SUBTITLE, font).setMaxWidth(rowWidth).setCentered(true);
        header.addChild(subtitle);

        layout.addToContents(optionList);

        LinearLayout footer =
                (LinearLayout) layout.addToFooter(LinearLayout.horizontal().spacing(4));
        addProfileButton(DebugScreenProfile.DEFAULT, footer);
        addProfileButton(DebugScreenProfile.PERFORMANCE, footer);
        net.minecraft.client.gui.components.AbstractWidget scaleButton =
                minecraft.options.debugGuiScale().createButton(minecraft.options);
        footer.addChild(scaleButton);
        net.minecraft.client.gui.components.Button doneButton = Button.builder(
                CommonComponents.GUI_DONE, btn -> onClose()).width(60).build();
        footer.addChild(doneButton);

        // 显式注册渲染组件：不依赖 visitWidgets 在不同加载器下的遍历差异
        addRenderableWidget(titleWidget);
        addRenderableWidget(subtitle);
        addRenderableWidget(searchBox);
        for (Button b : profileButtons) {
            addRenderableWidget(b);
        }
        addRenderableWidget(scaleButton);
        addRenderableWidget(doneButton);
        addRenderableWidget(optionList);

        repositionElements();
    }

    private void addProfileButton(DebugScreenProfile profile, LinearLayout footer) {
        Button button = Button.builder(
                        Component.translatable(profile.translationKey()),
                        btn -> {
                            minecraft.debugEntries.loadProfile(profile);
                            minecraft.debugEntries.save();
                            optionList.refreshEntries();
                            for (Button b : profileButtons) {
                                b.active = true;
                            }
                            btn.active = false;
                        })
                .width(120).build();
        button.active = !minecraft.debugEntries.isUsingProfile(profile);
        profileButtons.add(button);
        footer.addChild(button);
    }

    /** 选项状态变化后：所有配置档按钮恢复可点击外观（与原版一致）。 */
    public void deactivateProfileButtons() {
        for (Button b : profileButtons) {
            b.active = true;
        }
    }

    @Override
    protected void repositionElements() {
        layout.arrangeElements();
        if (optionList != null) {
            optionList.updateSize(width, layout);
        }
    }

    @Override
    protected void setInitialFocus() {
        setInitialFocus(searchBox);
    }
}