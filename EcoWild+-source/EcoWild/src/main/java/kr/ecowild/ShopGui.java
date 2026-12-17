package kr.ecowild;

import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ShopGui extends Gui {
    public enum Mode { TRADE, EDIT, DELETE }

    private ShopManager.Category cat;
    private int page;
    private Mode mode;
    private final Map<Integer, ShopManager.Category> menuSlots = new HashMap<>();
    private final Map<Integer, ShopManager.Product> itemSlots = new HashMap<>();

    public ShopGui(EcoWild pl, Player viewer) { this(pl, viewer, null, 0, Perm.shop(viewer) ? Mode.EDIT : Mode.TRADE); }

    public ShopGui(EcoWild pl, Player viewer, ShopManager.Category cat, int page, Mode mode) {
        super(pl, viewer, title(pl, "shop", "&8[ &6상점 &8]"));
        this.cat = cat; this.page = page;
        this.mode = (mode != Mode.TRADE && !Perm.shop(viewer)) ? Mode.TRADE : mode;
    }

    private ShopGui self() { return new ShopGui(pl, viewer, cat, page, mode); }

    @Override
    protected void render() {
        fillBackground();
        menuSlots.clear(); itemSlots.clear();
        inv.setItem(49, Txt.icon(Material.GOLD_INGOT, "&6내 잔액", "&f" + Txt.money(Math.max(0, pl.econ.balance(viewer.getUniqueId())))));
        if (Perm.shop(viewer)) {
            inv.setItem(47, mode == Mode.TRADE
                ? Txt.icon(Material.EMERALD, "&a[관리자] 거래 모드", "&7클릭: 관리 모드(가격 수정)로 전환")
                : Txt.icon(mode == Mode.DELETE ? Material.TNT : Material.ANVIL, mode == Mode.DELETE ? "&c[관리자] 삭제 모드" : "&6[관리자] 관리 모드",
                    "&7물품을 클릭하면 " + (mode == Mode.DELETE ? "삭제 확인창이" : "가격 수정창이") + " 열립니다", "&7클릭: 일반 거래 모드로 전환"));
        }
        if (cat == null) renderMenu(); else renderCategory();
    }

    private void renderMenu() {
        int i = 0;
        for (ShopManager.Category c : pl.shop.categories()) {
            int slot = 10 + (i / 7) * 9 + (i % 7);
            if (slot > 43) break;
            inv.setItem(slot, Txt.icon(c.icon, "&e" + c.name, "&7물품 " + c.items.size() + "종", "&7클릭하여 열기"));
            menuSlots.put(slot, c);
            i++;
        }
        inv.setItem(45, Txt.icon(Material.BARRIER, "&c닫기"));
    }

    private void renderCategory() {
        Map<String, Long> sold = pl.shop.soldToday(viewer.getUniqueId());
        for (ShopManager.Product p : cat.items) {
            if (p.page != page + 1) continue;
            ItemStack it = p.stack();
            ItemMeta im = it.getItemMeta();
            List<Component> lore = new ArrayList<>();
            if (im.hasLore() && im.lore() != null) lore.addAll(im.lore());
            lore.add(Txt.c(" "));
            lore.add(p.buy >= 0 ? Txt.c("&a구매가: &f" + Txt.money(p.buy)) : Txt.c("&8구매 불가"));
            lore.add(p.sell >= 0 ? Txt.c("&c판매가: &f" + Txt.money(p.sell)) : Txt.c("&8판매 불가"));
            if (p.sell >= 0 && p.limit >= 0) lore.add(Txt.c("&7오늘 판매량: &f" + sold.getOrDefault(p.key, 0L) + " / " + p.limit + "개"));
            if (mode == Mode.TRADE) lore.add(Txt.c("&7좌클릭: 구매 창 / 우클릭: 판매 창"));
            else lore.add(Txt.c(mode == Mode.DELETE ? "&c[관리자] 클릭: 물품 삭제" : "&6[관리자] 클릭: 가격 수정"));
            im.lore(lore);
            it.setItemMeta(im);
            inv.setItem(p.slot, it);
            itemSlots.put(p.slot, p);
        }
        inv.setItem(45, page == 0 ? Txt.icon(Material.ARROW, "&c뒤로가기", "&7카테고리 선택으로")
                                  : Txt.icon(Material.ARROW, "&e이전 페이지", "&7" + page + " / " + cat.pages));
        if (page < cat.pages - 1) inv.setItem(53, Txt.icon(Material.ARROW, "&e다음 페이지", "&7" + (page + 2) + " / " + cat.pages));
        inv.setItem(48, Txt.icon(cat.icon, "&e" + cat.name, "&7페이지 " + (page + 1) + " / " + cat.pages));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (slot == 47 && Perm.shop(viewer)) { mode = mode == Mode.TRADE ? Mode.EDIT : Mode.TRADE; render(); return; }
        if (cat == null) {
            if (slot == 45) { viewer.closeInventory(); return; }
            ShopManager.Category c = menuSlots.get(slot);
            if (c != null) { cat = c; page = 0; render(); }
            return;
        }
        if (slot == 45) { if (page == 0) cat = null; else page--; render(); return; }
        if (slot == 53) { if (page < cat.pages - 1) { page++; render(); } return; }
        ShopManager.Product p = itemSlots.get(slot);
        if (p == null) return;
        final ShopManager.Category c = cat;
        Runnable backHere = () -> self().open();
        if (mode == Mode.EDIT) {
            if (!Perm.shop(viewer)) { Txt.err(viewer, "권한이 없습니다."); viewer.closeInventory(); return; }
            new PriceGui(pl, viewer, c, p, backHere).open();
        } else if (mode == Mode.DELETE) {
            if (!Perm.shop(viewer)) { Txt.err(viewer, "권한이 없습니다."); viewer.closeInventory(); return; }
            new ConfirmGui(pl, viewer, "&8[ &c물품 삭제 확인 &8]", Txt.icon(p.mat, "&f" + p.label(), "&7구매 " + p.buy + " / 판매 " + p.sell, "&c정말 상점에서 삭제할까요?"), "삭제",
                () -> {
                    if (!Perm.shop(viewer)) { Txt.err(viewer, "권한이 없습니다."); viewer.closeInventory(); return; }
                    String r = pl.shop.removeProduct(c, p);
                    if (r != null) Txt.err(viewer, r); else Txt.ok(viewer, p.label() + " 을(를) 상점에서 삭제했습니다.");
                    backHere.run();
                }, backHere).open();
        } else {
            if (type == ClickType.LEFT || type == ClickType.SHIFT_LEFT) {
                if (p.buy < 0) { Txt.err(viewer, "이 아이템은 구매할 수 없습니다."); return; }
                new QuantityGui(pl, viewer, p, true, backHere).open();
            } else if (type == ClickType.RIGHT || type == ClickType.SHIFT_RIGHT) {
                if (p.sell < 0) { Txt.err(viewer, "이 아이템은 판매할 수 없습니다."); return; }
                new QuantityGui(pl, viewer, p, false, backHere).open();
            }
        }
    }
}
