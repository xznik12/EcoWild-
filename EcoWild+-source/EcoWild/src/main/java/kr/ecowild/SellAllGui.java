package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.sql.PreparedStatement;
import java.util.*;
import java.util.logging.Level;

/**
 * /모두판매: 0~44번 슬롯에 아이템을 넣으면 /상점 과 동일한 Product 가격으로 실시간 계산한다.
 * 판매 확정 시 [돈 지급 + 판매기록 + GUI에 남을 아이템의 에스크로 갱신]이 한 번의 DB 트랜잭션으로 커밋되고,
 * 커밋 이후에만 GUI에서 판매분을 제거한다. 판매 불가/한도 초과 아이템은 그대로 남아 닫을 때 반환된다.
 */
public final class SellAllGui extends Gui {
    private static final int N = 45;

    public SellAllGui(EcoWild pl, Player viewer) { super(pl, viewer, title(pl, "sellall", "&8[ &6모두 판매 &8]")); }

    @Override public boolean hasInput() { return true; }
    @Override protected int[] inputSlots() { int[] a = new int[N]; for (int i = 0; i < N; i++) a[i] = i; return a; }
    @Override public boolean isInput(int slot) { return slot >= 0 && slot < N; }

    private static final class Plan {
        long total; final int[] take = new int[N]; final Map<String, Long> delta = new HashMap<>();
        int unsellable, limited; final Map<String, long[]> lines = new LinkedHashMap<>();
    }

    private Plan plan() {
        Plan pl_ = new Plan();
        Map<String, Long> sold = pl.shop.soldToday(viewer.getUniqueId());
        Map<String, Long> remaining = new HashMap<>();
        for (int i = 0; i < N; i++) {
            ItemStack it = inv.getItem(i);
            if (it == null || it.getType().isAir()) continue;
            ShopManager.Product p = pl.shop.matchSell(it);
            if (p == null) { pl_.unsellable += it.getAmount(); continue; }
            long rem = remaining.computeIfAbsent(p.key, k -> pl.shop.remainingToday(p, sold));
            int q = (int) Math.min(it.getAmount(), rem);
            if (q < it.getAmount()) pl_.limited += it.getAmount() - q;
            if (q <= 0) continue;
            remaining.put(p.key, rem - q);
            pl_.take[i] = q;
            pl_.total += (long) q * p.sell;
            pl_.delta.merge(p.key, (long) q, Long::sum);
            long[] ln = pl_.lines.computeIfAbsent(p.label() + " (" + Txt.money(p.sell) + ")", k -> new long[2]);
            ln[0] += q; ln[1] += (long) q * p.sell;
        }
        return pl_;
    }

    @Override
    protected void render() {
        fillBackground();
        Plan pn = plan();
        List<String> lore = new ArrayList<>();
        lore.add("&7예상 판매 금액: &6" + Txt.money(pn.total));
        int shown = 0;
        for (Map.Entry<String, long[]> e : pn.lines.entrySet()) {
            if (shown++ >= 8) { lore.add("&7... 외 " + (pn.lines.size() - 8) + "종"); break; }
            lore.add("&f" + e.getKey() + " x" + e.getValue()[0] + " &7= &e" + Txt.money(e.getValue()[1]));
        }
        if (pn.unsellable > 0) lore.add("&c판매 불가 " + pn.unsellable + "개 (그대로 남음)");
        if (pn.limited > 0) lore.add("&c일일 한도 초과 " + pn.limited + "개 (그대로 남음)");
        inv.setItem(49, Txt.icon(Material.GOLD_INGOT, "&6총 판매 예상 금액: &f" + Txt.money(pn.total), lore.toArray(new String[0])));
        inv.setItem(45, Txt.icon(Material.RED_CONCRETE, "&c취소", "&7모든 아이템을 돌려받고 닫습니다"));
        inv.setItem(53, Txt.icon(Material.LIME_CONCRETE, "&a모두 판매", "&7/상점 판매가 기준: " + Txt.money(pn.total)));
        inv.setItem(46, Txt.icon(Material.PAPER, "&f사용법", "&7판매할 아이템을 위 칸에 넣으세요", "&7(Shift+클릭으로도 이동 가능)"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (slot == 45) { viewer.closeInventory(); return; }   // 닫으면 onClose 가 전부 반환
        if (slot != 53) return;

        Plan pn = plan();
        if (pn.total <= 0) { Txt.err(viewer, "판매할 수 있는 아이템이 없습니다."); return; }

        // 판매 후 GUI 에 남을 내용을 미리 계산
        List<ItemStack> remain = new ArrayList<>();
        ItemStack[] after = new ItemStack[N];
        for (int i = 0; i < N; i++) {
            ItemStack it = inv.getItem(i);
            if (it == null || it.getType().isAir()) continue;
            int left = it.getAmount() - pn.take[i];
            if (left > 0) { ItemStack c = it.clone(); c.setAmount(left); after[i] = c; remain.add(c); }
        }
        try {
            pl.db.tx(c -> {
                if (!Econ.add(c, viewer.getUniqueId(), pn.total)) throw new Db.Abort("MAX");
                for (Map.Entry<String, Long> e : pn.delta.entrySet()) {
                    try (PreparedStatement ps = c.prepareStatement("INSERT INTO shop_sold(uuid,material,day,qty) VALUES(?,?,?,?) ON CONFLICT(uuid,material,day) DO UPDATE SET qty=qty+excluded.qty")) {
                        ps.setString(1, viewer.getUniqueId().toString()); ps.setString(2, e.getKey()); ps.setLong(3, Txt.today()); ps.setLong(4, e.getValue());
                        ps.executeUpdate();
                    }
                }
                Econ.log(c, "SELLALL", null, viewer.getUniqueId(), pn.total, pn.delta.toString());
                Escrow.write(c, viewer.getUniqueId(), "SellAllGui", remain);
                return null;
            });
        } catch (Db.Abort a) {
            Txt.err(viewer, "보유 가능한 최대 금액을 초과하여 판매할 수 없습니다."); return;
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "모두 판매 실패 (롤백됨)", e); Txt.err(viewer, "오류가 발생했습니다. 아이템과 잔액은 변경되지 않았습니다."); return;
        }
        for (int i = 0; i < N; i++) inv.setItem(i, after[i]);   // 커밋 이후에만 아이템 제거
        int cnt = 0; for (int t : pn.take) cnt += t;
        Txt.ok(viewer, "아이템 " + cnt + "개를 판매하여 " + Txt.money(pn.total) + "을 받았습니다. 현재 잔액: " + Txt.money(pl.econ.balance(viewer.getUniqueId())));
        render();
    }
}
