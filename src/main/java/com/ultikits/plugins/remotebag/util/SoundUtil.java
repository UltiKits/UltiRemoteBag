package com.ultikits.plugins.remotebag.util;

import com.ultikits.plugins.remotebag.config.RemoteBagConfig;

import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * 音效工具类 / Sound helper.
 *
 * <p>Operators keep writing sound names the 6.x way -- an enum-style name such as {@code BLOCK_CHEST_OPEN}, and
 * 6.x resolved those through XSeries. Paper 26.3 has no such enum: the names live in {@link Registry#SOUNDS}
 * under keys like {@code minecraft:block.chest.open}. This class resolves an operator's name against the Paper
 * registry, accepting the old spellings (handbook rule: an operator's existing configuration keeps working) and
 * changing nothing in the file.
 *
 * @author wisdomme
 * @version 1.0.0
 */
public final class SoundUtil {

    /**
     * Old spellings whose vanilla key is not the same words with dots: 6.x accepted them through XSeries' alias
     * table, so they are named here. Anything else is tried as written, and then with dots and underscores
     * treated as the same character.
     */
    private static final Map<String, String> LEGACY_KEYS = Map.ofEntries(
            Map.entry("CLICK", "ui.button.click"),
            Map.entry("UI_BUTTON_CLICK", "ui.button.click"),
            Map.entry("CHEST_OPEN", "block.chest.open"),
            Map.entry("CHEST_CLOSE", "block.chest.close"),
            Map.entry("BLOCK_CHEST_OPEN", "block.chest.open"),
            Map.entry("BLOCK_CHEST_CLOSE", "block.chest.close"),
            Map.entry("VILLAGER_NO", "entity.villager.no"),
            Map.entry("ENTITY_VILLAGER_NO", "entity.villager.no"),
            Map.entry("VILLAGER_YES", "entity.villager.yes"),
            Map.entry("NOTE_PLING", "block.note_block.pling"),
            Map.entry("PLING", "block.note_block.pling"),
            Map.entry("LEVELUP", "entity.player.levelup"),
            Map.entry("ENTITY_PLAYER_LEVELUP", "entity.player.levelup"),
            Map.entry("ORB_PICKUP", "entity.experience_orb.pickup"),
            Map.entry("ENTITY_EXPERIENCE_ORB_PICKUP", "entity.experience_orb.pickup"),
            Map.entry("ITEM_BREAK", "entity.item.break"),
            Map.entry("ITEM_PICKUP_BREAK", "entity.item.break"),
            Map.entry("ANVIL_USE", "block.anvil.use"),
            Map.entry("ANVIL_BREAK", "block.anvil.break"),
            Map.entry("AMBIENT_CAVE", "ambient.cave"),
            Map.entry("ENDERMAN_STARE", "entity.enderman.stare"),
            Map.entry("ZOMBIE_AMBIENT", "entity.zombie.ambient"),
            Map.entry("SKELETON_AMBIENT", "entity.skeleton.ambient"),
            Map.entry("POP", "entity.item.pickup"),
            Map.entry("ENTITY_ITEM_PICKUP", "entity.item.pickup"));

    /** Names already reported as unknown, so each is reported once however often it would have played. */
    private static final Set<String> REPORTED = ConcurrentHashMap.newKeySet();
    private static volatile Consumer<String> unknownNameReport = name -> { };

    private SoundUtil() {
        // 工具类禁止实例化
    }

    /**
     * Sets who is told about a configured name that matches no sound; each name is reported once.
     *
     * @param report receives the name as the operator wrote it
     */
    public static void reportUnknownNamesTo(Consumer<String> report) {
        REPORTED.clear();
        unknownNameReport = report;
    }

    /**
     * The sound an operator's name names, in the Paper registry.
     *
     * @param soundName a 6.x enum-style name, a namespaced key, or a registry name
     * @return the sound, or empty when the name is none of those
     */
    public static Optional<Sound> resolve(String soundName) {
        if (soundName == null || soundName.trim().isEmpty()) {
            return Optional.empty();
        }
        String written = soundName.trim();
        Sound direct = Registry.SOUNDS.match(written);
        if (direct == null) {
            direct = Registry.SOUNDS.match(written.toUpperCase(Locale.ROOT));
        }
        if (direct != null) {
            return Optional.of(direct);
        }
        String legacy = LEGACY_KEYS.get(written.toUpperCase(Locale.ROOT));
        if (legacy != null) {
            return Optional.ofNullable(Registry.SOUNDS.get(NamespacedKey.minecraft(legacy)));
        }
        // BLOCK_NOTE_BLOCK_PLING does not say which underscores are dots in block.note_block.pling (#122).
        String wanted = dotted(written.indexOf(':') < 0 ? NamespacedKey.MINECRAFT + ":" + written : written);
        return Registry.SOUNDS.keyStream().filter(key -> dotted(key.toString()).equals(wanted)).findFirst()
                .map(Registry.SOUNDS::get);
    }

    private static String dotted(String name) {
        return name.toLowerCase(Locale.ROOT).replace('_', '.');
    }

    /**
     * 播放指定音效 / Play one sound if its name resolves.
     *
     * @param player    玩家
     * @param soundName 音效名称（6.x 的枚举式写法或原生命名空间键）
     * @param volume    音量 (0.0-1.0)
     * @param pitch     音调 (0.5-2.0)
     */
    public static void playSound(Player player, String soundName, float volume, float pitch) {
        if (player == null) {
            return;
        }
        Optional<Sound> sound = resolve(soundName);
        if (sound.isPresent()) {
            player.playSound(player.getLocation(), sound.get(), volume, pitch);
        } else if (soundName != null && !soundName.isBlank() && REPORTED.add(soundName)) {
            unknownNameReport.accept(soundName);
        }
    }

    /**
     * 使用配置播放音效.
     *
     * @param player    玩家
     * @param soundName 音效名称
     * @param config    配置对象
     */
    public static void playSound(Player player, String soundName, RemoteBagConfig config) {
        if (!config.isSoundEnabled()) {
            return;
        }
        playSound(player, soundName, (float) config.getSoundVolume(), (float) config.getSoundPitch());
    }

    /**
     * 播放打开背包音效.
     *
     * @param player 玩家
     * @param config 配置对象
     */
    public static void playOpenSound(Player player, RemoteBagConfig config) {
        if (!config.isSoundEnabled()) {
            return;
        }
        playSound(player, config.getOpenSound(), (float) config.getSoundVolume(), (float) config.getSoundPitch());
    }

    /**
     * 播放关闭背包音效.
     *
     * @param player 玩家
     * @param config 配置对象
     */
    public static void playCloseSound(Player player, RemoteBagConfig config) {
        if (!config.isSoundEnabled()) {
            return;
        }
        playSound(player, config.getCloseSound(), (float) config.getSoundVolume(), (float) config.getSoundPitch());
    }

    /**
     * 播放购买成功音效.
     *
     * @param player 玩家
     * @param config 配置对象
     */
    public static void playPurchaseSound(Player player, RemoteBagConfig config) {
        if (!config.isSoundEnabled()) {
            return;
        }
        playSound(player, config.getPurchaseSound(), (float) config.getSoundVolume(), (float) config.getSoundPitch());
    }

    /**
     * 播放错误提示音效.
     *
     * @param player 玩家
     * @param config 配置对象
     */
    public static void playErrorSound(Player player, RemoteBagConfig config) {
        if (!config.isSoundEnabled()) {
            return;
        }
        playSound(player, config.getErrorSound(), (float) config.getSoundVolume(), (float) config.getSoundPitch());
    }

    /**
     * 播放翻页音效（轻微的点击音效）.
     *
     * @param player 玩家
     * @param config 配置对象
     */
    public static void playPageSound(Player player, RemoteBagConfig config) {
        if (!config.isSoundEnabled()) {
            return;
        }
        playSound(player, "UI_BUTTON_CLICK", (float) (config.getSoundVolume() * 0.5), (float) config.getSoundPitch());
    }
}
