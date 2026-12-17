package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

public final class Homes {
    public record Home(String name, String world, double x, double y, double z, float yaw, float pitch) { }

    private final EcoWild pl;
    public Homes(EcoWild pl) { this.pl = pl; }

    public int maxHomes() { return Math.max(1, pl.getConfig().getInt("home.max-homes", 1)); }

    public List<Home> list(UUID u) {
        try {
            return pl.db.tx(c -> {
                List<Home> l = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT name,world,x,y,z,yaw,pitch FROM homes WHERE uuid=? ORDER BY created, name")) {
                    ps.setString(1, u.toString());
                    try (ResultSet r = ps.executeQuery()) {
                        while (r.next()) l.add(new Home(r.getString(1), r.getString(2), r.getDouble(3), r.getDouble(4), r.getDouble(5), (float) r.getDouble(6), (float) r.getDouble(7)));
                    }
                }
                return l;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "홈 조회 실패", e); return List.of(); }
    }

    /** 오류 메시지 또는 null */
    public String set(Player p, String name) {
        if (p.getWorld().getEnvironment() != World.Environment.NORMAL) return "홈은 오버월드에서만 설정할 수 있습니다. (네더/엔더 불가)";
        if (!name.matches("^[\\p{L}\\p{N}_]{1,16}$")) return "홈 이름은 1~16자의 한글/영문/숫자/_ 만 사용할 수 있습니다.";
        Location l = p.getLocation();
        List<Home> cur = list(p.getUniqueId());
        boolean exists = cur.stream().anyMatch(h -> h.name().equalsIgnoreCase(name));
        if (!exists && cur.size() >= maxHomes()) return "설정 가능한 홈 개수(" + maxHomes() + "개)를 초과했습니다. 기존 홈을 삭제하거나 같은 이름으로 덮어쓰세요.";
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO homes(uuid,name,world,x,y,z,yaw,pitch,created) VALUES(?,?,?,?,?,?,?,?,?) ON CONFLICT(uuid,name) DO UPDATE SET world=excluded.world,x=excluded.x,y=excluded.y,z=excluded.z,yaw=excluded.yaw,pitch=excluded.pitch")) {
                    ps.setString(1, p.getUniqueId().toString()); ps.setString(2, name); ps.setString(3, l.getWorld().getName());
                    ps.setDouble(4, l.getX()); ps.setDouble(5, l.getY()); ps.setDouble(6, l.getZ()); ps.setDouble(7, l.getYaw()); ps.setDouble(8, l.getPitch());
                    ps.setLong(9, System.currentTimeMillis());
                    ps.executeUpdate();
                }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "홈 저장 실패", e); return "오류가 발생했습니다."; }
        return null;
    }

    public String delete(UUID u, String name) {
        try {
            int n = pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM homes WHERE uuid=? AND lower(name)=lower(?)")) {
                    ps.setString(1, u.toString()); ps.setString(2, name); return ps.executeUpdate();
                }
            });
            return n == 0 ? "해당 이름의 홈이 없습니다." : null;
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "홈 삭제 실패", e); return "오류가 발생했습니다."; }
    }

    /** 어느 차원에서든 이동 가능(오버월드에 저장된 홈). 안전하지 않으면 주변 안전 위치를 찾고, 없으면 거부 */
    public void go(Player p, Home h) {
        World w = Bukkit.getWorld(h.world());
        if (w == null) { Txt.err(p, "홈이 있는 월드('" + h.world() + "')를 찾을 수 없습니다. 홈을 다시 설정해 주세요."); return; }
        Location target = Safe.near(new Location(w, h.x(), h.y(), h.z(), h.yaw(), h.pitch()));
        if (target == null) { Txt.err(p, "홈 위치가 안전하지 않아 이동할 수 없습니다. (막힘/용암/낙하 위험) 홈을 다시 설정해 주세요."); return; }
        p.teleport(target);
        Txt.ok(p, "홈 '" + h.name() + "' 으로 이동했습니다.");
    }
}
