package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

import java.util.List;

/** 경매 등록: 22번 슬롯에 아이템을 넣고 가격을 정한 뒤 등록. 닫거나 취소하면 아이템이 반환된다. */
public final class AuctionSellGui extends Gui {
    private static final int INPUT = 22;
    private final PriceEditor ed;
    private static final int BASE = 36;   // 가격 편집 행(구매용 행 위치만 사용)

    private long price = 1000;

    public AuctionSellGui(EcoWild pl, Player viewer) {
        super(pl, viewer, title(pl, "auctionsell", "&8[ &6경매 등록 &8]"));
        this.ed = new PriceEditor(price, 0, pl.getConfig().getLong("auction.max-price", 1_000_000_000L), false);
    }

    @Override public boolean hasInput() { return true; }
    @Override protected int[] inputSlots() { return new int[]{INPUT}; }

    @Override
    protected void render() {
        fillBackground();
        price = Math.max(0, ed.buy);
        if (inv.getItem(INPUT) == null) inv.setItem(13, Txt.icon(Material.HOPPER, "&e↓ 판매할 아이템을 넣으세요 ↓", "&7수량 전체가 한 번에 등록됩니다"));
        // 가격 편집 행: 구매용 행 하나만 사용 (판매 행 위치는 화면 밖 슬롯 번호로 지정해 비활성화)
        ed.renderBuy(inv, 27);
        inv.setItem(28, Txt.icon(Material.GOLD_NUGGET, "&6등록 가격: &f" + Txt.money(price),
            "&7수수료: &f" + pl.getConfig().getDouble("auction.fee-percent", 5.0) + "%", "&7등록 기간: &f" + pl.getConfig().getLong("auction.duration-hours", 72) + "시간"));
        inv.setItem(27, Txt.icon(Material.GRAY_DYE, "&7(가격은 0 이하 불가)"));
        inv.setItem(45, Txt.icon(Material.ARROW, "&e뒤로가기", "&7넣은 아이템은 인벤토리로 돌아옵니다"));
        inv.setItem(53, Txt.icon(Material.LIME_CONCRETE, "&a등록", "&7" + Txt.money(price) + " 에 등록"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (slot == 27) return;
        int r = ed.click(slot, type, 27, 1000);
        if (r != 0) { if (ed.buy < 1) ed.buy = 1; render(); return; }
        if (slot == 45) { new AuctionGui(pl, viewer, false, null).open(); return; }
        if (slot != 53) return;
        ItemStack it = inv.getItem(INPUT);
        if (it == null || it.getType().isAir()) { Txt.err(viewer, "등록할 아이템을 넣어주세요."); return; }
        if (!pl.auction.registerStack(viewer, it, Math.max(1, ed.buy))) return;
        inv.setItem(INPUT, null);   // 등록 성공(커밋 완료) 후에만 GUI 에서 제거
        persist();
        render();
    }
}
