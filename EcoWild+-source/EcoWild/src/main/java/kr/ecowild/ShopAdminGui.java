package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

/** /상점관리 메인 화면 */
public final class ShopAdminGui extends Gui {
    public ShopAdminGui(EcoWild pl, Player viewer) { super(pl, viewer, title(pl, "shopadmin", "&8[ &c상점 관리 &8]")); }

    @Override
    protected void render() {
        fillBackground();
        inv.setItem(10, Txt.icon(Material.EMERALD, "&a물품 추가", "&7아이템을 직접 넣어 상점에 등록"));
        inv.setItem(12, Txt.icon(Material.ANVIL, "&6물품 수정", "&7상점에서 물품을 클릭해 가격 수정"));
        inv.setItem(14, Txt.icon(Material.TNT, "&c물품 삭제", "&7상점에서 물품을 클릭해 삭제(확인창)"));
        inv.setItem(16, Txt.icon(Material.BOOKSHELF, "&e카테고리 / 페이지 관리", "&7추가 · 이름 변경 · 삭제 · 페이지"));
        inv.setItem(28, Txt.icon(Material.GOLD_INGOT, "&6구매 가격 수정", "&7물품 클릭 → 구매 가격 입력"));
        inv.setItem(30, Txt.icon(Material.IRON_INGOT, "&6판매 가격 수정", "&7물품 클릭 → 판매 가격 입력"));
        inv.setItem(32, Txt.icon(Material.WRITABLE_BOOK, "&b변경 사항 저장", "&7shop.yml 에 저장 (변경 시 자동 저장됨)"));
        inv.setItem(34, Txt.icon(Material.REPEATER, "&d shop.yml 다시 불러오기", "&7파일을 직접 수정했을 때 사용"));
        inv.setItem(22, Txt.icon(Material.CHEST, "&f등록된 물품 확인", "&7일반 거래 모드로 상점 열기"));
        inv.setItem(45, Txt.icon(Material.BARRIER, "&c닫기"));
        inv.setItem(49, Txt.icon(Material.PAPER, "&f상점 현황", "&7카테고리 " + pl.shop.categories().size() + "개"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (!Perm.shop(viewer)) { Txt.err(viewer, "권한이 없습니다."); viewer.closeInventory(); return; }
        switch (slot) {
            case 10 -> new AddItemGui(pl, viewer, () -> new ShopAdminGui(pl, viewer).open()).open();
            case 12, 28, 30 -> new ShopGui(pl, viewer, null, 0, ShopGui.Mode.EDIT).open();
            case 14 -> new ShopGui(pl, viewer, null, 0, ShopGui.Mode.DELETE).open();
            case 16 -> new CategoryGui(pl, viewer, null).open();
            case 22 -> new ShopGui(pl, viewer, null, 0, ShopGui.Mode.TRADE).open();
            case 32 -> { pl.shop.save(); Txt.ok(viewer, "shop.yml 에 저장했습니다."); }
            case 34 -> { pl.shop.load(); Txt.ok(viewer, "shop.yml 을 다시 불러왔습니다."); render(); }
            case 45 -> viewer.closeInventory();
            default -> { }
        }
    }
}
