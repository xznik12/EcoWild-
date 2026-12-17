package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/** 내 주변 청크 지도 (가로 9 x 세로 5). 흰색=구매 가능, 초록=내 땅, 노랑=친구가 허용된 땅, 빨강=타인 땅 */
public final class LandGui extends Gui {
    private final String world;
    private final int ccx, ccz;

    public LandGui(EcoWild pl, Player viewer) {
        super(pl, viewer, title(pl, "land", "&8[ &6토지 &8]"));
        this.world = viewer.getWorld().getName();
        this.ccx = viewer.getLocation().getBlockX() >> 4;
        this.ccz = viewer.getLocation().getBlockZ() >> 4;
    }

    @Override
    protected void render() {
        fillBackground();
        int owned = pl.land.count(viewer.getUniqueId());
        long next = pl.land.priceFor(owned);
        for (int dz = -2; dz <= 2; dz++) {
            for (int dx = -4; dx <= 4; dx++) {
                int cx = ccx + dx, cz = ccz + dz;
                LandManager.Land l = pl.land.at(world, cx, cz);
                String pos = "&7청크 (" + cx + ", " + cz + ")";
                ItemStack it;
                if (l == null) {
                    it = pl.land.disabledWorld(world)
                        ? Txt.icon(Material.BLACK_STAINED_GLASS_PANE, "&8구매 불가 월드", pos)
                        : Txt.icon(Material.WHITE_STAINED_GLASS_PANE, "&f주인 없는 땅", pos, "&a좌클릭: " + Txt.money(next) + "에 구매");
                } else if (l.owner().equals(viewer.getUniqueId())) {
                    it = Txt.icon(Material.LIME_STAINED_GLASS_PANE, "&a내 땅", pos, "&7구매가: &f" + Txt.money(l.price()), "&cShift+우클릭: 반환(환불 " + pl.landCfg().getInt("sell-refund-percent", 50) + "%)");
                } else if (pl.land.isTrusted(l.owner(), viewer.getUniqueId())) {
                    it = Txt.icon(Material.YELLOW_STAINED_GLASS_PANE, "&e" + pl.names.display(l.owner(), l.ownerName()) + "님의 땅 &7(허용됨)", pos);
                } else {
                    it = Txt.icon(Material.RED_STAINED_GLASS_PANE, "&c" + pl.names.display(l.owner(), l.ownerName()) + "님의 땅", pos, "&7구매일: &f" + Txt.time(l.boughtAt()));
                }
                if (dx == 0 && dz == 0) {
                    ItemMeta im = it.getItemMeta();
                    im.setEnchantmentGlintOverride(true);
                    im.displayName(Txt.c("&b▶ 현재 위치 ◀ &r" + Txt.plain(im.displayName())));
                    it.setItemMeta(im);
                }
                inv.setItem((dz + 2) * 9 + (dx + 4), it);
            }
        }
        inv.setItem(45, Txt.icon(Material.BARRIER, "&c닫기"));
        inv.setItem(49, Txt.icon(Material.GOLD_INGOT, "&6내 토지 정보", "&7보유 청크: &f" + owned + " / " + pl.landCfg().getInt("limits.max-chunks-per-player", 30),
            "&7다음 청크 가격: &f" + Txt.money(next), "&7내 잔액: &f" + Txt.money(Math.max(0, pl.econ.balance(viewer.getUniqueId())))));
        inv.setItem(47, Txt.icon(Material.WRITABLE_BOOK, "&6땅 관리", "&7초대 · 권한 제거 · 판매"));
        inv.setItem(53, Txt.icon(Material.ENDER_EYE, "&e경계 표시 켜기/끄기", "&7파티클로 주변 토지 경계를 보여줍니다"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (slot == 45) { viewer.closeInventory(); return; }
        if (slot == 47) { new LandManageGui(pl, viewer).open(); return; }
        if (slot == 53) {
            boolean on = pl.land.toggleBorder(viewer);
            Txt.info(viewer, on ? "토지 경계 표시를 켰습니다. (초록=내 땅, 노랑=허용된 땅, 빨강=타인 땅)" : "토지 경계 표시를 껐습니다.");
            return;
        }
        if (slot >= 45) return;
        int dx = slot % 9 - 4, dz = slot / 9 - 2;
        int cx = ccx + dx, cz = ccz + dz;
        LandManager.Land l = pl.land.at(world, cx, cz);
        if (l == null) {
            if (type != ClickType.LEFT) return;
            pl.land.buy(viewer, world, cx, cz);
        } else if (l.owner().equals(viewer.getUniqueId()) && type == ClickType.SHIFT_RIGHT) {
            pl.land.sell(viewer, world, cx, cz);
        }
        render();
    }
}
