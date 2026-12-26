package com.ultikits.plugins.remotebag.util;

import com.ultikits.plugins.remotebag.MockBukkitSupport;
import com.ultikits.plugins.remotebag.i18n.CatalogueText;
import com.ultikits.ultitools.interfaces.impl.logger.PluginLogger;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockbukkit.mockbukkit.MockBukkit;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

@DisplayName("Items given back that do not fit in the inventory")
class ItemReturnsTest {

    @BeforeEach
    void setUp() {
        MockBukkitSupport.ensureCleanState();
        MockBukkit.mock();
    }

    @AfterEach
    void tearDown() {
        MockBukkit.unmock();
    }

    /** MockBukkit has no mob pickup setting, so the player's world is a mock here and what it is asked to drop is read. */
    @Test
    @DisplayName("Are reserved for the player, and mobs cannot take them, before they enter the world")
    void dropsAreReservedForThePlayer() {
        ItemStack emeralds = new ItemStack(Material.EMERALD, 3);
        UUID id = UUID.randomUUID();
        World world = mock(World.class);
        Location feet = new Location(null, 1, 2, 3);
        PlayerInventory full = mock(PlayerInventory.class);
        when(full.addItem(any(ItemStack[].class))).thenReturn(new HashMap<>(Map.of(0, emeralds)));
        Player player = mock(Player.class);
        when(player.getUniqueId()).thenReturn(id);
        when(player.getInventory()).thenReturn(full);
        when(player.getWorld()).thenReturn(world);
        when(player.getLocation()).thenReturn(feet);

        ItemReturns.giveBack(player, mock(PluginLogger.class), CatalogueText.identityBagText(), id, 1, List.of(emeralds));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Consumer<? super Item>> beforeSpawn = ArgumentCaptor.forClass(Consumer.class);
        verify(world).dropItemNaturally(eq(feet), eq(emeralds), beforeSpawn.capture());
        verifyNoMoreInteractions(world);
        Item dropped = mock(Item.class);
        beforeSpawn.getValue().accept(dropped);
        verify(dropped).setOwner(id);
        verify(dropped).setCanMobPickup(false);
    }
}
