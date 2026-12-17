package kr.ecowild;

import org.bukkit.entity.Player;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public final class Econ {
    public static final long MAX = 1_000_000_000_000_000L;
    private final EcoWild pl;

    public record Acc(UUID uuid, String name, long balance) { }

    public Econ(EcoWild pl) { this.pl = pl; }

    // ---------- 트랜잭션 내부에서 쓰는 저수준 함수 ----------
    public static long bal(Connection c, UUID u) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("SELECT balance FROM accounts WHERE uuid=?")) {
            ps.setString(1, u.toString());
            try (ResultSet r = ps.executeQuery()) { return r.next() ? r.getLong(1) : -1; }
        }
    }

    /** 잔액 증가. 계정이 없거나 상한 초과면 false */
    public static boolean add(Connection c, UUID u, long amt) throws SQLException {
        if (amt < 0) return false;
        try (PreparedStatement ps = c.prepareStatement("UPDATE accounts SET balance=balance+? WHERE uuid=? AND balance<=?")) {
            ps.setLong(1, amt); ps.setString(2, u.toString()); ps.setLong(3, MAX - amt);
            return ps.executeUpdate() == 1;
        }
    }

    /** 잔액 감소. 계정이 없거나 잔액 부족이면 false */
    public static boolean sub(Connection c, UUID u, long amt) throws SQLException {
        if (amt < 0) return false;
        try (PreparedStatement ps = c.prepareStatement("UPDATE accounts SET balance=balance-? WHERE uuid=? AND balance>=?")) {
            ps.setLong(1, amt); ps.setString(2, u.toString()); ps.setLong(3, amt);
            return ps.executeUpdate() == 1;
        }
    }

    public static void log(Connection c, String type, UUID from, UUID to, long amt, String memo) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO tx_log(ts,type,from_uuid,to_uuid,amount,memo) VALUES(?,?,?,?,?,?)")) {
            ps.setLong(1, System.currentTimeMillis()); ps.setString(2, type);
            ps.setString(3, from == null ? null : from.toString());
            ps.setString(4, to == null ? null : to.toString());
            ps.setLong(5, amt); ps.setString(6, memo);
            ps.executeUpdate();
        }
    }

    // ---------- 외부용 ----------
    public void ensure(Player p) {
        long start = pl.getConfig().getLong("economy.starting-balance", 5000);
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("INSERT OR IGNORE INTO accounts(uuid,name,name_lower,balance,created) VALUES(?,?,?,?,?)")) {
                    ps.setString(1, p.getUniqueId().toString()); ps.setString(2, p.getName());
                    ps.setString(3, p.getName().toLowerCase()); ps.setLong(4, start); ps.setLong(5, System.currentTimeMillis());
                    if (ps.executeUpdate() == 1 && start > 0) log(c, "START", null, p.getUniqueId(), start, "신규 계정");
                }
                try (PreparedStatement ps = c.prepareStatement("UPDATE accounts SET name=?, name_lower=? WHERE uuid=?")) {
                    ps.setString(1, p.getName()); ps.setString(2, p.getName().toLowerCase()); ps.setString(3, p.getUniqueId().toString());
                    ps.executeUpdate();
                }
                return null;
            });
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "계정 생성 실패: " + p.getName(), e);
        }
    }

    public long balance(UUID u) {
        try { return pl.db.tx(c -> bal(c, u)); }
        catch (Exception e) { pl.getLogger().log(Level.SEVERE, "잔액 조회 실패", e); return -1; }
    }

    public Acc find(String name) {
        try {
            return pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT uuid,name,balance FROM accounts WHERE name_lower=? ORDER BY created DESC LIMIT 1")) {
                    ps.setString(1, name.toLowerCase());
                    try (ResultSet r = ps.executeQuery()) {
                        return r.next() ? new Acc(UUID.fromString(r.getString(1)), r.getString(2), r.getLong(3)) : null;
                    }
                }
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "계정 조회 실패", e); return null; }
    }

    /** 성공 시 null, 실패 시 오류 코드(NOFUNDS / NOACC / MAX / ERR) */
    public String transfer(UUID from, UUID to, long amt, String type, String memo) {
        if (amt <= 0 || from.equals(to)) return "ERR";
        try {
            pl.db.tx(c -> {
                if (bal(c, to) < 0) throw new Db.Abort("NOACC");
                if (!sub(c, from, amt)) throw new Db.Abort("NOFUNDS");
                if (!add(c, to, amt)) throw new Db.Abort("MAX");
                log(c, type, from, to, amt, memo);
                return null;
            });
            return null;
        } catch (Db.Abort a) { return a.code; }
        catch (Exception e) { pl.getLogger().log(Level.SEVERE, "송금 실패", e); return "ERR"; }
    }

    /** 관리자 지급(+)/차감(-) */
    public String adjust(UUID u, long delta, String memo) {
        if (delta == 0) return "ERR";
        try {
            pl.db.tx(c -> {
                if (bal(c, u) < 0) throw new Db.Abort("NOACC");
                if (delta > 0) { if (!add(c, u, delta)) throw new Db.Abort("MAX"); log(c, "ADMIN_GIVE", null, u, delta, memo); }
                else { if (!sub(c, u, -delta)) throw new Db.Abort("NOFUNDS"); log(c, "ADMIN_TAKE", u, null, -delta, memo); }
                return null;
            });
            return null;
        } catch (Db.Abort a) { return a.code; }
        catch (Exception e) { pl.getLogger().log(Level.SEVERE, "관리자 조정 실패", e); return "ERR"; }
    }

    public List<Acc> top(int n) {
        try {
            return pl.db.tx(c -> {
                List<Acc> l = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT uuid,name,balance FROM accounts ORDER BY balance DESC, created ASC LIMIT ?")) {
                    ps.setInt(1, n);
                    try (ResultSet r = ps.executeQuery()) {
                        while (r.next()) l.add(new Acc(UUID.fromString(r.getString(1)), r.getString(2), r.getLong(3)));
                    }
                }
                return l;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "순위 조회 실패", e); return List.of(); }
    }

    public int rank(UUID u) {
        try {
            return pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT COUNT(*)+1 FROM accounts WHERE balance>(SELECT balance FROM accounts WHERE uuid=?)")) {
                    ps.setString(1, u.toString());
                    try (ResultSet r = ps.executeQuery()) { return r.next() ? r.getInt(1) : -1; }
                }
            });
        } catch (Exception e) { return -1; }
    }

    public Acc findByUuid(UUID u) {
        try {
            return pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT uuid,name,balance FROM accounts WHERE uuid=?")) {
                    ps.setString(1, u.toString());
                    try (ResultSet r = ps.executeQuery()) {
                        return r.next() ? new Acc(UUID.fromString(r.getString(1)), r.getString(2), r.getLong(3)) : null;
                    }
                }
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "계정 조회 실패", e); return null; }
    }

    /** 관리자 잔액 설정 */
    public String setBalance(UUID u, long value, String memo) {
        if (value < 0 || value > MAX) return "ERR";
        try {
            pl.db.tx(c -> {
                long old = bal(c, u);
                if (old < 0) throw new Db.Abort("NOACC");
                try (PreparedStatement ps = c.prepareStatement("UPDATE accounts SET balance=? WHERE uuid=?")) {
                    ps.setLong(1, value); ps.setString(2, u.toString()); ps.executeUpdate();
                }
                log(c, "ADMIN_SET", null, u, value, "old=" + old + " " + memo);
                return null;
            });
            return null;
        } catch (Db.Abort a) { return a.code; }
        catch (Exception e) { pl.getLogger().log(Level.SEVERE, "잔액 설정 실패", e); return "ERR"; }
    }
}
