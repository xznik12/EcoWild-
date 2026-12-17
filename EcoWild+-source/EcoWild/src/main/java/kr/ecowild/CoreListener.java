package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.util.UUID;

public final class CoreListener implements Listener {
    private final EcoWild pl;

    public CoreListener(EcoWild pl) { this.pl = pl; }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        pl.econ.ensure(e.getPlayer());
        Bukkit.getScheduler().runTaskLater(pl, () -> { if (e.getPlayer().isOnline()) pl.mail.deliver(e.getPlayer()); }, 40L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { pl.land.stopBorder(e.getPlayer().getUniqueId()); }

    /** 지폐 우클릭 교환. 일반 종이는 PDC 가 없으므로 아무 영향 없음. */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onNote(PlayerInteractEvent e) {
        Action a = e.getAction();
        if (a != Action.RIGHT_CLICK_AIR && a != Action.RIGHT_CLICK_BLOCK) return;
        EquipmentSlot hand = e.getHand();
        if (hand == null) return;
        UUID id = pl.notes.idOf(e.getItem());
        if (id == null) return;
        e.setCancelled(true);
        pl.notes.redeem(e.getPlayer(), hand, id);
    }
}
