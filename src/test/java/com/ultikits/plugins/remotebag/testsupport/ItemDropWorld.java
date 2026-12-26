package com.ultikits.plugins.remotebag.testsupport;

import org.bukkit.Location;
import org.bukkit.entity.Item;
import org.bukkit.inventory.ItemStack;
import org.mockbukkit.mockbukkit.ServerMock;
import org.mockbukkit.mockbukkit.entity.PlayerMock;
import org.mockbukkit.mockbukkit.world.WorldMock;

import java.util.function.Consumer;

import static org.mockito.AdditionalAnswers.delegatesTo;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doNothing;
import static org.mockito.Mockito.mock;

/**
 * A MockBukkit world whose dropped items take {@code setCanMobPickup}, which MockBukkit does not implement: it aborts
 * the test there, and an aborted test is reported as skipped. Everything else is MockBukkit's own.
 */
public final class ItemDropWorld extends WorldMock {

    /** Moves {@code player} to a new world of this kind. */
    public static void moveIn(PlayerMock player) {
        ItemDropWorld world = new ItemDropWorld();
        world.setName("item-drops-" + player.getUniqueId());
        ((ServerMock) player.getServer()).addWorld(world);
        player.setLocation(new Location(world, 0, 65, 0));
    }

    @Override
    public Item dropItemNaturally(Location location, ItemStack stack, Consumer<? super Item> beforeSpawn) {
        return super.dropItemNaturally(location, stack, dropped -> {
            Item taken = mock(Item.class, delegatesTo(dropped));
            doNothing().when(taken).setCanMobPickup(anyBoolean());
            beforeSpawn.accept(taken);
        });
    }
}
