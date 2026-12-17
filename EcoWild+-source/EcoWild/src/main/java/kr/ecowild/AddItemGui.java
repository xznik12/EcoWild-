package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.List;

/**
 * 상점 물품 등록. 4번 슬롯에 등록할 아이템을 넣고 가격/카테고리를 정한 뒤 등록한다.
 * 이름/설명/인챈트/내구도/커스텀 데이터는 전부 보존된다. 아이템은 소모되지 않으며 GUI를 닫으면 반환된다.
 */
public final class AddItemGui extends Gui {
    private static final int INPUT = 4, BUY = 18, SELL = 27;
    private final PriceEditor ed;
    private final List<ShopManager.Category> cats = new ArrayList<>();
    private int ci;
    private final Runnable back;

    public AddItemGui(EcoWild pl, Player viewer, Runnable back) {
        super(pl, viewer, title(pl, "additem", "&8[ &6물품 등록 &8]"));
        this.ed = new PriceEditor(0, 0, pl.shop.maxPrice(), false);
        this.back = back;
        this.cats.addAll(pl.shop.categories());
    }

    @Override public boolean hasInput() { return true; }
    @Override protected int[] inputSlots() { return new int[]{INPUT}; }

    private boolean deny() {
        if (Perm.shop(viewer)) return false;
        Txt.err(viewer, "권한이 없습니다.");
        viewer.closeInventory();
        return true;
    }

    @Override
    protected void render() {
        fillBackground();
        ItemStack in = inv.getItem(INPUT);
        if (in == null) inv.setItem(3, Txt.icon(Material.HOPPER, "&e↓ 등록할 아이템을 넣으세요 ↓", "&7이름/설명/인챈트/내구도가 그대로 저장됩니다"));
        ed.render(inv, BUY, SELL);
        if (cats.isEmpty()) inv.setItem(40, Txt.icon(Material.BARRIER, "&c카테고리가 없습니다", "&7먼저 카테고리를 추가하세요"));
        else {
            ShopManager.Category c = cats.get(ci % cats.size());
            inv.setItem(40, Txt.icon(c.icon, "&e카테고리: &f" + c.name, "&7클릭하여 다음 카테고리로 변경"));
        }
        inv.setItem(45, Txt.icon(Material.ARROW, "&e뒤로가기", "&7넣은 아이템은 인벤토리로 돌아옵니다"));
        inv.setItem(49, Txt.icon(Material.PAPER, "&f등록 정보", "&7구매 " + (ed.buy < 0 ? "불가" : Txt.money(ed.buy)), "&7판매 " + (ed.sell < 0 ? "불가" : Txt.money(ed.sell))));
        inv.setItem(53, Txt.icon(Material.LIME_CONCRETE, "&a등록", "&7상점에 즉시 추가됩니다"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (deny()) return;
        int r = ed.click(slot, type, BUY, SELL);
        if (r != 0) { render(); return; }
        if (slot == 40 && !cats.isEmpty()) { ci = (ci + 1) % cats.size(); render(); return; }
        if (slot == 45) { back(back); return; }
        if (slot == 53) {
            ItemStack it = inv.getItem(INPUT);
            if (it == null || it.getType().isAir()) { Txt.err(viewer, "등록할 아이템을 넣어주세요."); return; }
            if (cats.isEmpty()) { Txt.err(viewer, "카테고리가 없습니다."); return; }
            if (ed.buy <= 0 && ed.sell <= 0) { Txt.err(viewer, "구매가 또는 판매가를 설정해 주세요."); return; }
            ShopManager.Category c = cats.get(ci % cats.size());
            String err = pl.shop.addCustom(c.id, it, ed.buy, ed.sell);
            if (err != null) { Txt.err(viewer, err); return; }
            inv.setItem(INPUT, null);
            returnItems(pl, viewer, List.of(it));   // 등록 후 원본 아이템은 관리자에게 돌려준다
            persist();
            Txt.ok(viewer, "[" + c.name + "] 에 물품을 등록했습니다. (상점에 즉시 반영)");
            render();
        }
    }
}
