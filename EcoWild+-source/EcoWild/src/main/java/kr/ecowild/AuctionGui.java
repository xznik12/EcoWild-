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
import java.util.logging.Level;

public final class AuctionGui extends Gui {
    private boolean mine;
    private int sort = 2, page;
    private String search;
    private final Map<Integer, Long> slotIds = new HashMap<>();

    public AuctionGui(EcoWild pl, Player viewer, boolean mine, String search) {
        super(pl, viewer, title(pl, "auction", "&8[ &6경매장 &8]"));
        this.mine = mine;
        this.search = search;
    }

    @Override
    protected void render() {
        fillBackground();
        slotIds.clear();
        java.util.UUID filter = mine ? viewer.getUniqueId() : null;
        int total = 0;
        List<AuctionManager.Listing> list = List.of();
        try {
            total = pl.auction.count(search, filter);
            int maxPage = Math.max(0, (total - 1) / AuctionManager.PER_PAGE);
            if (page > maxPage) page = maxPage;
            list = pl.auction.page(search, filter, sort, page);
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "경매장 목록 조회 실패", e);
        }
        int slot = 0;
        for (AuctionManager.Listing l : list) {
            ItemStack d = l.item().clone();
            ItemMeta im = d.getItemMeta();
            List<Component> lore = new ArrayList<>();
            if (im.hasLore() && im.lore() != null) lore.addAll(im.lore());
            lore.add(Txt.c(" "));
            lore.add(Txt.c("&7판매자: &f" + pl.names.display(l.seller(), l.sellerName())));
            lore.add(Txt.c("&7수량: &f" + l.item().getAmount() + "개"));
            lore.add(Txt.c("&7판매 가격: &e" + Txt.money(l.price())));
            lore.add(Txt.c("&7등록 시간: &f" + Txt.time(l.created())));
            lore.add(Txt.c("&7남은 시간: &f" + AuctionManager.remaining(l.expires())));
            lore.add(Txt.c(l.seller().equals(viewer.getUniqueId()) ? "&c클릭하여 판매 취소" : "&a클릭하여 구매"));
            im.lore(lore);
            d.setItemMeta(im);
            inv.setItem(slot, d);
            slotIds.put(slot, l.id());
            slot++;
        }
        int maxPage = Math.max(0, (total - 1) / AuctionManager.PER_PAGE);
        if (page > 0) inv.setItem(45, Txt.icon(Material.ARROW, "&e이전 페이지", "&7" + page + " / " + (maxPage + 1)));
        if (page < maxPage) inv.setItem(53, Txt.icon(Material.ARROW, "&e다음 페이지", "&7" + (page + 2) + " / " + (maxPage + 1)));
        inv.setItem(47, Txt.icon(Material.HOPPER, "&e정렬: &f" + AuctionManager.SORTS[sort], "&7클릭하여 변경"));
        inv.setItem(48, Txt.icon(Material.OAK_SIGN, "&e아이템 검색" + (search != null ? " &7(" + search + ")" : ""), "&7클릭 후 채팅창 안내를 따르세요", "&7또는 /경매장 검색 <이름>"));
        inv.setItem(49, Txt.icon(Material.GOLD_INGOT, "&6내 잔액", "&f" + Txt.money(Math.max(0, pl.econ.balance(viewer.getUniqueId()))),
                "&7상품 " + total + "개 | 페이지 " + (page + 1) + " / " + (maxPage + 1),
                "&7수수료: &f" + pl.getConfig().getDouble("auction.fee-percent", 5.0) + "%"));
        inv.setItem(50, Txt.icon(mine ? Material.ENDER_CHEST : Material.CHEST, mine ? "&e전체 상품 보기" : "&e내 판매 상품 보기", "&7클릭하여 전환"));
        if (search != null) inv.setItem(51, Txt.icon(Material.BARRIER, "&c검색 해제"));
        inv.setItem(46, Txt.icon(Material.EMERALD, "&a아이템 등록", "&7GUI에 아이템을 넣고 가격을 입력", "&7(또는 /경매장등록 <가격>)"));
    }

    private AuctionManager.Listing findListing(long id) {
        try { for (AuctionManager.Listing l : pl.auction.page(search, mine ? viewer.getUniqueId() : null, sort, page)) if (l.id() == id) return l; }
        catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경매 조회 실패", e); }
        return null;
    }

    private ItemStack infoItem(AuctionManager.Listing l, ItemStack it) {
        ItemMeta im = it.getItemMeta();
        List<Component> lore = new ArrayList<>();
        if (im.hasLore() && im.lore() != null) lore.addAll(im.lore());
        lore.add(Txt.c(" "));
        lore.add(Txt.c("&7판매자: &f" + pl.names.display(l.seller(), l.sellerName())));
        lore.add(Txt.c("&7수량: &f" + it.getAmount() + "개"));
        lore.add(Txt.c("&7가격: &e" + Txt.money(l.price())));
        lore.add(Txt.c("&7남은 시간: &f" + AuctionManager.remaining(l.expires())));
        im.lore(lore); it.setItemMeta(im);
        return it;
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (slot == 45) { if (page > 0) { page--; render(); } return; }
        if (slot == 53) { page++; render(); return; }
        if (slot == 47) { sort = (sort + 1) % AuctionManager.SORTS.length; page = 0; render(); return; }
        if (slot == 48) {
            viewer.closeInventory();
            Txt.info(viewer, "검색할 아이템 이름(영어)을 다음 명령어로 입력하세요: /경매장 검색 <이름>  (예: /경매장 검색 diamond)");
            return;
        }
        if (slot == 46) { new AuctionSellGui(pl, viewer).open(); return; }
        if (slot == 50) { mine = !mine; page = 0; render(); return; }
        if (slot == 51 && search != null) { search = null; page = 0; render(); return; }
        Long id = slotIds.get(slot);
        if (id == null) return;
        if (mine) { pl.auction.cancel(viewer, id); render(); return; }
        final AuctionManager.Listing l = findListing(id);
        if (l == null) { Txt.err(viewer, "이미 판매되었거나 취소된 상품입니다."); render(); return; }
        if (l.seller().equals(viewer.getUniqueId())) { Txt.err(viewer, "내 상품은 '내 판매 상품'에서 취소할 수 있습니다."); return; }
        final boolean m = mine; final String q = search; final int so = sort, pg = page;
        Runnable backHere = () -> { AuctionGui g = new AuctionGui(pl, viewer, m, q); g.sort = so; g.page = pg; g.open(); };
        ItemStack info = l.item().clone();
        net.kyori.adventure.text.Component none = null;
        new ConfirmGui(pl, viewer, "&8[ &a구매 확인 &8]", infoItem(l, info), "구매 (" + Txt.money(l.price()) + ")",
            () -> { pl.auction.buy(viewer, id); backHere.run(); }, backHere).open();
    }
}
