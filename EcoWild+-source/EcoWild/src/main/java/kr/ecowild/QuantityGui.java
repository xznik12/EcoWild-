package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

/** 구매/판매 수량 선택 화면 (총액 실시간 계산) */
public final class QuantityGui extends Gui {
    private final ShopManager.Product p;
    private final boolean buy;
    private final Runnable back;
    private int qty = 1;
    private static final int[] DELTAS = {-64, -10, -1, 0, 1, 10, 64};

    public QuantityGui(EcoWild pl, Player viewer, ShopManager.Product p, boolean buy, Runnable back) {
        super(pl, viewer, title(pl, buy ? "buy" : "sell", buy ? "&8[ &a구매 &8]" : "&8[ &c판매 &8]"));
        this.p = p; this.buy = buy; this.back = back;
    }

    private int maxQty() {
        if (buy) {
            long bal = Math.max(0, pl.econ.balance(viewer.getUniqueId()));
            long byMoney = p.buy <= 0 ? 2304 : bal / p.buy;
            return (int) Math.max(1, Math.min(2304, byMoney));
        }
        int have = Inv.countSimilar(viewer.getInventory(), p.stack());
        long rem = pl.shop.remainingToday(p, pl.shop.soldToday(viewer.getUniqueId()));
        return (int) Math.max(1, Math.min(have, Math.min(rem, 2304)));
    }

    @Override
    protected void render() {
        fillBackground();
        int max = maxQty();
        if (qty > max) qty = max;
        if (qty < 1) qty = 1;
        long unit = buy ? p.buy : p.sell;
        ItemStack show = p.stack();
        show.setAmount(Math.min(qty, show.getMaxStackSize()));
        inv.setItem(13, show);
        inv.setItem(22, Txt.icon(Material.PAPER, "&f" + p.label(),
            "&7개당 가격: &e" + Txt.money(unit), "&7선택 수량: &f" + qty + "개", "&7총 " + (buy ? "구매" : "판매") + " 금액: &6" + Txt.money(unit * qty),
            buy ? "&7내 잔액: &f" + Txt.money(Math.max(0, pl.econ.balance(viewer.getUniqueId())))
                : "&7보유: &f" + Inv.countSimilar(viewer.getInventory(), p.stack()) + "개"));
        for (int i = 0; i < DELTAS.length; i++) {
            int d = DELTAS[i];
            inv.setItem(28 + i, d == 0 ? Txt.icon(Material.NETHER_STAR, "&e최대 (" + max + "개)")
                : Txt.icon(d < 0 ? Material.RED_CONCRETE : Material.LIME_CONCRETE, (d < 0 ? "&c" : "&a") + (d > 0 ? "+" : "") + d));
        }
        inv.setItem(48, Txt.icon(Material.LIME_CONCRETE, buy ? "&a구매하기" : "&a판매하기", "&7" + qty + "개 / " + Txt.money(unit * qty)));
        inv.setItem(50, Txt.icon(Material.RED_CONCRETE, "&c취소"));
        inv.setItem(45, Txt.icon(Material.ARROW, "&e뒤로가기"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (slot >= 28 && slot <= 34) {
            int d = DELTAS[slot - 28];
            qty = d == 0 ? maxQty() : Math.max(1, Math.min(maxQty(), qty + d));
            render(); return;
        }
        if (slot == 45 || slot == 50) { back.run(); return; }
        if (slot == 48) {
            if (buy) pl.shop.buy(viewer, p, qty); else pl.shop.sell(viewer, p, qty);
            back.run();
        }
    }
}
