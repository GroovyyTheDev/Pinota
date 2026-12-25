package dev.pinota.party;

import dev.pinota.PinotaPlugin;
import dev.pinota.Read;
import dev.pinota.Settings;
import dev.pinota.Text;
import dev.pinota.TimeText;
import dev.pinota.reward.Rewards;
import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Color;
import org.bukkit.Difficulty;
import org.bukkit.DyeColor;
import org.bukkit.FireworkEffect;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Ageable;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Firework;
import org.bukkit.entity.Item;
import org.bukkit.entity.Llama;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Vector;
import org.jetbrains.annotations.Nullable;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/** A pinata that is out there. All of this happens on the thread of its mob. */
public final class Pinata {

    /** Someone who hits it. */
    private static final class Hitter {
        /** Someone who leaves and comes back is another player for the server. */
        Player player;
        int hits;
        long last;

        Hitter(Player player) {
            this.player = player;
        }
    }

    private static final String TEAM = "pinota_";
    private static final List<NamedTextColor> RAINBOW = List.of(NamedTextColor.RED, NamedTextColor.GOLD, NamedTextColor.YELLOW,
            NamedTextColor.GREEN, NamedTextColor.AQUA, NamedTextColor.BLUE, NamedTextColor.LIGHT_PURPLE);
    private static final BossBar.Color[] BARS = {BossBar.Color.RED, BossBar.Color.YELLOW, BossBar.Color.GREEN, BossBar.Color.BLUE,
            BossBar.Color.PURPLE, BossBar.Color.PINK};
    private static final String[] CARPETS = {"red", "orange", "yellow", "lime", "light_blue", "blue", "purple", "pink"};
    /** Everything it does by itself is a multiple of this many ticks. */
    private static final int STEP = 5;
    private static final int BAR_TICKS = 20;
    /** Sweets that fly around at the same time. Many players hit it many times a second. */
    private static final int MOST_SWEETS = 30;
    /** Between two sounds of a hit. More of them are one loud noise, and everyone gets each. */
    private static final long SOUND_NANOS = 95_000_000;
    /** Below where it appeared. Further down it has fallen off something. */
    private static final int TOO_LOW = 30;

    private final PinotaPlugin plugin;
    private final PinataType type;
    private final Mob mob;
    private final Location home;
    private final int needed;
    private final Map<UUID, Hitter> hitters = new LinkedHashMap<>();
    private final BossBar bar;
    /** Null on Folia, which has no teams. */
    private final @Nullable Team team;
    private final boolean rainbow;
    /** Whether the colours of its name move. */
    private final boolean flows;
    /** Null if there is none. The name is above the mob as usual then. */
    private @Nullable Hologram hologram;
    /** Mobs with something on them do not teleport. */
    private volatile boolean teleports;
    private @Nullable ScheduledTask task;
    private @Nullable Chunk loaded;
    private volatile Location seen;
    private int hits;
    private @Nullable Hitter best;
    private long lastSound = System.nanoTime() - SOUND_NANOS;
    private int age;
    private int bigAgain;
    private double size;
    private boolean landed;
    /** Whether it was hit since the bar was sent. */
    private boolean barIsOld = true;
    private final AtomicInteger sweets = new AtomicInteger();
    private boolean over;

    private Pinata(PinotaPlugin plugin, PinataType type, Mob mob, Location home, int needed) {
        this.plugin = plugin;
        this.type = type;
        this.mob = mob;
        this.home = home;
        this.needed = needed;
        seen = home;
        Settings settings = plugin.settings();
        bar = BossBar.bossBar(Component.empty(), 1, settings.barColor == null ? BARS[0] : settings.barColor, settings.barStyle);
        rainbow = type.look().glow().equals("rainbow");
        flows = type.name().contains("<phase>");
        team = glows() ? makeTeam() : null;
        hologram = type.hologram() == null ? null : new Hologram(plugin, mob, type.hologram());
    }

    /** Only for the thread that owns the location. Null if the server does not let the mob be there. */
    static @Nullable Pinata appear(PinotaPlugin plugin, PinataType type, Location at) {
        // it would be gone after its first tick
        if (at.getWorld().getDifficulty() == Difficulty.PEACEFUL && Enemy.class.isAssignableFrom(type.mob().getEntityClass())) return null;
        Mob mob = at.getWorld().spawn(at, type.mob().getEntityClass().asSubclass(Mob.class), false, entity -> {
            entity.getPersistentDataContainer().set(plugin.key(), PersistentDataType.STRING, type.id());
            entity.setPersistent(false); // a restart would leave it behind without its party
        });
        if (!mob.isValid()) return null;
        int needed = type.hits().with(Bukkit.getOnlinePlayers().size());
        Pinata pinata = new Pinata(plugin, type, mob, at, needed);
        pinata.dress();
        pinata.task = mob.getScheduler().runAtFixedRate(plugin, task -> pinata.step(), pinata::vanish, 1, STEP);
        return pinata;
    }

    private void dress() {
        Bukkit.getMobGoals().removeAllGoals(mob);
        if (type.movement().speed() == 0) mob.setAware(false); // frogs and some others walk around without goals too
        mob.setRemoveWhenFarAway(false);
        mob.setCanPickupItems(false);
        mob.setCustomNameVisible(hologram == null);
        mob.setGlowing(glows());
        if (mob instanceof Ageable ageable) ageable.setAdult();
        size(type.size());
        if (mob instanceof Llama llama) {
            Llama.Color[] colors = Llama.Color.values();
            llama.setColor(type.look().llamaColor() == null ? colors[random().nextInt(colors.length)] : type.look().llamaColor());
            llama.setCarryingChest(type.look().chest());
            carpet(llama, type.look().carpet().equals("rainbow") ? "random" : type.look().carpet());
        }
        keepLoaded();
        look();
        showBar();
        mob.getWorld().spawnParticle(Particle.FIREWORK, middle(), 60, 0.5, 0.5, 0.5, 0.2);
    }

    private boolean glows() {
        return !type.look().glow().equals("off");
    }

    private @Nullable Team makeTeam() {
        NamedTextColor color = NamedTextColor.NAMES.value(type.look().glow());
        try {
            Team made = Bukkit.getScoreboardManager().getMainScoreboard().registerNewTeam(TEAM + mob.getUniqueId().toString().substring(0, 8));
            made.color(color == null ? RAINBOW.get(random().nextInt(RAINBOW.size())) : color);
            made.addEntity(mob);
            return made;
        } catch (UnsupportedOperationException e) {
            return null;
        }
    }

    /** A server that crashed during a party still has the team of its pinata. */
    public static void removeOldTeams() {
        try {
            for (Team team : Bukkit.getScoreboardManager().getMainScoreboard().getTeams()) {
                if (team.getName().startsWith(TEAM)) team.unregister();
            }
        } catch (UnsupportedOperationException e) {
            // Folia has none
        }
    }

    UUID id() {
        return mob.getUniqueId();
    }

    /** Where it was a moment ago. Any thread can ask. */
    Location seen() {
        return seen.clone();
    }

    Component name() {
        // the colours flow from one end of the name to the other and back again
        double phase = plugin.settings().animation == 0 ? 0 : Math.sin(age / 40.0);
        return Text.name(type.name(), phase);
    }

    int left() {
        return needed - hits;
    }

    private static Random random() {
        return ThreadLocalRandom.current();
    }

    private Location middle() {
        return mob.getLocation().add(0, mob.getHeight() / 2, 0);
    }

    private void step() {
        if (over) return;
        age += STEP;
        seen = mob.getLocation();
        if (type.seconds() > 0 && age >= type.seconds() * 20) {
            leave();
            return;
        }
        if (bigAgain > 0 && age >= bigAgain) {
            bigAgain = 0;
            size(type.size());
        }
        int animation = plugin.settings().animation;
        if (animation > 0 && age % roundUp(animation) == 0) look();
        else if (barIsOld) updateTexts();
        if (age % BAR_TICKS == 0) {
            showBar();
            if (hologram != null && hologram.ticks()) hologram.write(state(name()));
        }
        if (hologram != null && !teleports && !hologram.keep(age, size)) {
            hologram = null;
            mob.setCustomNameVisible(true);
            updateTexts();
        }
        particles();
        if (age % roundUp(type.movement().every()) == 0) {
            keepLoaded();
            move();
        }
    }

    private static int roundUp(int ticks) {
        return (ticks + STEP - 1) / STEP * STEP;
    }

    /** One step of the colours. */
    private void look() {
        int step = age / Math.max(STEP, roundUp(plugin.settings().animation));
        if (flows || barIsOld) updateTexts();
        if (plugin.settings().barColor == null) bar.color(BARS[step / 2 % BARS.length]);
        if (team != null && rainbow) team.color(RAINBOW.get(step % RAINBOW.size()));
        if (mob instanceof Llama llama && type.look().carpet().equals("rainbow")) carpet(llama, CARPETS[step % CARPETS.length]);
    }

    private void updateTexts() {
        Component name = name();
        if (hologram == null) mob.customName(name);
        else hologram.write(state(name));
        bar.name(plugin.messages().component("party.bar", "pinata", name, "hits", left()));
        bar.progress(Math.clamp((float) left() / needed, 0, 1));
        barIsOld = false;
    }

    private Hologram.State state(Component name) {
        String time = type.seconds() == 0 ? null : TimeText.clock(Math.max(0, type.seconds() - age / 20));
        return new Hologram.State(name, left(), needed, time, hitters.size(), best == null ? null : best.player.getName(), best == null ? 0 : best.hits);
    }

    /** To those who should see it. They come and go. */
    private void showBar() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (plugin.party().seesBar(player)) player.showBossBar(bar);
            else player.hideBossBar(bar);
        }
    }

    /** They circle around it. */
    private void particles() {
        Particle particle = type.look().particles();
        if (particle == null) return;
        int count = type.look().particleCount();
        double radius = 0.4 + mob.getWidth() * 0.8;
        for (int i = 0; i < count; i++) {
            double angle = age * 0.06 + Math.PI * 2 * i / count;
            mob.getWorld().spawnParticle(particle, middle().add(Math.cos(angle) * radius, 0, Math.sin(angle) * radius), 1, 0, 0, 0, 0);
        }
    }

    /** Its chunk stays loaded, or it would be gone as soon as nobody is near. */
    private void keepLoaded() {
        Chunk here = mob.getChunk();
        if (loaded != null && loaded.getX() == here.getX() && loaded.getZ() == here.getZ()) return;
        here.addPluginChunkTicket(plugin);
        if (loaded != null) loaded.removePluginChunkTicket(plugin);
        loaded = here;
    }

    private void move() {
        Location here = mob.getLocation();
        PinataType.Movement how = type.movement();
        double x = here.getX() - home.getX();
        double z = here.getZ() - home.getZ();
        if (!landed && mob.isOnGround()) { // it can appear in the air
            landed = true;
            home.setY(here.getY());
        }
        boolean fell = here.getY() < (landed ? home.getY() - TOO_LOW : here.getWorld().getMinHeight());
        if (mob.isInWater() || mob.isInLava() || fell || Math.hypot(x, z) > how.range() + 8) {
            teleport(home);
            return;
        }
        if (how.speed() == 0) return;
        Player nearest = how.shy() == 0 ? null : here.getNearbyPlayers(how.shy(), this::isScary).stream()
                .min(Comparator.comparingDouble(player -> player.getLocation().distanceSquared(here))).orElse(null);
        // nobody is close, so it only strolls around now and then
        if (nearest == null && random().nextInt(4) != 0) return;
        double angle = random().nextDouble(Math.PI * 2);
        if (nearest != null) {
            Vector away = here.toVector().subtract(nearest.getLocation().toVector());
            angle = Math.atan2(away.getZ(), away.getX());
        }
        for (int i = 0; i < 4; i++) {
            Location target = spot(here, angle + (random().nextDouble() - 0.5) * (1 + i), 6 + random().nextInt(5));
            if (target != null && mob.getPathfinder().moveTo(target, nearest == null ? how.speed() * 0.6 : how.speed())) return;
        }
    }

    private void teleport(Location to) {
        teleports = true;
        if (hologram != null) hologram.remove();
        mob.teleportAsync(to).whenComplete((done, problem) -> teleports = false);
    }

    private boolean isScary(Player player) {
        return !player.isDead() && player.getGameMode() != GameMode.SPECTATOR;
    }

    /** Ground in a direction that is in its range, or null. */
    private @Nullable Location spot(Location from, double angle, double distance) {
        Location target = from.clone().add(Math.cos(angle) * distance, 0, Math.sin(angle) * distance);
        Vector fromHome = target.toVector().subtract(home.toVector()).setY(0);
        double range = type.movement().range();
        if (fromHome.length() > range) {
            Vector closer = fromHome.normalize().multiply(range);
            target = home.clone().add(closer.getX(), from.getY() - home.getY(), closer.getZ());
        }
        if (!target.isChunkLoaded() || !Bukkit.isOwnedByCurrentRegion(target)) return null;
        return Places.ground(target);
    }

    private void size(double size) {
        this.size = size;
        AttributeInstance scale = mob.getAttribute(Attribute.SCALE);
        if (scale != null) scale.setBaseValue(size);
    }

    private static void carpet(Llama llama, String color) {
        Material carpet = color.equals("none") ? null : PinataType.carpetOf(color.equals("random") ? CARPETS[random().nextInt(CARPETS.length)] : color);
        llama.getInventory().setDecor(carpet == null ? null : ItemStack.of(carpet));
    }

    /**
     * Someone hit it.
     *
     * @param with what they had in the hand, or null if that is not known
     */
    void hit(Player player, @Nullable Material with) {
        if (over) return;
        Settings settings = plugin.settings();
        String problem = !player.hasPermission("pinota.hit") ? "hit.no-permission"
                : !settings.hitItems.isEmpty() && !settings.hitItems.contains(with) ? "hit.wrong-item"
                : settings.votedWithin > 0 && !plugin.votes().votedWithin(player, settings.votedWithin) ? "hit.vote-first" : null;
        if (problem != null) {
            plugin.messages().send(player, problem, "items", settings.hitItems.stream()
                    .map(item -> item.name().toLowerCase(Locale.ROOT).replace('_', ' ')).sorted().toList().toString().replaceAll("[\\[\\]]", ""));
            return;
        }
        Hitter hitter = hitters.computeIfAbsent(player.getUniqueId(), id -> new Hitter(player));
        hitter.player = player;
        long now = System.nanoTime();
        if (hitter.hits > 0 && now - hitter.last < settings.hitCooldown * 1e9) return;
        hitter.last = now;
        hitter.hits++;
        hits++;
        if (best == null || hitter.hits > best.hits) best = hitter;

        if (now - lastSound >= SOUND_NANOS) {
            lastSound = now;
            mob.playHurtAnimation(0);
            hitSound();
        }
        candy(Math.min(3, MOST_SWEETS - sweets.get()));
        type.prizes().hit().give(plugin, player, "player", player.getName(), "hits", hitter.hits, "pinata", type.id());
        if (left() <= 0) {
            burst(player);
            return;
        }
        barIsOld = true;
        plugin.messages().send(player, "hit.left", "hits", left());
        trick();
    }

    private void hitSound() {
        Sound own = type.look().hitSound();
        if (own != null) {
            play(own);
            return;
        }
        org.bukkit.Sound hurt = mob.getHurtSound();
        mob.getWorld().playSound(middle(), hurt == null ? org.bukkit.Sound.BLOCK_WOOL_BREAK : hurt, 1, 1.3f);
    }

    /** To everyone around it. */
    private void play(@Nullable Sound sound) {
        Location at = middle();
        if (sound != null) mob.getWorld().playSound(sound, at.getX(), at.getY(), at.getZ());
    }

    /** Sweets that fly out. Nobody can pick them up, and they are gone after a moment. */
    private void candy(int count) {
        if (type.look().candy().isEmpty()) return;
        for (int i = 0; i < count; i++) {
            ItemStack sweet = ItemStack.of(type.look().candy().get(random().nextInt(type.look().candy().size())));
            Item item = mob.getWorld().dropItem(middle(), sweet, made -> {
                made.getPersistentDataContainer().set(plugin.key(), PersistentDataType.STRING, "candy");
                made.setCanPlayerPickup(false);
                made.setCanMobPickup(false);
                made.setPersistent(false);
                made.setVelocity(new Vector(random().nextDouble() - 0.5, 0.8 + random().nextDouble() * 0.5, random().nextDouble() - 0.5).multiply(0.4));
            });
            sweets.incrementAndGet();
            item.getScheduler().runDelayed(plugin, task -> {
                item.remove();
                sweets.decrementAndGet();
            }, sweets::decrementAndGet, 30 + random().nextInt(20));
        }
    }

    private void trick() {
        double at = random().nextDouble(100);
        for (Map.Entry<Trick, Trick.How> entry : type.tricks().entrySet()) {
            at -= entry.getValue().chance();
            if (at >= 0) continue;
            if (play(entry.getKey(), entry.getValue())) {
                play(Read.sound(entry.getValue().sound()));
                mob.getLocation().getNearbyPlayers(20).forEach(player -> plugin.messages().send(player, "trick." + entry.getKey().key()));
            }
            return;
        }
    }

    /** @return false if it is not possible right now */
    private boolean play(Trick trick, Trick.How how) {
        Location here = mob.getLocation();
        switch (trick) {
            case TELEPORT -> {
                Location to = spot(here, random().nextDouble(Math.PI * 2), (0.4 + random().nextDouble() * 0.6) * how.radius());
                if (to == null) return false;
                mob.getWorld().spawnParticle(Particle.PORTAL, middle(), 60, 0.5, 0.8, 0.5, 0.5);
                teleport(to);
            }
            case KNOCKBACK -> {
                for (Player player : here.getNearbyPlayers(how.radius(), this::isScary)) {
                    player.getScheduler().execute(plugin, () -> {
                        Vector away = player.getLocation().toVector().subtract(here.toVector()).setY(0);
                        if (away.lengthSquared() < 0.01) away = new Vector(1, 0, 0);
                        player.setVelocity(away.normalize().multiply(how.strength()).setY(0.45));
                    }, null, 1);
                }
            }
            case JUMP -> mob.setVelocity(new Vector((random().nextDouble() - 0.5) * 0.6, how.strength(), (random().nextDouble() - 0.5) * 0.6));
            case SHRINK -> {
                if (bigAgain > 0) return false;
                size(type.size() * 0.45);
                bigAgain = age + (int) (how.seconds() * 20);
            }
            case SPEED -> {
                int ticks = (int) (how.seconds() * 20);
                PotionEffect faster = new PotionEffect(PotionEffectType.SPEED, ticks, Math.max(0, (int) how.strength() - 1), false, false, true);
                PotionEffect swim = new PotionEffect(PotionEffectType.DOLPHINS_GRACE, ticks, 0, false, false, true);
                for (Player player : here.getNearbyPlayers(how.radius(), this::isScary)) {
                    player.getScheduler().execute(plugin, () -> player.addPotionEffects(List.of(faster, swim)), null, 1);
                }
            }
        }
        return true;
    }

    private void burst(Player last) {
        Component name = name();
        List<Hitter> ranking = new ArrayList<>(hitters.values());
        ranking.sort(Comparator.comparingInt(hitter -> -hitter.hits)); // who was first stays in front
        candy(20);
        for (int i = 0; i < type.look().fireworks(); i++) firework(i);
        mob.getWorld().playSound(middle(), org.bukkit.Sound.ENTITY_FIREWORK_ROCKET_LARGE_BLAST, 1, 1);
        remove();

        Audience all = plugin.party().audience();
        plugin.messages().send(all, "broken", "pinata", name, "player", last.getName());
        for (int i = 0; i < Math.min(3, ranking.size()); i++) {
            plugin.messages().line(all, "broken-line", "rank", i + 1, "player", ranking.get(i).player.getName(), "hits", ranking.get(i).hits);
        }
        reward(ranking, last);
        plugin.party().ended(this);
    }

    private void reward(List<Hitter> ranking, Player last) {
        PinataType.Prizes prizes = type.prizes();
        for (int i = 0; i < ranking.size(); i++) {
            Hitter hitter = ranking.get(i);
            Player player = Bukkit.getPlayer(hitter.player.getUniqueId());
            if (player == null) continue;
            Object[] values = {"player", player.getName(), "hits", hitter.hits, "rank", i + 1, "pinata", type.id()};
            if (player.equals(last)) prizes.lastHit().give(plugin, last, values);
            if (hitter.hits >= prizes.minHits()) prizes.everyone().give(plugin, player, values);
            prizes.top().getOrDefault(i + 1, Rewards.NONE).give(plugin, player, values);
        }
        if (prizes.minHits() == 0) {
            for (Player player : Bukkit.getOnlinePlayers()) {
                if (!hitters.containsKey(player.getUniqueId())) {
                    prizes.everyone().give(plugin, player, "player", player.getName(), "hits", 0, "rank", 0, "pinata", type.id());
                }
            }
        }
        prizes.once().run(plugin, "player", last.getName(), "pinata", type.id());
    }

    private void firework(int number) {
        Location at = middle().add((random().nextDouble() - 0.5) * 4, 0, (random().nextDouble() - 0.5) * 4);
        mob.getWorld().spawn(at, Firework.class, firework -> {
            FireworkMeta meta = firework.getFireworkMeta();
            DyeColor[] dyes = DyeColor.values();
            Color first = dyes[random().nextInt(dyes.length)].getFireworkColor();
            Color second = dyes[random().nextInt(dyes.length)].getFireworkColor();
            FireworkEffect.Type[] shapes = FireworkEffect.Type.values();
            meta.addEffect(FireworkEffect.builder().with(shapes[random().nextInt(shapes.length)]).withColor(first).withFade(second).trail(true).build());
            firework.setFireworkMeta(meta);
            firework.setTicksToDetonate(8 + number * 3);
            firework.setPersistent(false);
            firework.getPersistentDataContainer().set(plugin.key(), PersistentDataType.STRING, "firework");
        });
    }

    /** Nobody was fast enough. */
    private void leave() {
        mob.getWorld().spawnParticle(Particle.CLOUD, middle(), 40, 0.4, 0.6, 0.4, 0.05);
        remove();
        vanished();
    }

    /** Something else took the mob away, such as /kill. */
    private void vanish() {
        if (over) return;
        cleanUp();
        if (hologram != null) hologram.remove();
        vanished();
    }

    private void vanished() {
        plugin.messages().send(plugin.party().audience(), "party.gone", "pinata", name(), "hits", left());
        plugin.party().ended(this);
    }

    /** Takes it away without a word. */
    void remove() {
        if (over) return;
        cleanUp();
        if (hologram != null) hologram.remove();
        mob.remove();
    }

    /** From any thread. */
    void removeSoon() {
        mob.getScheduler().execute(plugin, this::remove, null, 1);
    }

    /** Takes away everything but the mob and what is on it. */
    void cleanUp() {
        over = true;
        if (task != null) task.cancel();
        Bukkit.getOnlinePlayers().forEach(player -> player.hideBossBar(bar));
        if (loaded != null) loaded.removePluginChunkTicket(plugin);
        if (team != null) team.unregister();
    }
}
