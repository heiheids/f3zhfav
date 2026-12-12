package com.heishan.f3zhfav.client.i18n;

import java.util.HashMap;
import java.util.Map;

/**
 * 调试选项中文翻译数据表。
 * 键 = 调试条目注册路径（游戏内每行选项显示的英文名称），值 = 中文名称。
 * 仅中文用户界面使用；表中没有的条目不显示翻译行。
 * 新增翻译只需在此表追加一行。
 */
public final class EntryZh {

    private static final Map<String, String> TABLE = new HashMap<>();

    static {
        TABLE.put("game_version", "游戏版本");
        TABLE.put("fps", "每秒帧数 (FPS)");
        TABLE.put("tps", "每秒刻数 (TPS)");
        TABLE.put("memory", "内存使用");
        TABLE.put("detailed_memory", "详细内存信息");
        TABLE.put("system_specs", "系统规格");
        TABLE.put("looking_at_block_state", "准星指向的方块状态");
        TABLE.put("looking_at_block_tags", "准星指向的方块标签");
        TABLE.put("looking_at_fluid_state", "准星指向的流体状态");
        TABLE.put("looking_at_fluid_tags", "准星指向的流体标签");
        TABLE.put("looking_at_entity", "准星指向的实体");
        TABLE.put("looking_at_entity_tags", "准星指向的实体标签");
        TABLE.put("chunk_render_stats", "区块渲染统计");
        TABLE.put("chunk_generation_stats", "区块生成统计");
        TABLE.put("chunk_source_stats", "区块来源统计");
        TABLE.put("entity_render_stats", "实体渲染统计");
        TABLE.put("particle_render_stats", "粒子渲染统计");
        TABLE.put("chunk_section_status", "区块分区状态");
        TABLE.put("chunk_load_status", "区块加载状态");
        TABLE.put("player_position", "玩家坐标");
        TABLE.put("player_section_position", "玩家分区坐标");
        TABLE.put("player_speed", "玩家速度");
        TABLE.put("light_levels", "光照等级");
        TABLE.put("lightmap_texture", "光照贴图");
        TABLE.put("heightmap", "高度图");
        TABLE.put("biome", "生物群系");
        TABLE.put("local_difficulty", "本地难度");
        TABLE.put("day_count", "天数计数");
        TABLE.put("entity_spawn_counts", "实体生成计数");
        TABLE.put("sound_mood", "声音氛围");
        TABLE.put("sound_cache", "声音缓存");
        TABLE.put("post_effects", "后期效果");
        TABLE.put("entity_hitboxes", "实体碰撞箱");
        TABLE.put("chunk_borders", "区块边界");
        TABLE.put("3d_crosshair", "三维准星");
        TABLE.put("chunk_section_paths", "区块分区路径");
        TABLE.put("gpu_utilization", "GPU 利用率");
        TABLE.put("simple_performance_impactors", "性能影响因素");
        TABLE.put("chunk_section_octree", "区块分区八叉树");
        TABLE.put("visualize_water_levels", "可视化水位");
        TABLE.put("visualize_heightmap", "可视化高度图");
        TABLE.put("visualize_collision_boxes", "可视化碰撞箱");
        TABLE.put("visualize_entity_supporting_blocks", "可视化实体支撑方块");
        TABLE.put("visualize_block_light_levels", "可视化方块光照");
        TABLE.put("visualize_sky_light_levels", "可视化天空光照");
        TABLE.put("visualize_solid_faces", "可视化实心面");
        TABLE.put("visualize_chunks_on_server", "可视化服务器区块");
        TABLE.put("visualize_sky_light_sections", "可视化天空光分区");
        TABLE.put("chunk_section_visibility", "区块分区可见性");
        TABLE.put("environment_attribute", "环境属性");
        TABLE.put("visualize_environment_attribute", "可视化环境属性");
    }

    private EntryZh() {
    }

    /** 取得条目路径对应的中文名称；无翻译时返回 null。 */
    public static String zhOf(String path) {
        return TABLE.get(path);
    }

    /** 翻译表条目数（用于自检日志）。 */
    public static int size() {
        return TABLE.size();
    }
}