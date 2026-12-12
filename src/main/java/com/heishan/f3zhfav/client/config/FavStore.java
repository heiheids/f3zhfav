package com.heishan.f3zhfav.client.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import com.heishan.f3zhfav.F3ZhFav;

/**
 * 收藏（心形置顶）数据存取。
 * 文件格式：config/f3zhfav/favorites.txt，每行一个调试条目路径，顺序即置顶顺序。
 * 配置目录由各加载器适配层在初始化时注入（initConfigDir），本类不依赖任何加载器 API。
 */
public final class FavStore {

    private static final List<String> FAVORITES = new ArrayList<>();
    private static Path configDir = Paths.get("config");

    private FavStore() {
    }

    /** 由各加载器适配层注入配置根目录（NeoForge: FMLPaths.CONFIGDIR / Fabric: getConfigDir）。 */
    public static void initConfigDir(Path dir) {
        if (dir != null) {
            configDir = dir;
        }
    }

    private static Path file() {
        return configDir.resolve(F3ZhFav.MOD_ID).resolve("favorites.txt");
    }

    public static void load() {
        FAVORITES.clear();
        Path p = file();
        if (!Files.exists(p)) {
            return;
        }
        try {
            for (String line : Files.readAllLines(p, StandardCharsets.UTF_8)) {
                String s = line.trim();
                if (!s.isEmpty() && !s.startsWith("#") && !FAVORITES.contains(s)) {
                    FAVORITES.add(s);
                }
            }
        } catch (IOException e) {
            F3ZhFav.LOG.warn("load favorites failed", e);
        }
    }

    private static void save() {
        try {
            Path p = file();
            Files.createDirectories(p.getParent());
            List<String> lines = new ArrayList<>(FAVORITES);
            lines.add(0, "# f3zhfav favorites (one debug entry path per line, order = pin order)");
            Files.write(p, lines, StandardCharsets.UTF_8);
        } catch (IOException e) {
            F3ZhFav.LOG.warn("save favorites failed", e);
        }
    }

    /** 按收藏顺序返回全部收藏路径。 */
    public static List<String> favorites() {
        return List.copyOf(FAVORITES);
    }

    public static boolean isFavorite(String path) {
        return FAVORITES.contains(path);
    }

    /** 切换收藏状态，返回切换后的状态（true=已收藏）。 */
    public static boolean toggle(String path) {
        if (!FAVORITES.remove(path)) {
            FAVORITES.add(path);
            save();
            return true;
        }
        save();
        return false;
    }

    /** 供翻译表等外部模块按收藏顺序遍历使用。 */
    public static Set<String> favoriteSet() {
        return new LinkedHashSet<>(FAVORITES);
    }
}