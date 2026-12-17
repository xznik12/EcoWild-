package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * 지폐. 아이템에는 고유 ID 만 들어 있고 금액/상태의 진실은 항상 DB 이다.
 * (아이템의 이름/설명/금액 표기를 조작해도 DB 금액만 지급된다.)
 */
public final class Notes {
    private final EcoWild pl;
    private final NamespacedKey key;

    public Notes(EcoWild pl) { this.pl = pl; this.key = new NamespacedKey(pl, "note_id"); }

    public UUID idOf(ItemStack it) {
        if (it == null || it.getType() != Material.PAPER || !it.hasItemMeta()) return null;
        String s = it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (s == null) return null;
        try { return UUID.fromString(s); } catch (IllegalArgumentException e) { return null; }
    }

    public ItemStack create(UUID id, long amount) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.displayName(Txt.c("&e" + Txt.money(amount) + " 지폐"));
        m.lore(List.of(
            Txt.c("&7우클릭하여 잔액으로 교환 가능"),
            Txt.c("&7발행 금액: &f" + Txt.money(amount)),
            Txt.c("&8고유번호: " + id.toString().substring(0, 8))));
        m.setMaxStackSize(1);
        m.getPersistentDataContainer().set(key, PersistentDataType.STRING, id.toString());
        it.setItemMeta(m);
        return it;
    }

    /** admin=true 이면 계좌 차감 없이 발행(관리자 전용 경로에서만 호출) */
    public void issue(Player p, long amount, boolean admin) {
        long min = pl.getConfig().getLong("notes.min-amount", 100);
        long max = pl.getConfig().getLong("notes.max-amount", 100_000_000);
        if (!admin && (amount < min || amount > max)) {
            Txt.err(p, "지폐 금액은 " + Txt.money(min) + " ~ " + Txt.money(max) + " 사이여야 합니다."); return;
        }
        if (amount <= 0 || amount > Econ.MAX) { Txt.err(p, "올바른 금액이 아닙니다."); return; }
        UUID id = UUID.randomUUID();
        ItemStack item = create(id, amount);
        if (!Inv.canFit(p.getInventory(), item, 1)) { Txt.err(p, "인벤토리에 빈 공간이 없습니다."); return; }
        try {
            pl.db.tx(c -> {
                if (!admin && !Econ.sub(c, p.getUniqueId(), amount)) throw new Db.Abort("NOFUNDS");
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO notes(id,amount,issuer_uuid,issuer_name,admin,created,status) VALUES(?,?,?,?,?,?,'ACTIVE')")) {
                    ps.setString(1, id.toString()); ps.setLong(2, amount); ps.setString(3, p.getUniqueId().toString());
                    ps.setString(4, p.getName()); ps.setInt(5, admin ? 1 : 0); ps.setLong(6, System.currentTimeMillis());
                    ps.executeUpdate();
                }
                Econ.log(c, admin ? "NOTE_ISSUE_ADMIN" : "NOTE_ISSUE", admin ? null : p.getUniqueId(), null, amount, id.toString());
                return null;
            });
        } catch (Db.Abort a) {
            Txt.err(p, "잔액이 부족합니다. (보유: " + Txt.money(pl.econ.balance(p.getUniqueId())) + ")"); return;
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "지폐 발행 실패", e); Txt.err(p, "지폐 발행 중 오류가 발생했습니다."); return;
        }
        Inv.give(p, item, 1);
        Txt.ok(p, Txt.money(amount) + " 지폐를 발행했습니다." + (admin ? " (관리자 발행)" : ""));
    }

    public void redeem(Player p, EquipmentSlot hand, UUID id) {
        final boolean removeBad = pl.getConfig().getBoolean("notes.remove-invalid-notes", true);
        long amount;
        try {
            amount = pl.db.tx(c -> {
                long a; String st;
                try (PreparedStatement ps = c.prepareStatement("SELECT amount,status FROM notes WHERE id=?")) {
                    ps.setString(1, id.toString());
                    try (ResultSet r = ps.executeQuery()) {
                        if (!r.next()) throw new Db.Abort("FORGED");
                        a = r.getLong(1); st = r.getString(2);
                    }
                }
                if (!st.equals("ACTIVE")) throw new Db.Abort(st);
                try (PreparedStatement ps = c.prepareStatement("UPDATE notes SET status='USED', used_by=?, used_at=? WHERE id=? AND status='ACTIVE'")) {
                    ps.setString(1, p.getUniqueId().toString()); ps.setLong(2, System.currentTimeMillis()); ps.setString(3, id.toString());
                    if (ps.executeUpdate() != 1) throw new Db.Abort("USED");
                }
                if (!Econ.add(c, p.getUniqueId(), a)) throw new Db.Abort("MAX");
                Econ.log(c, "NOTE_REDEEM", null, p.getUniqueId(), a, id.toString());
                return a;
            });
        } catch (Db.Abort ab) {
            switch (ab.code) {
                case "FORGED" -> { Txt.err(p, "위조된 지폐입니다. (서버에서 발행하지 않은 지폐)"); if (removeBad) p.getInventory().setItem(hand, null); }
                case "VOID" -> { Txt.err(p, "무효화된 지폐입니다."); if (removeBad) p.getInventory().setItem(hand, null); }
                case "MAX" -> Txt.err(p, "보유 가능한 최대 금액을 초과하여 교환할 수 없습니다.");
                default -> { Txt.err(p, "이미 사용된 지폐입니다."); if (removeBad) p.getInventory().setItem(hand, null); }
            }
            return;
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "지폐 교환 실패", e); Txt.err(p, "지폐 교환 중 오류가 발생했습니다."); return;
        }
        p.getInventory().setItem(hand, null);   // DB 커밋 후 같은 틱에 제거 (메인 스레드)
        Txt.ok(p, Txt.money(amount) + "을 교환했습니다. 현재 잔액: " + Txt.money(pl.econ.balance(p.getUniqueId())));
    }

    /** 접두 8자리 이상 또는 전체 UUID 로 지폐 무효화 */
    public String voidNote(String idOrPrefix) {
        try {
            return pl.db.tx(c -> {
                String full = null; int n = 0; String st = null;
                try (PreparedStatement ps = c.prepareStatement("SELECT id,status FROM notes WHERE id LIKE ?")) {
                    ps.setString(1, idOrPrefix.replace("%", "").replace("_", "") + "%");
                    try (ResultSet r = ps.executeQuery()) { while (r.next()) { full = r.getString(1); st = r.getString(2); n++; } }
                }
                if (n == 0) return "해당 지폐를 찾을 수 없습니다.";
                if (n > 1) return "여러 지폐가 일치합니다. 더 긴 ID를 입력하세요.";
                if (!"ACTIVE".equals(st)) return "이미 " + st + " 상태입니다.";
                try (PreparedStatement ps = c.prepareStatement("UPDATE notes SET status='VOID' WHERE id=? AND status='ACTIVE'")) {
                    ps.setString(1, full); ps.executeUpdate();
                }
                Econ.log(c, "NOTE_VOID", null, null, 0, full);
                return "무효화 완료: " + full;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "지폐 무효화 실패", e); return "오류가 발생했습니다."; }
    }

    public String info(String idOrPrefix) {
        try {
            return pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT id,amount,issuer_name,admin,created,status,used_by,used_at FROM notes WHERE id LIKE ? LIMIT 3")) {
                    ps.setString(1, idOrPrefix.replace("%", "").replace("_", "") + "%");
                    StringBuilder sb = new StringBuilder();
                    try (ResultSet r = ps.executeQuery()) {
                        while (r.next()) sb.append("&7").append(r.getString(1)).append(" &f").append(Txt.money(r.getLong(2)))
                            .append(" 발행:").append(r.getString(3)).append(r.getInt(4) == 1 ? "(관리자)" : "")
                            .append(" ").append(Txt.time(r.getLong(5))).append(" 상태:").append(r.getString(6)).append("\n");
                    }
                    return sb.length() == 0 ? "해당 지폐를 찾을 수 없습니다." : sb.toString().trim();
                }
            });
        } catch (Exception e) { return "오류가 발생했습니다."; }
    }
}
