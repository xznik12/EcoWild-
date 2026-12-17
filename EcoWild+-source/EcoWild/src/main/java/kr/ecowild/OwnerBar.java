package kr.ecowild;

import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 다른 사람의 땅 안에 있는 동안 액션바에 "○○님의 땅" 만 표시.
 * 기존 LandManager 의 메모리 캐시만 조회하므로 DB 접근이 없고 별도 보호 로직도 없다.
 * 내 땅/주인 없는 땅에서는 아무것도 보내지 않으며, 다른 땅에서 막 벗어난 순간에만 액션바를 한 번 비운다.
 */
public final class OwnerBar {
    private final EcoWild pl;
    private final Set<UUID> showing = new HashSet<>();
    private BukkitTask task;

    public OwnerBar(EcoWild pl) { this.pl = pl; }

    public void start() {
        stop();
        task = Bukkit.getScheduler().runTaskTimer(pl, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                LandManager.Land l = pl.land.at(p.getLocation());
                if (l != null && !l.owner().equals(p.getUniqueId())) {
                    p.sendActionBar(Txt.c("&f" + pl.names.display(l.owner(), l.ownerName()) + "님의 땅"));
                    showing.add(p.getUniqueId());
                } else if (showing.remove(p.getUniqueId())) {
                    p.sendActionBar(Component.empty());
                }
            }
            showing.removeIf(u -> Bukkit.getPlayer(u) == null);
        }, 10L, 10L);
    }

    public void stop() { if (task != null) { task.cancel(); task = null; } showing.clear(); }
}
