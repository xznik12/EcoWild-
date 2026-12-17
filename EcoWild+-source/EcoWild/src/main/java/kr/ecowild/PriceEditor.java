package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;

/** 구매/판매 가격 편집 로직 공용 (가격 수정 GUI + 물품 추가 GUI). 값 -1 = 불가 */
public final class PriceEditor {
    public long buy, sell;
    private final long max;
    private final boolean chat;
    private static final long[] STEPS = {-1000, -100, -10, 10, 100, 1000};

    public PriceEditor(long buy, long sell, long max, boolean chat) { this.buy = buy; this.sell = sell; this.max = max; this.chat = chat; }

    public void render(Inventory inv, int buyBase, int sellBase) { row(inv, buyBase, "구매", buy); row(inv, sellBase, "판매", sell); }

    public void renderBuy(Inventory inv, int base) { row(inv, base, "등록", buy); }

    private void row(Inventory inv, int b, String label, long v) {
        inv.setItem(b, v < 0 ? Txt.icon(Material.LIME_DYE, "&a" + label + " 가능으로 설정", "&7현재: " + label + " 불가")
                             : Txt.icon(Material.RED_DYE, "&c" + label + " 불가로 설정", "&7클릭하면 상점에서 " + label + "할 수 없게 됩니다"));
        inv.setItem(b + 1, Txt.icon(Material.GOLD_NUGGET, "&6" + label + " 가격: &f" + (v < 0 ? "불가" : Txt.money(v)),
            "&7아래 버튼으로 조절", "&7좌클릭 x1 / Shift x10 / 우클릭 x100"));
        for (int i = 0; i < STEPS.length; i++) {
            long st = STEPS[i];
            inv.setItem(b + 2 + i, Txt.icon(st < 0 ? Material.RED_CONCRETE : Material.LIME_CONCRETE, (st < 0 ? "&c" : "&a") + (st > 0 ? "+" : "") + Txt.num(st)));
        }
        inv.setItem(b + 8, chat ? Txt.icon(Material.OAK_SIGN, "&e채팅으로 직접 입력", "&7클릭 후 숫자를 채팅창에 입력", "&7(-1 입력 시 " + label + " 불가)")
                                : Txt.icon(Material.SPONGE, "&e0원으로 초기화"));
    }

    /** 반환: 0=해당 없음 1=값 변경됨 2=구매 채팅입력 3=판매 채팅입력 */
    public int click(int slot, ClickType t, int buyBase, int sellBase) {
        int r = rowClick(slot, t, buyBase, true);
        if (r != 0) return r;
        return rowClick(slot, t, sellBase, false);
    }

    private int rowClick(int slot, ClickType t, int base, boolean isBuy) {
        int i = slot - base;
        if (i < 0 || i > 8) return 0;
        long v = isBuy ? buy : sell;
        if (i == 0) v = v < 0 ? 0 : -1;
        else if (i >= 2 && i <= 7) {
            long mult = t == ClickType.SHIFT_LEFT || t == ClickType.SHIFT_RIGHT ? 10 : (t == ClickType.RIGHT ? 100 : 1);
            v = clamp((v < 0 ? 0 : v) + STEPS[i - 2] * mult);
        } else if (i == 8) {
            if (chat) return isBuy ? 2 : 3;
            v = 0;
        } else return 0;
        if (isBuy) buy = v; else sell = v;
        return 1;
    }

    private long clamp(long v) { return Math.max(0, Math.min(max, v)); }
    public void set(boolean isBuy, long v) { if (isBuy) buy = v; else sell = v; }
}
