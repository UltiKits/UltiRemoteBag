package com.ultikits.plugins.remotebag.fixture;

import com.ultikits.ultitools.UltiTools;
import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

import java.util.List;
import java.util.UUID;

public final class LegacyBagFixturePlugin extends JavaPlugin {
    private static final UUID OWNER = UUID.fromString("cf20691a-c18b-4f40-bd6e-95138e8f422b");
    private static final NamespacedKey TEXT_MARKER = new NamespacedKey("bag_fixture", "text");
    private static final NamespacedKey NUMBER_MARKER = new NamespacedKey("bag_fixture", "number");

    @Override
    public void onEnable() {
        getServer().getScheduler().runTask(this, () -> {
            try {
                generate();
                getLogger().info("LEGACY_BAG_FIXTURE_WRITTEN " + OWNER);
            } catch (ReflectiveOperationException exception) {
                throw new IllegalStateException("Could not generate legacy RemoteBag rows", exception);
            }
        });
    }

    private void generate() throws ReflectiveOperationException {
        var framework = (UltiTools) getServer().getPluginManager().getPlugin("UltiTools");
        var module = framework.getPluginManager().getPluginList().stream()
                .filter(candidate -> candidate.getPluginName().equals("UltiRemoteBag"))
                .findFirst().orElseThrow();
        var serviceType = module.getClass().getClassLoader()
                .loadClass("com.ultikits.plugins.remotebag.service.RemoteBagService");
        Object service = module.getContext().getBean(serviceType);
        var readPage = serviceType.getMethod("readPage", UUID.class, int.class);
        var savePage = serviceType.getMethod("savePage", UUID.class, int.class, ItemStack[].class,
                readPage.getReturnType());
        Object empty = readPage.invoke(service, OWNER, 1);
        Object sparse = readPage.invoke(service, OWNER, 2);
        if (savePage.invoke(service, OWNER, 1, new ItemStack[54], empty) == null
                || savePage.invoke(service, OWNER, 2, sample(), sparse) == null) {
            throw new IllegalStateException("The legacy service did not save both fixture pages");
        }
    }

    private static ItemStack[] sample() {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        sword.editMeta(Damageable.class, meta -> {
            meta.displayName(Component.text("Remote Bag 6.x", NamedTextColor.AQUA));
            meta.lore(List.of(Component.text("First line", NamedTextColor.GREEN),
                    Component.text("Second line", NamedTextColor.GOLD).decorate(TextDecoration.BOLD)));
            meta.addEnchant(Enchantment.SHARPNESS, 3, false);
            meta.setDamage(27);
            meta.getPersistentDataContainer().set(TEXT_MARKER, PersistentDataType.STRING, "legacy-bag");
            meta.getPersistentDataContainer().set(NUMBER_MARKER, PersistentDataType.INTEGER, 791);
        });
        sword.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, false);
        ItemStack apples = new ItemStack(Material.GOLDEN_APPLE, 7);
        apples.setData(DataComponentTypes.MAX_STACK_SIZE, 16);
        ItemStack[] contents = new ItemStack[54];
        contents[3] = sword;
        contents[44] = apples;
        contents[45] = new ItemStack(Material.EMERALD, 9);
        contents[53] = new ItemStack(Material.AMETHYST_SHARD, 13);
        return contents;
    }
}
