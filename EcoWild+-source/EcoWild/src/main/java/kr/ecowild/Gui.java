package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;

/**
 * 모든 GUI 공통 기반.
 * - 일반 GUI: 모든 클릭 취소, onClick 만 처리
 * - 입력형 GUI(hasInput): inputSlots() 에서만 아이템 이동 허용. 닫으면 남은 아이템은 전부 반환되고,
 *   내용은 변경될 때마다 DB(escrow)에 사본이 남아 비정상 종료에도 유실되지 않는다.
 */
public abstract class Gui implements InventoryHolder {
    protected final EcoWild pl;
    protected final Player viewer;
    protected final Inventory inv;
    private boolean closed;

    protected Gui(EcoWild pl, Player viewer, String title) {
        this.pl = pl;
        this.viewer = viewer;
        this.inv = Bukkit.createInventory(this, 54, Txt.c(title));
    }

    protected static String title(EcoWild pl, String key, String def) { return pl.getConfig().getString("gui.titles." + key, def); }

    @Override public Inventory getInventory() { return inv; }

    public void open() { closed = false; render(); viewer.openInventory(inv); }

    protected abstract void render();
    public abstract void onClick(int slot, ClickType type);

    // ----- 입력형 GUI 지원 -----
    public boolean hasInput() { return false; }
    protected int[] inputSlots() { return new int[0]; }
    public boolean isInput(int slot) { for (int s : inputSlots()) if (s == slot) return true; return false; }
    /** 입력 슬롯 내용이 바뀐 뒤(1틱 후) 호출 */
    public void afterChange() { persist(); render(); }

    protected List<ItemStack> collect() {
        List<ItemStack> l = new ArrayList<>();
        for (int s : inputSlots()) { ItemStack it = inv.getItem(s); if (it != null && !it.getType().isAir()) l.add(it.clone()); }
        return l;
    }

    protected void persist() {
        List<ItemStack> l = collect();
        if (l.isEmpty()) Escrow.clear(pl, viewer.getUniqueId());
        else Escrow.save(pl, viewer.getUniqueId(), getClass().getSimpleName(), l);
    }

    /** 플레이어 인벤토리 → 입력 슬롯으로 Shift-클릭 이동 (수동 처리) */
    public void depositFrom(Inventory from, int slot) {
        ItemStack src = from.getItem(slot);
        if (src == null || src.getType().isAir()) return;
        ItemStack rem = src.clone();
        for (int i : inputSlots()) {
            ItemStack t = inv.getItem(i);
            if (rem.getAmount() <= 0) break;
            if (t != null && !t.getType().isAir() && t.isSimilar(rem) && t.getAmount() < t.getMaxStackSize()) {
                int mv = Math.min(rem.getAmount(), t.getMaxStackSize() - t.getAmount());
                ItemStack n = t.clone(); n.setAmount(t.getAmount() + mv); inv.setItem(i, n);
                rem.setAmount(rem.getAmount() - mv);
            }
        }
        for (int i : inputSlots()) {
            if (rem.getAmount() <= 0) break;
            ItemStack t = inv.getItem(i);
            if (t == null || t.getType().isAir()) { inv.setItem(i, rem.clone()); rem.setAmount(0); }
        }
        from.setItem(slot, rem.getAmount() > 0 ? rem : null);
    }

    public void onClose() {
        if (closed) return;
        closed = true;
        if (!hasInput()) return;
        try {
            List<ItemStack> items = collect();
            for (int s : inputSlots()) inv.setItem(s, null);
            if (!items.isEmpty()) returnItems(pl, viewer, items);
        } finally {
            Escrow.clear(pl, viewer.getUniqueId());
        }
    }

    /** 인벤토리에 공간이 있으면 지급, 없으면 보관함(DB)에 저장 — 아이템이 사라지지 않는다 */
    public static void returnItems(EcoWild pl, Player p, List<ItemStack> items) {
        boolean mailed = false;
        for (ItemStack it : items) {
            if (Inv.canFit(p.getInventory(), it, it.getAmount())) { Inv.give(p, it, it.getAmount()); continue; }
            try {
                byte[] data = it.serializeAsBytes();
                pl.db.tx(c -> { Mail.add(c, p.getUniqueId(), data, "GUI_RETURN"); return null; });
                mailed = true;
            } catch (Exception e) {
                pl.getLogger().log(Level.SEVERE, "아이템 반환 실패, 바닥에 드롭합니다", e);
                p.getWorld().dropItem(p.getLocation(), it);
            }
        }
        if (mailed) Txt.info(p, "인벤토리가 가득 차 일부 아이템이 보관함에 저장되었습니다. 공간을 비우고 /수령 을 입력하세요.");
    }

    protected boolean isInputSlotSafeBackground(int i) { return !isInput(i); }

    protected void fillBackground() {
        Material m = Material.matchMaterial(pl.getConfig().getString("gui.filler-material", "GRAY_STAINED_GLASS_PANE"));
        boolean glass = m != null && !m.isAir();
        ItemStack g = glass ? Txt.icon(m, " ") : null;
        for (int i = 0; i < inv.getSize(); i++) {
            if (isInput(i)) continue;   // 입력 슬롯의 아이템은 절대 지우지 않는다
            inv.setItem(i, g);
        }
    }

    protected void back(Runnable r) { if (r != null) r.run(); else viewer.closeInventory(); }
}
