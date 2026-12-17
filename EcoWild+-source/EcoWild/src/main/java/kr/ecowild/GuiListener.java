package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class GuiListener implements Listener {
    private final EcoWild pl;
    private final Map<UUID, Long> last = new HashMap<>();

    public GuiListener(EcoWild pl) { this.pl = pl; }

    private boolean throttled(Player p) {
        long now = System.currentTimeMillis();
        long cd = pl.getConfig().getLong("gui.click-cooldown-ms", 250);
        Long prev = last.get(p.getUniqueId());
        if (prev != null && now - prev < cd) return true;
        last.put(p.getUniqueId(), now);
        return false;
    }

    private void later(Gui g, Player p) {
        Bukkit.getScheduler().runTask(pl, () -> {
            if (p.isOnline() && p.getOpenInventory().getTopInventory().getHolder(false) == g) {
                try { g.afterChange(); } catch (Exception ex) { pl.getLogger().warning("GUI 갱신 오류: " + ex); }
            }
        });
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onClick(InventoryClickEvent e) {
        Inventory top = e.getView().getTopInventory();
        InventoryHolder h = top.getHolder(false);
        if (!(h instanceof Gui g)) return;
        if (!(e.getWhoClicked() instanceof Player p)) { e.setCancelled(true); return; }
        ClickType ct = e.getClick();
        int raw = e.getRawSlot();
        boolean inTop = raw >= 0 && raw < top.getSize();

        if (g.hasInput()) {
            if (ct == ClickType.DOUBLE_CLICK) { e.setCancelled(true); return; }
            if (inTop) {
                if (g.isInput(raw)) { later(g, p); return; }        // 입력 슬롯: 기본 동작 허용
                e.setCancelled(true);
                if (!throttled(p)) g.onClick(e.getSlot(), ct);
                return;
            }
            if (ct.isShiftClick() && e.getClickedInventory() != null) {   // 내 인벤토리 Shift-클릭: 입력 슬롯으로만 수동 이동
                e.setCancelled(true);
                g.depositFrom(e.getClickedInventory(), e.getSlot());
                later(g, p);
            }
            return;   // 그 외 내 인벤토리 내부 조작은 허용
        }

        e.setCancelled(true);   // 일반 GUI: 아이템 이동 전면 차단 (Shift/숫자키/더블클릭 포함)
        if (e.getClickedInventory() != top) return;
        if (throttled(p)) return;
        try { g.onClick(e.getSlot(), ct); }
        catch (Exception ex) { pl.getLogger().log(java.util.logging.Level.SEVERE, "GUI 클릭 처리 오류", ex); Txt.err(p, "오류가 발생했습니다."); }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDrag(InventoryDragEvent e) {
        Inventory top = e.getView().getTopInventory();
        if (!(top.getHolder(false) instanceof Gui g)) return;
        if (!g.hasInput()) { e.setCancelled(true); return; }
        for (int r : e.getRawSlots()) if (r < top.getSize() && !g.isInput(r)) { e.setCancelled(true); return; }
        if (e.getWhoClicked() instanceof Player p) later(g, p);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder(false) instanceof Gui g) {
            try { g.onClose(); } catch (Exception ex) { pl.getLogger().log(java.util.logging.Level.SEVERE, "GUI 종료 처리 오류", ex); }
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { last.remove(e.getPlayer().getUniqueId()); }
}
