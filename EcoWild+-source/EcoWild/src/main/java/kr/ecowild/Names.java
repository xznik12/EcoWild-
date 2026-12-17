package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.logging.Level;

/** 관리자 별칭. 실제 닉네임과 분리 저장(aliases 테이블, UUID 기준). EcoWild 명령어의 대상 검색/표시에만 적용된다. */
public final class Names {
    private final EcoWild pl;
    private final Map<UUID, String> alias = new HashMap<>();
    private final Map<String, UUID> byLower = new HashMap<>();

    public Names(EcoWild pl) { this.pl = pl; }

    public void load() {
        alias.clear(); byLower.clear();
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT uuid,alias FROM aliases"); ResultSet r = ps.executeQuery()) {
                    while (r.next()) {
                        UUID u = UUID.fromString(r.getString(1));
                        alias.put(u, r.getString(2)); byLower.put(r.getString(2).toLowerCase(), u);
                    }
                }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "별칭 로드 실패", e); }
    }

    public String display(UUID u, String real) { String a = alias.get(u); return a != null ? a : real; }
    public String display(Player p) { return display(p.getUniqueId(), p.getName()); }
    public String of(Econ.Acc a) { return display(a.uuid(), a.name()); }
    public String aliasOf(UUID u) { return alias.get(u); }
    public Map<UUID, String> all() { return Collections.unmodifiableMap(alias); }
    public Collection<String> aliasNames() { return alias.values(); }

    /** 별칭 → 실제 계정(UUID). 별칭이 없으면 실제 닉네임으로 조회 */
    public Econ.Acc findAcc(String input) {
        if (input == null) return null;
        UUID u = byLower.get(input.toLowerCase());
        if (u != null) { Econ.Acc a = pl.econ.findByUuid(u); if (a != null) return a; }
        return pl.econ.find(input);
    }

    public Player online(String input) {
        Econ.Acc a = findAcc(input);
        return a != null ? Bukkit.getPlayer(a.uuid()) : Bukkit.getPlayerExact(input);
    }

    /** 오류 메시지 또는 null */
    public String set(Econ.Acc target, String al, String by) {
        if (!Parse.validAlias(al)) return "별칭은 1~16자의 한글/영문/숫자/_ 만 사용할 수 있습니다.";
        String low = al.toLowerCase();
        UUID owner = byLower.get(low);
        if (owner != null && !owner.equals(target.uuid())) return "이미 다른 플레이어가 사용 중인 별칭입니다.";
        Econ.Acc real = pl.econ.find(al);
        if (real != null) return real.uuid().equals(target.uuid()) ? "실제 닉네임과 같은 별칭은 설정할 수 없습니다." : "다른 플레이어의 실제 닉네임과 같은 별칭은 사용할 수 없습니다.";
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO aliases(uuid,alias,alias_lower,set_by,ts) VALUES(?,?,?,?,?) ON CONFLICT(uuid) DO UPDATE SET alias=excluded.alias, alias_lower=excluded.alias_lower, set_by=excluded.set_by, ts=excluded.ts")) {
                    ps.setString(1, target.uuid().toString()); ps.setString(2, al); ps.setString(3, low); ps.setString(4, by); ps.setLong(5, System.currentTimeMillis());
                    ps.executeUpdate();
                }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.WARNING, "별칭 설정 실패", e); return "별칭을 저장하지 못했습니다. (중복일 수 있습니다)"; }
        String old = alias.put(target.uuid(), al);
        if (old != null) byLower.remove(old.toLowerCase());
        byLower.put(low, target.uuid());
        return null;
    }

    public String remove(UUID u) {
        if (!alias.containsKey(u)) return "별칭이 설정되어 있지 않습니다.";
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM aliases WHERE uuid=?")) { ps.setString(1, u.toString()); ps.executeUpdate(); }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "별칭 삭제 실패", e); return "오류가 발생했습니다."; }
        String old = alias.remove(u);
        if (old != null) byLower.remove(old.toLowerCase());
        return null;
    }
}
