package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public final class AuctionManager {
    public record Listing(long id, UUID seller, String sellerName, ItemStack item, long price, long created, long expires) { }

    public static final int PER_PAGE = 45;
    public static final String[] SORTS = {"가격 낮은 순", "가격 높은 순", "최신 등록 순", "오래된 등록 순"};

    private final EcoWild pl;

    public AuctionManager(EcoWild pl) { this.pl = pl; }

    public long durationMs() { return Math.max(1, pl.getConfig().getLong("auction.duration-hours", 72)) * 3600_000L; }

    public static String remaining(long expires) {
        long ms = expires - System.currentTimeMillis();
        if (ms <= 0) return "만료됨";
        long h = ms / 3600_000L, m = (ms / 60_000L) % 60;
        return h >= 24 ? (h / 24) + "일 " + (h % 24) + "시간" : (h > 0 ? h + "시간 " : "") + m + "분";
    }

    /** 만료 시간이 비어 있는 기존 상품(이전 버전)에 만료 시간을 채운다. 기존 데이터는 삭제하지 않는다. */
    public void migrateExpiry() {
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("UPDATE auctions SET expires=created+? WHERE expires IS NULL AND status='ACTIVE'")) {
                    ps.setLong(1, durationMs()); ps.executeUpdate();
                }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경매 만료 마이그레이션 실패", e); }
    }

    /** 만료된 상품을 판매자 보관함(DB)으로 반환 — 하나의 트랜잭션 */
    public int expireDue() {
        try {
            return pl.db.tx(c -> {
                long now = System.currentTimeMillis();
                List<Object[]> due = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT id,seller_uuid,item FROM auctions WHERE status='ACTIVE' AND expires IS NOT NULL AND expires<=?")) {
                    ps.setLong(1, now);
                    try (ResultSet r = ps.executeQuery()) { while (r.next()) due.add(new Object[]{r.getLong(1), r.getString(2), r.getBytes(3)}); }
                }
                int n = 0;
                for (Object[] d : due) {
                    try (PreparedStatement ps = c.prepareStatement("UPDATE auctions SET status='EXPIRED', closed_at=? WHERE id=? AND status='ACTIVE'")) {
                        ps.setLong(1, now); ps.setLong(2, (Long) d[0]);
                        if (ps.executeUpdate() != 1) continue;
                    }
                    Mail.add(c, UUID.fromString((String) d[1]), (byte[]) d[2], "AUCTION_EXPIRED id=" + d[0]);
                    Econ.log(c, "AH_EXPIRE", UUID.fromString((String) d[1]), null, 0, "id=" + d[0]);
                    n++;
                }
                return n;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경매 만료 처리 실패", e); return 0; }
    }

    public void notifyExpired() {
        for (Player p : Bukkit.getOnlinePlayers()) pl.mail.deliver(p);
    }

    private static String order(int s) {
        return switch (s) {
            case 0 -> "price ASC, id ASC";
            case 1 -> "price DESC, id ASC";
            case 3 -> "created ASC, id ASC";
            default -> "created DESC, id DESC";
        };
    }

    private static String esc(String s) { return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_"); }

    private static String where(String search, UUID seller) {
        String w = "status='ACTIVE'";
        if (seller != null) w += " AND seller_uuid=?";
        if (search != null) w += " AND search LIKE ? ESCAPE '\\'";
        return w;
    }

    private static int bind(PreparedStatement ps, String search, UUID seller) throws SQLException {
        int i = 1;
        if (seller != null) ps.setString(i++, seller.toString());
        if (search != null) ps.setString(i++, "%" + esc(search.toLowerCase()) + "%");
        return i;
    }

    public int count(String search, UUID seller) throws SQLException {
        return pl.db.tx(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM auctions WHERE " + where(search, seller))) {
                bind(ps, search, seller);
                try (ResultSet r = ps.executeQuery()) { return r.next() ? r.getInt(1) : 0; }
            }
        });
    }

    private Listing read(ResultSet r) throws SQLException {
        try {
            ItemStack it = ItemStack.deserializeBytes(r.getBytes("item"));
            long exp = r.getLong("expires"); if (exp <= 0) exp = r.getLong("created") + durationMs();
            return new Listing(r.getLong("id"), UUID.fromString(r.getString("seller_uuid")), r.getString("seller_name"), it, r.getLong("price"), r.getLong("created"), exp);
        } catch (Exception e) {
            pl.getLogger().warning("[경매장] 손상된 상품 데이터 id=" + r.getLong("id"));
            return null;
        }
    }

    public List<Listing> page(String search, UUID seller, int sort, int page) throws SQLException {
        return pl.db.tx(c -> {
            List<Listing> l = new ArrayList<>();
            try (PreparedStatement ps = c.prepareStatement("SELECT id,seller_uuid,seller_name,item,price,created,expires FROM auctions WHERE "
                    + where(search, seller) + " ORDER BY " + order(sort) + " LIMIT " + PER_PAGE + " OFFSET ?")) {
                int i = bind(ps, search, seller);
                ps.setInt(i, page * PER_PAGE);
                try (ResultSet r = ps.executeQuery()) {
                    while (r.next()) { Listing x = read(r); if (x != null) l.add(x); }
                }
            }
            return l;
        });
    }

    private Listing get(long id) throws SQLException {
        return pl.db.tx(c -> {
            try (PreparedStatement ps = c.prepareStatement("SELECT id,seller_uuid,seller_name,item,price,created,expires FROM auctions WHERE id=? AND status='ACTIVE'")) {
                ps.setLong(1, id);
                try (ResultSet r = ps.executeQuery()) { return r.next() ? read(r) : null; }
            }
        });
    }

    // ---------- 등록 ----------
    public void register(Player p, long price) {
        ItemStack hand = p.getInventory().getItemInMainHand();
        if (hand.getType().isAir()) { Txt.err(p, "손에 판매할 아이템을 들고 있어야 합니다."); return; }
        long min = pl.getConfig().getLong("auction.min-price", 1);
        long max = pl.getConfig().getLong("auction.max-price", 1_000_000_000L);
        if (price < min || price > max) { Txt.err(p, "가격은 " + Txt.money(min) + " ~ " + Txt.money(max) + " 사이여야 합니다."); return; }
        if (pl.getConfig().getStringList("auction.banned-materials").contains(hand.getType().name())) {
            Txt.err(p, "이 아이템은 경매장에 등록할 수 없습니다."); return;
        }
        int maxList = pl.getConfig().getInt("auction.max-listings-per-player", 20);
        ItemStack copy = hand.clone();
        byte[] data = copy.serializeAsBytes();
        StringBuilder sb = new StringBuilder(copy.getType().name().toLowerCase().replace('_', ' '));
        if (copy.hasItemMeta() && copy.getItemMeta().hasDisplayName()) sb.append(' ').append(Txt.plain(copy.getItemMeta().displayName()).toLowerCase());
        final String search = sb.toString();
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM auctions WHERE seller_uuid=? AND status='ACTIVE'")) {
                    ps.setString(1, p.getUniqueId().toString());
                    try (ResultSet r = ps.executeQuery()) { if (r.next() && r.getInt(1) >= maxList) throw new Db.Abort("LIMIT"); }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO auctions(seller_uuid,seller_name,item,search,amount,price,created,expires,status) VALUES(?,?,?,?,?,?,?,?,'ACTIVE')")) {
                    ps.setString(1, p.getUniqueId().toString()); ps.setString(2, p.getName()); ps.setBytes(3, data);
                    ps.setString(4, search); ps.setInt(5, copy.getAmount()); ps.setLong(6, price); ps.setLong(7, System.currentTimeMillis()); ps.setLong(8, System.currentTimeMillis() + durationMs());
                    ps.executeUpdate();
                }
                Econ.log(c, "AH_LIST", p.getUniqueId(), null, price, copy.getType().name() + " x" + copy.getAmount());
                return null;
            });
        } catch (Db.Abort a) {
            Txt.err(p, "등록 가능한 상품 수(" + maxList + "개)를 초과했습니다."); return;
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "경매 등록 실패", e); Txt.err(p, "오류가 발생했습니다."); return;
        }
        p.getInventory().setItemInMainHand(new ItemStack(Material.AIR));   // 커밋 후 같은 틱에 제거
        Txt.ok(p, copy.getType().name() + " " + copy.getAmount() + "개를 " + Txt.money(price) + "에 경매장에 등록했습니다.");
    }

    // ---------- 구매 ----------
    public void buy(Player p, long id) {
        final Listing l;
        try { l = get(id); } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경매 조회 실패", e); Txt.err(p, "오류가 발생했습니다."); return; }
        if (l == null) { Txt.err(p, "이미 판매되었거나 취소된 상품입니다."); return; }
        if (l.seller().equals(p.getUniqueId())) { Txt.err(p, "자신의 상품은 구매할 수 없습니다. ('내 판매 상품'에서 취소 가능)"); return; }
        ItemStack item = l.item();
        if (!Inv.canFit(p.getInventory(), item, item.getAmount())) { Txt.err(p, "인벤토리에 공간이 부족합니다."); return; }
        double pct = pl.getConfig().getDouble("auction.fee-percent", 5.0);
        final long fee = (long) Math.floor(l.price() * pct / 100.0);
        final long net = l.price() - fee;
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("UPDATE auctions SET status='SOLD', buyer_uuid=?, buyer_name=?, closed_at=?, fee=? WHERE id=? AND status='ACTIVE'")) {
                    ps.setString(1, p.getUniqueId().toString()); ps.setString(2, p.getName());
                    ps.setLong(3, System.currentTimeMillis()); ps.setLong(4, fee); ps.setLong(5, l.id());
                    if (ps.executeUpdate() != 1) throw new Db.Abort("GONE");
                }
                if (!Econ.sub(c, p.getUniqueId(), l.price())) throw new Db.Abort("NOFUNDS");
                if (!Econ.add(c, l.seller(), net)) throw new Db.Abort("SELLER");
                Econ.log(c, "AH_SALE", p.getUniqueId(), l.seller(), l.price(), "id=" + l.id() + " fee=" + fee);
                return null;
            });
        } catch (Db.Abort a) {
            switch (a.code) {
                case "GONE" -> Txt.err(p, "이미 판매되었거나 취소된 상품입니다.");
                case "NOFUNDS" -> Txt.err(p, "잔액이 부족합니다. 필요: " + Txt.money(l.price()));
                default -> Txt.err(p, "판매자 계좌 문제로 거래할 수 없습니다. 관리자에게 문의하세요.");
            }
            return;
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "경매 구매 실패", e); Txt.err(p, "오류가 발생했습니다."); return;
        }
        Inv.give(p, item, item.getAmount());
        Txt.ok(p, item.getType().name() + " " + item.getAmount() + "개를 " + Txt.money(l.price()) + "에 구매했습니다.");
        Player sp = Bukkit.getPlayer(l.seller());
        if (sp != null) Txt.ok(sp, pl.names.display(p) + "님이 " + item.getType().name() + " " + item.getAmount() + "개를 구매했습니다. 수령액: "
                + Txt.money(net) + " (수수료 " + Txt.money(fee) + ")");
    }

    // ---------- 판매 취소 ----------
    public void cancel(Player p, long id) {
        final Listing l;
        try { l = get(id); } catch (Exception e) { Txt.err(p, "오류가 발생했습니다."); return; }
        if (l == null || !l.seller().equals(p.getUniqueId())) { Txt.err(p, "취소할 수 있는 내 상품이 아닙니다."); return; }
        ItemStack item = l.item();
        if (!Inv.canFit(p.getInventory(), item, item.getAmount())) { Txt.err(p, "인벤토리에 공간이 부족합니다."); return; }
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("UPDATE auctions SET status='CANCELLED', closed_at=? WHERE id=? AND seller_uuid=? AND status='ACTIVE'")) {
                    ps.setLong(1, System.currentTimeMillis()); ps.setLong(2, id); ps.setString(3, p.getUniqueId().toString());
                    if (ps.executeUpdate() != 1) throw new Db.Abort("GONE");
                }
                Econ.log(c, "AH_CANCEL", p.getUniqueId(), null, l.price(), "id=" + id);
                return null;
            });
        } catch (Db.Abort a) { Txt.err(p, "이미 판매되었거나 취소된 상품입니다."); return;
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경매 취소 실패", e); Txt.err(p, "오류가 발생했습니다."); return; }
        Inv.give(p, item, item.getAmount());
        Txt.ok(p, "판매를 취소하고 아이템을 돌려받았습니다.");
    }

    // ---------- 관리자 ----------
    /** 관리자 삭제: 아이템은 판매자의 보관함으로 이동 */
    public String adminRemove(long id) {
        try {
            return pl.db.tx(c -> {
                UUID seller; byte[] data;
                try (PreparedStatement ps = c.prepareStatement("SELECT seller_uuid,item FROM auctions WHERE id=? AND status='ACTIVE'")) {
                    ps.setLong(1, id);
                    try (ResultSet r = ps.executeQuery()) {
                        if (!r.next()) return "활성 상태의 해당 상품이 없습니다.";
                        seller = UUID.fromString(r.getString(1)); data = r.getBytes(2);
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE auctions SET status='REMOVED', closed_at=? WHERE id=? AND status='ACTIVE'")) {
                    ps.setLong(1, System.currentTimeMillis()); ps.setLong(2, id);
                    if (ps.executeUpdate() != 1) return "이미 처리된 상품입니다.";
                }
                Mail.add(c, seller, data, "ADMIN_REMOVE id=" + id);
                Econ.log(c, "AH_ADMIN_REMOVE", null, seller, 0, "id=" + id);
                return "삭제 완료. 아이템은 판매자의 보관함(/수령)으로 이동했습니다.";
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경매 관리자 삭제 실패", e); return "오류가 발생했습니다."; }
    }

    /** GUI 등록용: DB 커밋에 성공하면 true. 아이템 제거는 호출자(GUI 슬롯)가 담당한다. */
    public boolean registerStack(Player p, ItemStack stack, long price) {
        long min = pl.getConfig().getLong("auction.min-price", 1);
        long max = pl.getConfig().getLong("auction.max-price", 1_000_000_000L);
        if (price < min || price > max) { Txt.err(p, "가격은 " + Txt.money(min) + " ~ " + Txt.money(max) + " 사이여야 합니다."); return false; }
        if (pl.getConfig().getStringList("auction.banned-materials").contains(stack.getType().name())) { Txt.err(p, "이 아이템은 경매장에 등록할 수 없습니다."); return false; }
        int maxList = pl.getConfig().getInt("auction.max-listings-per-player", 20);
        ItemStack copy = stack.clone();
        byte[] data = copy.serializeAsBytes();
        StringBuilder sb = new StringBuilder(copy.getType().name().toLowerCase().replace('_', ' '));
        if (copy.hasItemMeta() && copy.getItemMeta().hasDisplayName()) sb.append(' ').append(Txt.plain(copy.getItemMeta().displayName()).toLowerCase());
        final String search = sb.toString();
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*) FROM auctions WHERE seller_uuid=? AND status='ACTIVE'")) {
                    ps.setString(1, p.getUniqueId().toString());
                    try (ResultSet r = ps.executeQuery()) { if (r.next() && r.getInt(1) >= maxList) throw new Db.Abort("LIMIT"); }
                }
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO auctions(seller_uuid,seller_name,item,search,amount,price,created,expires,status) VALUES(?,?,?,?,?,?,?,?,'ACTIVE')")) {
                    ps.setString(1, p.getUniqueId().toString()); ps.setString(2, p.getName()); ps.setBytes(3, data);
                    ps.setString(4, search); ps.setInt(5, copy.getAmount()); ps.setLong(6, price);
                    ps.setLong(7, System.currentTimeMillis()); ps.setLong(8, System.currentTimeMillis() + durationMs());
                    ps.executeUpdate();
                }
                Econ.log(c, "AH_LIST", p.getUniqueId(), null, price, copy.getType().name() + " x" + copy.getAmount());
                return null;
            });
        } catch (Db.Abort a) { Txt.err(p, "등록 가능한 상품 수(" + maxList + "개)를 초과했습니다."); return false; }
        catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경매 등록 실패", e); Txt.err(p, "오류가 발생했습니다."); return false; }
        Txt.ok(p, copy.getType().name() + " " + copy.getAmount() + "개를 " + Txt.money(price) + "에 경매장에 등록했습니다. (" + pl.getConfig().getLong("auction.duration-hours", 72) + "시간 후 만료)");
        return true;
    }
}
