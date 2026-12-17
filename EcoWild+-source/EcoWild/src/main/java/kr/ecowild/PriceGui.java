package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

/** 관리자 가격 수정 화면: 구매/판매 가격을 개별 수정, 저장 시 즉시 상점/모두판매에 반영 */
public final class PriceGui extends Gui {
    private static final int BUY = 18, SELL = 27;
    private final ShopManager.Category cat;
    private final ShopManager.Product p;
    private final Runnable back;
    private final PriceEditor ed;

    public PriceGui(EcoWild pl, Player viewer, ShopManager.Category cat, ShopManager.Product p, Runnable back) {
        super(pl, viewer, title(pl, "price", "&8[ &6가격 수정 &8]"));
        this.cat = cat; this.p = p; this.back = back;
        this.ed = new PriceEditor(p.buy, p.sell, pl.shop.maxPrice(), true);
    }

    private boolean deny() {
        if (Perm.shop(viewer)) return false;
        Txt.err(viewer, "권한이 없습니다.");
        viewer.closeInventory();
        return true;
    }

    @Override
    protected void render() {
        fillBackground();
        inv.setItem(4, p.stack());
        inv.setItem(13, Txt.icon(Material.NAME_TAG, "&f아이템: " + p.label(), "&7카테고리: &f" + cat.name,
            "&7저장된 가격: 구매 " + (p.buy < 0 ? "불가" : Txt.money(p.buy)) + " / 판매 " + (p.sell < 0 ? "불가" : Txt.money(p.sell))));
        ed.render(inv, BUY, SELL);
        inv.setItem(45, Txt.icon(Material.ARROW, "&e뒤로가기", "&7저장하지 않고 상점으로"));
        inv.setItem(48, Txt.icon(Material.LIME_CONCRETE, "&a저장", "&7구매 " + (ed.buy < 0 ? "불가" : Txt.money(ed.buy)) + " / 판매 " + (ed.sell < 0 ? "불가" : Txt.money(ed.sell))));
        inv.setItem(50, Txt.icon(Material.RED_CONCRETE, "&c취소", "&7변경한 값을 되돌립니다"));
        inv.setItem(53, Txt.icon(Material.TNT, "&c물품 삭제", "&7확인 화면이 열립니다"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (deny()) return;
        int r = ed.click(slot, type, BUY, SELL);
        if (r == 1) { render(); return; }
        if (r == 2 || r == 3) {
            boolean isBuy = r == 2;
            pl.prompts.ask(viewer, (isBuy ? "구매" : "판매") + " 가격을 입력하세요. (0 이상 정수, -1 = 불가)", s -> {
                if (s != null) {
                    Long v = Parse.price(s, pl.shop.maxPrice(), true);
                    if (v == null) Txt.err(viewer, "올바른 숫자가 아닙니다. (0~" + Txt.num(pl.shop.maxPrice()) + " 또는 -1)");
                    else ed.set(isBuy, v);
                }
                if (viewer.isOnline() && Perm.shop(viewer)) open();
            });
            return;
        }
        switch (slot) {
            case 48 -> {
                String err = pl.shop.setPrices(p, ed.buy, ed.sell);
                if (err != null) { Txt.err(viewer, err); return; }
                Txt.ok(viewer, p.label() + " 가격 저장: 구매 " + (p.buy < 0 ? "불가" : Txt.money(p.buy)) + " / 판매 " + (p.sell < 0 ? "불가" : Txt.money(p.sell)));
                back.run();
            }
            case 50 -> { ed.buy = p.buy; ed.sell = p.sell; Txt.info(viewer, "변경을 취소했습니다."); render(); }
            case 45 -> back.run();
            case 53 -> new ConfirmGui(pl, viewer, "&8[ &c물품 삭제 확인 &8]", Txt.icon(p.mat, "&f" + p.label(), "&c정말 상점에서 삭제할까요?"), "삭제",
                () -> {
                    if (deny()) return;
                    String err = pl.shop.removeProduct(cat, p);
                    if (err != null) Txt.err(viewer, err); else Txt.ok(viewer, p.label() + " 을(를) 삭제했습니다.");
                    back.run();
                }, () -> this.open()).open();
            default -> { }
        }
    }
}
