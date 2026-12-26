package dev.pinota.party;

import dev.pinota.PinotaPlugin;
import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.AbstractArrow;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.ThrowableProjectile;
import org.bukkit.event.Cancellable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityCombustEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.EntityTransformEvent;
import org.bukkit.event.entity.ItemMergeEvent;
import org.bukkit.event.entity.PigZapEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jetbrains.annotations.Nullable;

/** Turns hits into hits on the pinata, and keeps everything else away from it. */
public final class PartyListener implements Listener {

    /** Time for a login plugin or the loading of the inventory before rewards are handed out. */
    private static final int PAY_TICKS = 60;

    private final PinotaPlugin plugin;

    public PartyListener(PinotaPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean isOurs(Entity entity) {
        return entity.getPersistentDataContainer().has(plugin.key());
    }

    private void protect(Entity entity, Cancellable event) {
        if (isOurs(entity)) event.setCancelled(true);
    }

    /** First, because plugins that protect land leave damage alone that is cancelled already. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onDamage(EntityDamageEvent event) {
        if (event instanceof EntityDamageByEntityEvent by) {
            if (isOurs(by.getDamager())) event.setCancelled(true); // neither its fireworks nor the mob itself hurt anyone
        }
        if (!isOurs(event.getEntity()) || event.getCause() == EntityDamageEvent.DamageCause.KILL) return;
        event.setCancelled(true);
        Pinata pinata = plugin.party().find(event.getEntity().getUniqueId());
        if (pinata == null || !(event instanceof EntityDamageByEntityEvent by)) return;
        if (by.getDamager() instanceof Player player) {
            hitByHand(pinata, player);
        } else if (by.getDamager() instanceof Projectile projectile && projectile.getShooter() instanceof Player player) {
            pinata.hit(player, weapon(projectile, player));
        }
    }

    /**
     * A hit counts here, before the game works out the damage. Otherwise the game would take it for a hit without any, and
     * send its sound to everyone around, and on some versions the whole inventory to the player.
     */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        Pinata pinata = isOurs(event.getAttacked()) ? plugin.party().find(event.getAttacked().getUniqueId()) : null;
        if (pinata == null) return;
        event.setCancelled(true);
        if (event.willAttack()) hitByHand(pinata, event.getPlayer());
    }

    private static void hitByHand(Pinata pinata, Player player) {
        if (pinata.isSeenBy(player)) pinata.hit(player, player.getInventory().getItemInMainHand().getType());
    }

    private static @Nullable Material weapon(Projectile projectile, Player player) {
        if (projectile instanceof AbstractArrow arrow && arrow.getWeapon() != null) return arrow.getWeapon().getType();
        if (projectile instanceof ThrowableProjectile thrown) return thrown.getItem().getType();
        // on Folia the player can be too far away to look
        return Bukkit.isOwnedByCurrentRegion(player) ? player.getInventory().getItemInMainHand().getType() : null;
    }

    /** A region without mobs is still a good place for a party. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSpawn(CreatureSpawnEvent event) {
        if (event.isCancelled() && isOurs(event.getEntity())) event.setCancelled(false);
    }

    @EventHandler
    public void onDeath(EntityDeathEvent event) {
        if (!isOurs(event.getEntity())) return;
        event.getDrops().clear();
        event.setDroppedExp(0);
    }

    @EventHandler
    public void onFire(EntityCombustEvent event) {
        protect(event.getEntity(), event);
    }

    @EventHandler
    public void onTarget(EntityTargetEvent event) {
        protect(event.getEntity(), event);
        if (event.getTarget() != null) protect(event.getTarget(), event);
    }

    @EventHandler
    public void onTransform(EntityTransformEvent event) {
        protect(event.getEntity(), event);
    }

    /** Lightning. The game has an event of its own for pigs. */
    @EventHandler
    public void onPigZap(PigZapEvent event) {
        protect(event.getEntity(), event);
    }

    /** In a boat it could be taken away. */
    @EventHandler
    public void onMount(EntityMountEvent event) {
        if (event.getEntity() instanceof Mob) protect(event.getEntity(), event); // a hologram may ride
    }

    @EventHandler
    public void onPortal(EntityPortalEvent event) {
        protect(event.getEntity(), event);
    }

    /** No riding, trading or shearing. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEntityEvent event) {
        protect(event.getRightClicked(), event);
    }

    @EventHandler
    public void onLeash(PlayerLeashEntityEvent event) {
        protect(event.getEntity(), event);
    }

    @EventHandler
    public void onHopper(InventoryPickupItemEvent event) {
        protect(event.getItem(), event);
    }

    @EventHandler
    public void onMerge(ItemMergeEvent event) {
        protect(event.getEntity(), event);
        protect(event.getTarget(), event);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        plugin.hidden().join(player);
        player.getScheduler().execute(plugin, () -> plugin.votes().payWaiting(player), null, PAY_TICKS);
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent event) {
        plugin.hidden().update(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        plugin.hidden().quit(event.getPlayer());
        plugin.party().quit(event.getPlayer());
    }
}
