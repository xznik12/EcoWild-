package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.logging.Level;

public final class LandManager {
    public record Land(String world, int cx, int cz, UUID owner, String ownerName, long boughtAt, long price) { }

    private final EcoWild pl;
    private final Map<String, Map<Long, Land>> byWorld = new HashMap<>();
    private final Map<UUID, Set<UUID>> trust = new HashMap<>();
    private final Map<UUID, Integer> counts = new HashMap<>();
    private final Map<UUID, Long> borderUntil = new HashMap<>();
    private final Map<UUID, Long> msgCooldown = new HashMap<>();
    private BukkitTask borderTask;

    public LandManager(EcoWild pl) { this.pl = pl; }

    private FileConfiguration cfg() { return pl.landCfg(); }
    private static long pack(int x, int z) { return ((long) x << 32) | (z & 0xffffffffL); }

    // ---------- 로드 ----------
    public void load() {
        byWorld.clear(); trust.clear(); counts.clear();
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT world,cx,cz,owner_uuid,owner_name,bought_at,price FROM lands");
                     ResultSet r = ps.executeQuery()) {
                    while (r.next()) put(new Land(r.getString(1), r.getInt(2), r.getInt(3), UUID.fromString(r.getString(4)), r.getString(5), r.getLong(6), r.getLong(7)));
                }
                try (PreparedStatement ps = c.prepareStatement("SELECT owner_uuid,friend_uuid FROM land_trust");
                     ResultSet r = ps.executeQuery()) {
                    while (r.next()) trust.computeIfAbsent(UUID.fromString(r.getString(1)), k -> new HashSet<>()).add(UUID.fromString(r.getString(2)));
                }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "토지 로드 실패", e); }
        int n = 0; for (Map<Long, Land> m : byWorld.values()) n += m.size();
        pl.getLogger().info("[토지] " + n + "개 청크 로드");
        startBorderTask();
    }

    private void put(Land l) {
        byWorld.computeIfAbsent(l.world(), k -> new HashMap<>()).put(pack(l.cx(), l.cz()), l);
        counts.merge(l.owner(), 1, Integer::sum);
    }
    private void drop(Land l) {
        Map<Long, Land> m = byWorld.get(l.world());
        if (m != null) m.remove(pack(l.cx(), l.cz()));
        counts.merge(l.owner(), -1, Integer::sum);
    }

    // ---------- 조회 ----------
    public Land at(String world, int cx, int cz) {
        Map<Long, Land> m = byWorld.get(world);
        return m == null ? null : m.get(pack(cx, cz));
    }
    public Land at(Block b) { return at(b.getWorld().getName(), b.getX() >> 4, b.getZ() >> 4); }
    public Land at(Location l) { return at(l.getWorld().getName(), l.getBlockX() >> 4, l.getBlockZ() >> 4); }
    public int count(UUID u) { return counts.getOrDefault(u, 0); }
    public boolean isTrusted(UUID owner, UUID who) { Set<UUID> s = trust.get(owner); return s != null && s.contains(who); }

    public boolean disabledWorld(String w) { return cfg().getStringList("disabled-worlds").contains(w); }

    public long priceFor(int owned) {
        long base = cfg().getLong("price.base", 10000), inc = cfg().getLong("price.increment", 2500), max = cfg().getLong("price.max", 100000);
        return Math.min(base + inc * owned, max);
    }

    public boolean canAccess(Player p, Block b) {
        if (p.hasPermission("ecowild.land.bypass")) return true;
        Land l = at(b);
        if (l == null) return !cfg().getBoolean("protect-unclaimed", false);
        return l.owner().equals(p.getUniqueId()) || isTrusted(l.owner(), p.getUniqueId());
    }

    public void notifyDenied(Player p, Block b) {
        long now = System.currentTimeMillis();
        Long last = msgCooldown.get(p.getUniqueId());
        if (last != null && now - last < 1500) return;
        msgCooldown.put(p.getUniqueId(), now);
        Land l = at(b);
        Txt.err(p, l == null ? "이 지역은 땅을 구매한 뒤 이용할 수 있습니다." : "이 땅은 " + pl.names.display(l.owner(), l.ownerName()) + "님의 소유입니다.");
    }

    // ---------- 구매 / 판매 ----------
    public void buy(Player p) {
        Location loc = p.getLocation();
        buy(p, loc.getWorld().getName(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4);
    }

    public void buy(Player p, String w, int cx, int cz) {
        if (disabledWorld(w)) { Txt.err(p, "이 월드에서는 땅을 구매할 수 없습니다."); return; }
        Land ex = at(w, cx, cz);
        if (ex != null) { Txt.err(p, ex.owner().equals(p.getUniqueId()) ? "이미 내 땅입니다." : "이미 " + pl.names.display(ex.owner(), ex.ownerName()) + "님의 땅입니다."); return; }
        int owned = count(p.getUniqueId());
        if (owned >= cfg().getInt("limits.max-chunks-per-player", 30) && !p.hasPermission("ecowild.land.unlimited")) {
            Txt.err(p, "보유 가능한 최대 청크 수에 도달했습니다."); return;
        }
        final long price = priceFor(owned);
        final long now = System.currentTimeMillis();
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT 1 FROM lands WHERE world=? AND cx=? AND cz=?")) {
                    ps.setString(1, w); ps.setInt(2, cx); ps.setInt(3, cz);
                    try (ResultSet r = ps.executeQuery()) { if (r.next()) throw new Db.Abort("TAKEN"); }
                }
                if (!Econ.sub(c, p.getUniqueId(), price)) throw new Db.Abort("NOFUNDS");
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO lands(world,cx,cz,owner_uuid,owner_name,bought_at,price) VALUES(?,?,?,?,?,?,?)")) {
                    ps.setString(1, w); ps.setInt(2, cx); ps.setInt(3, cz); ps.setString(4, p.getUniqueId().toString());
                    ps.setString(5, p.getName()); ps.setLong(6, now); ps.setLong(7, price);
                    ps.executeUpdate();
                }
                landLog(c, "BUY", w, cx, cz, p.getUniqueId(), p.getName(), price);
                Econ.log(c, "LAND_BUY", p.getUniqueId(), null, price, w + " " + cx + "," + cz);
                return null;
            });
        } catch (Db.Abort a) {
            Txt.err(p, a.code.equals("TAKEN") ? "이미 소유자가 있는 땅입니다." : "잔액이 부족합니다. 필요: " + Txt.money(price)); return;
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "토지 구매 실패", e); Txt.err(p, "오류가 발생했습니다."); return;
        }
        put(new Land(w, cx, cz, p.getUniqueId(), p.getName(), now, price));
        Txt.ok(p, "청크(" + cx + ", " + cz + ")를 " + Txt.money(price) + "에 구매했습니다.");
    }

    public void sell(Player p) {
        Location loc = p.getLocation();
        sell(p, loc.getWorld().getName(), loc.getBlockX() >> 4, loc.getBlockZ() >> 4);
    }

    public void sell(Player p, String w, int cx, int cz) {
        Land l = at(w, cx, cz);
        if (l == null) { Txt.err(p, "주인 없는 땅입니다."); return; }
        if (!l.owner().equals(p.getUniqueId())) { Txt.err(p, "내 땅이 아닙니다."); return; }
        long refund = l.price() * cfg().getInt("sell-refund-percent", 50) / 100;
        String err = release(l, refund, p.getUniqueId(), p.getName(), "SELL");
        if (err != null) { Txt.err(p, err); return; }
        Txt.ok(p, "땅을 반환하고 " + Txt.money(refund) + "을 돌려받았습니다.");
    }

    /** 토지 해제 (환불 포함). 오류 메시지 또는 null */
    private String release(Land l, long refund, UUID actor, String actorName, String type) {
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM lands WHERE world=? AND cx=? AND cz=? AND owner_uuid=?")) {
                    ps.setString(1, l.world()); ps.setInt(2, l.cx()); ps.setInt(3, l.cz()); ps.setString(4, l.owner().toString());
                    if (ps.executeUpdate() != 1) throw new Db.Abort("GONE");
                }
                if (refund > 0 && !Econ.add(c, l.owner(), refund)) throw new Db.Abort("MAX");
                landLog(c, type, l.world(), l.cx(), l.cz(), actor, actorName, refund);
                if (refund > 0) Econ.log(c, "LAND_REFUND", null, l.owner(), refund, l.world() + " " + l.cx() + "," + l.cz());
                return null;
            });
        } catch (Db.Abort a) {
            return a.code.equals("MAX") ? "소유자의 보유 한도를 초과해 환불할 수 없습니다." : "이미 처리된 토지입니다.";
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "토지 해제 실패", e); return "오류가 발생했습니다."; }
        drop(l);
        return null;
    }

    private static void landLog(java.sql.Connection c, String type, String w, int cx, int cz, UUID u, String name, long amt) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO land_log(ts,type,world,cx,cz,uuid,name,amount) VALUES(?,?,?,?,?,?,?,?)")) {
            ps.setLong(1, System.currentTimeMillis()); ps.setString(2, type); ps.setString(3, w); ps.setInt(4, cx); ps.setInt(5, cz);
            ps.setString(6, u == null ? null : u.toString()); ps.setString(7, name); ps.setLong(8, amt);
            ps.executeUpdate();
        }
    }

    // ---------- 관리자 ----------
    public String adminRevoke(Location loc, boolean refund) {
        Land l = at(loc);
        if (l == null) return "이 위치는 주인 없는 땅입니다.";
        long r = refund ? l.price() * cfg().getInt("sell-refund-percent", 50) / 100 : 0;
        return release(l, r, null, "ADMIN", "ADMIN_REVOKE");
    }

    public String adminSetOwner(Location loc, UUID newOwner, String newName) {
        Land l = at(loc);
        if (l == null) return "이 위치는 주인 없는 땅입니다.";
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("UPDATE lands SET owner_uuid=?, owner_name=? WHERE world=? AND cx=? AND cz=?")) {
                    ps.setString(1, newOwner.toString()); ps.setString(2, newName); ps.setString(3, l.world()); ps.setInt(4, l.cx()); ps.setInt(5, l.cz());
                    ps.executeUpdate();
                }
                landLog(c, "ADMIN_SETOWNER", l.world(), l.cx(), l.cz(), newOwner, newName, 0);
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "소유권 변경 실패", e); return "오류가 발생했습니다."; }
        drop(l);
        put(new Land(l.world(), l.cx(), l.cz(), newOwner, newName, l.boughtAt(), l.price()));
        return null;
    }

    public List<Land> landsOf(UUID u) {
        List<Land> l = new ArrayList<>();
        for (Map<Long, Land> m : byWorld.values()) for (Land x : m.values()) if (x.owner().equals(u)) l.add(x);
        l.sort(Comparator.comparingLong(Land::boughtAt));
        return l;
    }

    public void reloadFromDb() { load(); }

    // ---------- 친구(허용) ----------
    public String addTrust(UUID owner, UUID friend, String friendName) {
        if (owner.equals(friend)) return "자기 자신은 추가할 수 없습니다.";
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO land_trust(owner_uuid,friend_uuid,friend_name) VALUES(?,?,?)")) {
                    ps.setString(1, owner.toString()); ps.setString(2, friend.toString()); ps.setString(3, friendName); ps.executeUpdate();
                }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "친구 추가 실패", e); return "오류가 발생했습니다."; }
        trust.computeIfAbsent(owner, k -> new HashSet<>()).add(friend);
        return null;
    }
    public String removeTrust(UUID owner, UUID friend) {
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM land_trust WHERE owner_uuid=? AND friend_uuid=?")) {
                    ps.setString(1, owner.toString()); ps.setString(2, friend.toString()); ps.executeUpdate();
                }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "친구 삭제 실패", e); return "오류가 발생했습니다."; }
        Set<UUID> s = trust.get(owner); if (s != null) s.remove(friend);
        return null;
    }
    public List<String> trustNames(UUID owner) {
        List<String> names = new ArrayList<>();
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("SELECT friend_name FROM land_trust WHERE owner_uuid=?")) {
                    ps.setString(1, owner.toString());
                    try (ResultSet r = ps.executeQuery()) { while (r.next()) names.add(r.getString(1)); }
                }
                return null;
            });
        } catch (Exception ignore) { }
        return names;
    }

    // ---------- 경계 시각화 (플레이어 개인에게만, 1초 주기, 제한 시간 후 자동 종료) ----------
    public boolean toggleBorder(Player p) {
        if (borderUntil.remove(p.getUniqueId()) != null) return false;
        borderUntil.put(p.getUniqueId(), System.currentTimeMillis() + cfg().getInt("border.duration-seconds", 60) * 1000L);
        return true;
    }
    public void stopBorder(UUID u) { borderUntil.remove(u); msgCooldown.remove(u); }

    public void stopTasks() { if (borderTask != null) { borderTask.cancel(); borderTask = null; } }

    private void startBorderTask() {
        stopTasks();
        borderTask = Bukkit.getScheduler().runTaskTimer(pl, () -> {
            if (borderUntil.isEmpty()) return;
            long now = System.currentTimeMillis();
            Iterator<Map.Entry<UUID, Long>> it = borderUntil.entrySet().iterator();
            while (it.hasNext()) {
                Map.Entry<UUID, Long> en = it.next();
                Player p = Bukkit.getPlayer(en.getKey());
                if (p == null || now > en.getValue()) { it.remove(); continue; }
                draw(p);
            }
        }, 20L, 20L);
    }

    private void draw(Player p) {
        Location pl0 = p.getLocation();
        String w = pl0.getWorld().getName();
        int pcx = pl0.getBlockX() >> 4, pcz = pl0.getBlockZ() >> 4;
        double y = pl0.getY() + 1.0;
        Particle.DustOptions own = new Particle.DustOptions(Color.fromRGB(60, 255, 60), 1.4f);
        Particle.DustOptions friend = new Particle.DustOptions(Color.fromRGB(255, 220, 40), 1.4f);
        Particle.DustOptions other = new Particle.DustOptions(Color.fromRGB(255, 50, 50), 1.4f);
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                Land l = at(w, pcx + dx, pcz + dz);
                if (l == null) continue;
                Particle.DustOptions col = l.owner().equals(p.getUniqueId()) ? own : isTrusted(l.owner(), p.getUniqueId()) ? friend : other;
                int x0 = l.cx() << 4, z0 = l.cz() << 4;
                for (int i = 0; i <= 16; i += 2) {
                    if (differs(w, l, -1, 0)) spawn(p, x0, y, z0 + i, col);
                    if (differs(w, l, 1, 0)) spawn(p, x0 + 16, y, z0 + i, col);
                    if (differs(w, l, 0, -1)) spawn(p, x0 + i, y, z0, col);
                    if (differs(w, l, 0, 1)) spawn(p, x0 + i, y, z0 + 16, col);
                }
            }
        }
    }
    private boolean differs(String w, Land l, int dx, int dz) {
        Land n = at(w, l.cx() + dx, l.cz() + dz);
        return n == null || !n.owner().equals(l.owner());
    }
    private void spawn(Player p, double x, double y, double z, Particle.DustOptions c) {
        p.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, c);
    }
}
