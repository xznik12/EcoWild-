package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

/** 카테고리 관리(1단계: 목록/추가, 2단계: 이름·아이콘 변경/삭제/페이지 관리) */
public final class CategoryGui extends Gui {
    private ShopManager.Category cat;

    public CategoryGui(EcoWild pl, Player viewer, ShopManager.Category cat) {
        super(pl, viewer, title(pl, "category", "&8[ &6카테고리 관리 &8]"));
        this.cat = cat;
    }

    @Override
    protected void render() {
        fillBackground();
        if (cat == null) {
            int i = 0;
            for (ShopManager.Category c : pl.shop.categories()) {
                int slot = 10 + (i / 7) * 9 + (i % 7);
                if (slot > 43) break;
                inv.setItem(slot, Txt.icon(c.icon, "&e" + c.name, "&7ID: " + c.id, "&7물품 " + c.items.size() + "종 / " + c.pages + "페이지", "&7클릭하여 관리"));
                i++;
            }
            inv.setItem(47, Txt.icon(Material.EMERALD, "&a새 카테고리 추가", "&7손에 든 아이템이 아이콘이 됩니다", "&7채팅: ID 이름 (예: ore 광석)"));
        } else {
            for (int pg = 1; pg <= Math.min(cat.pages, 45); pg++) {
                int cnt = 0; for (ShopManager.Product p : cat.items) if (p.page == pg) cnt++;
                inv.setItem(pg - 1, Txt.icon(Material.PAPER, "&f페이지 " + pg, "&7물품 " + cnt + "개", "&c클릭: 이 페이지 삭제(확인창)"));
            }
            inv.setItem(47, Txt.icon(Material.EMERALD, "&a페이지 추가", "&7현재 " + cat.pages + "페이지"));
            inv.setItem(49, Txt.icon(cat.icon, "&e" + cat.name, "&7ID: " + cat.id));
            inv.setItem(50, Txt.icon(Material.NAME_TAG, "&6이름 / 아이콘 변경", "&7채팅으로 새 이름 입력", "&7손에 든 아이템이 새 아이콘"));
            inv.setItem(51, Txt.icon(Material.TNT, "&c카테고리 삭제", "&7안의 물품도 함께 삭제됩니다(확인창)"));
        }
        inv.setItem(45, Txt.icon(Material.ARROW, "&e뒤로가기"));
    }

    private boolean deny() {
        if (Perm.shop(viewer)) return false;
        Txt.err(viewer, "권한이 없습니다."); viewer.closeInventory(); return true;
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (deny()) return;
        if (slot == 45) { if (cat == null) new ShopAdminGui(pl, viewer).open(); else new CategoryGui(pl, viewer, null).open(); return; }
        if (cat == null) {
            if (slot == 47) {
                Material icon = viewer.getInventory().getItemInMainHand().getType();
                Material use = icon.isAir() ? Material.CHEST : icon;
                pl.prompts.ask(viewer, "새 카테고리를 '영문ID 표시이름' 형식으로 입력하세요. 예: ore 광석", s -> {
                    if (s != null) {
                        String[] t = s.split("\\s+", 2);
                        if (t.length < 2) Txt.err(viewer, "형식: 영문ID 표시이름");
                        else { String r = Perm.shop(viewer) ? pl.shop.addCategory(t[0], t[1], use) : "권한이 없습니다."; if (r != null) Txt.err(viewer, r); else Txt.ok(viewer, "카테고리를 추가했습니다."); }
                    }
                    if (viewer.isOnline()) new CategoryGui(pl, viewer, null).open();
                });
                return;
            }
            int i = 0;
            for (ShopManager.Category c : pl.shop.categories()) {
                int s = 10 + (i / 7) * 9 + (i % 7);
                if (s == slot) { cat = c; render(); return; }
                i++;
            }
            return;
        }
        final ShopManager.Category c = cat;
        if (slot >= 0 && slot < 45 && slot < c.pages) {
            final int page = slot + 1;
            new ConfirmGui(pl, viewer, "&8[ &c페이지 삭제 확인 &8]", Txt.icon(Material.PAPER, "&f" + c.name + " - 페이지 " + page, "&c이 페이지의 모든 물품이 삭제됩니다"), "삭제",
                () -> { if (deny()) return; String r = pl.shop.deletePage(c.id, page); if (r != null) Txt.err(viewer, r); else Txt.ok(viewer, "페이지를 삭제했습니다."); new CategoryGui(pl, viewer, pl.shop.category(c.id)).open(); },
                () -> new CategoryGui(pl, viewer, c).open()).open();
            return;
        }
        switch (slot) {
            case 47 -> { String r = pl.shop.addPage(c.id); if (r != null) Txt.err(viewer, r); render(); }
            case 50 -> {
                Material icon = viewer.getInventory().getItemInMainHand().getType();
                pl.prompts.ask(viewer, "새 표시 이름을 입력하세요. (아이콘은 손에 든 아이템)", s -> {
                    if (s != null && Perm.shop(viewer)) { String r = pl.shop.renameCategory(c.id, s, icon.isAir() ? null : icon); if (r != null) Txt.err(viewer, r); else Txt.ok(viewer, "변경했습니다."); }
                    if (viewer.isOnline()) new CategoryGui(pl, viewer, pl.shop.category(c.id)).open();
                });
            }
            case 51 -> new ConfirmGui(pl, viewer, "&8[ &c카테고리 삭제 확인 &8]", Txt.icon(c.icon, "&f" + c.name, "&c물품 " + c.items.size() + "종이 함께 삭제됩니다"), "삭제",
                () -> { if (deny()) return; String r = pl.shop.removeCategory(c.id); if (r != null) Txt.err(viewer, r); else Txt.ok(viewer, "카테고리를 삭제했습니다."); new CategoryGui(pl, viewer, null).open(); },
                () -> new CategoryGui(pl, viewer, c).open()).open();
            default -> { }
        }
    }
}
