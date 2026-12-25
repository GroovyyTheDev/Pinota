package dev.pinota.votes;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;

import java.lang.reflect.Method;
import java.util.Objects;

/** Gets votes from Votifier, NuVotifier and everything else that has the same event. */
public final class VotePlugin {

    /** Gets who voted, where, and the time the site wrote on it, which can be empty. */
    @FunctionalInterface
    public interface Handler {
        void vote(String name, String site, String stamp);
    }

    private VotePlugin() {
    }

    /** @return false if there is no such plugin */
    public static boolean listen(Plugin plugin, Handler onVote) {
        try {
            Class<? extends Event> type = Class.forName("com.vexsoftware.votifier.model.VotifierEvent").asSubclass(Event.class);
            Method vote = type.getMethod("getVote");
            Method name = vote.getReturnType().getMethod("getUsername");
            Method site = vote.getReturnType().getMethod("getServiceName");
            Method stamp = vote.getReturnType().getMethod("getTimeStamp");
            Bukkit.getPluginManager().registerEvent(type, new Listener() { }, EventPriority.NORMAL, (listener, event) -> {
                try {
                    Object got = vote.invoke(event);
                    String voter = Objects.toString(name.invoke(got), "").trim();
                    String from = Objects.toString(site.invoke(got), "");
                    String time = Objects.toString(stamp.invoke(got), "");
                    Bukkit.getGlobalRegionScheduler().execute(plugin, () -> onVote.vote(voter, from, time));
                } catch (ReflectiveOperationException e) {
                    plugin.getLogger().warning("A vote could not be read: " + e);
                }
            }, plugin);
            return true;
        } catch (ReflectiveOperationException e) {
            return false;
        }
    }
}
