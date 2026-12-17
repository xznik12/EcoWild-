package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scheduler.BukkitTask;

import java.util.*;

/** 유저 간 TPA. 요청(바뀌는 상태) → 수락 → 3초 정지 대기 → 이동 */
public final class Tpa implements Listener {
    private record Req(UUID sender, UUID target, long expire, long created) { }

    private final EcoWild pl;
    private final Map<UUID, Req> bySender = new HashMap<>();
    private final Map<UUID, BukkitTask> waiting = new HashMap<>();   // 보낸 사람 UUID → 카운트다운

    public Tpa(EcoWild pl) { this.pl = pl; }

    private int expireSec() { return Math.max(5, pl.getConfig().getInt("tpa.expire-seconds", 60)); }
    private int waitSec() { return Math.max(1, pl.getConfig().getInt("tpa.wait-seconds", 3)); }

    public void request(Player s, String name) {
        Player t = pl.names.online(name);
        if (t == null) { Txt.err(s, "접속 중인 플레이어를 찾을 수 없습니다. (오프라인이거나 존재하지 않음)"); return; }
        if (t.getUniqueId().equals(s.getUniqueId())) { Txt.err(s, "자기 자신에게는 요청할 수 없습니다."); return; }
        if (waiting.containsKey(s.getUniqueId())) { Txt.err(s, "이미 순간이동 대기 중입니다."); return; }
        Req old = bySender.get(s.getUniqueId());
        if (old != null && old.expire() > System.currentTimeMillis()) { Txt.err(s, "이미 보낸 요청이 있습니다. /tpacancel 로 취소 후 다시 요청하세요."); return; }
        Req r = new Req(s.getUniqueId(), t.getUniqueId(), System.currentTimeMillis() + expireSec() * 1000L, System.currentTimeMillis());
        bySender.put(s.getUniqueId(), r);
        Txt.ok(s, pl.names.display(t) + "님에게 순간이동 요청을 보냈습니다. (" + expireSec() + "초 안에 수락 필요, 취소: /tpacancel)");
        Txt.info(t, "&e" + pl.names.display(s) + "&f님이 당신에게 순간이동을 요청했습니다. 수락: &a/tpaccept &f거절: &c/tpdeny &7(" + expireSec() + "초)");
        Bukkit.getScheduler().runTaskLater(pl, () -> {
            if (bySender.get(r.sender()) == r) {
                bySender.remove(r.sender());
                Player a = Bukkit.getPlayer(r.sender()), b = Bukkit.getPlayer(r.target());
                if (a != null) Txt.info(a, "순간이동 요청이 만료되었습니다.");
                if (b != null) Txt.info(b, "받은 순간이동 요청이 만료되었습니다.");
            }
        }, expireSec() * 20L);
    }

    private Req latestFor(UUID target) {
        long now = System.currentTimeMillis();
        Req best = null;
        for (Req r : bySender.values()) if (r.target().equals(target) && r.expire() > now && (best == null || r.created() > best.created())) best = r;
        return best;
    }

    public void accept(Player t) {
        Req r = latestFor(t.getUniqueId());
        if (r == null) { Txt.err(t, "수락할 수 있는 순간이동 요청이 없습니다."); return; }
        bySender.remove(r.sender());   // 먼저 제거 → 같은 요청의 중복 수락 불가
        Player s = Bukkit.getPlayer(r.sender());
        if (s == null) { Txt.err(t, "요청한 플레이어가 접속 중이 아닙니다."); return; }
        if (waiting.containsKey(s.getUniqueId())) { Txt.err(t, "상대가 이미 순간이동 대기 중입니다."); return; }
        final int total = waitSec();
        Txt.ok(t, pl.names.display(s) + "님의 요청을 수락했습니다.");
        Txt.info(s, "&a" + pl.names.display(t) + "&f님이 수락했습니다. &e" + total + "초 동안 움직이지 마세요! (이동/피해 시 취소)");
        final int[] left = {total};
        BukkitTask task = Bukkit.getScheduler().runTaskTimer(pl, () -> {
            Player ss = Bukkit.getPlayer(r.sender()), tt = Bukkit.getPlayer(r.target());
            if (ss == null) { stop(r.sender()); return; }
            if (tt == null) { stop(r.sender()); Txt.err(ss, "상대가 접속을 종료하여 순간이동이 취소되었습니다."); return; }
            left[0]--;
            if (left[0] <= 0) {
                stop(r.sender());
                ss.teleport(tt.getLocation());
                Txt.ok(ss, pl.names.display(tt) + "님에게 순간이동했습니다.");
                Txt.info(tt, pl.names.display(ss) + "님이 순간이동해 왔습니다.");
            } else Txt.info(ss, "&e" + left[0] + "초...");
        }, 20L, 20L);
        waiting.put(s.getUniqueId(), task);
    }

    private void stop(UUID sender) { BukkitTask t = waiting.remove(sender); if (t != null) t.cancel(); }

    private void cancelWait(UUID sender, String reason) {
        if (!waiting.containsKey(sender)) return;
        stop(sender);
        Player p = Bukkit.getPlayer(sender);
        if (p != null) Txt.err(p, "순간이동이 취소되었습니다. (" + reason + ")");
    }

    public void deny(Player t) {
        Req r = latestFor(t.getUniqueId());
        if (r == null) { Txt.err(t, "거절할 요청이 없습니다."); return; }
        bySender.remove(r.sender());
        Txt.ok(t, "요청을 거절했습니다.");
        Player s = Bukkit.getPlayer(r.sender());
        if (s != null) Txt.err(s, pl.names.display(t) + "님이 순간이동 요청을 거절했습니다.");
    }

    public void cancel(Player s) {
        Req r = bySender.remove(s.getUniqueId());
        boolean w = waiting.containsKey(s.getUniqueId());
        if (w) stop(s.getUniqueId());
        if (r == null && !w) { Txt.err(s, "취소할 요청이 없습니다."); return; }
        Txt.ok(s, "순간이동 요청을 취소했습니다.");
        if (r != null) { Player t = Bukkit.getPlayer(r.target()); if (t != null) Txt.info(t, pl.names.display(s) + "님이 요청을 취소했습니다."); }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (waiting.isEmpty() || !e.hasChangedPosition()) return;
        if (waiting.containsKey(e.getPlayer().getUniqueId())) cancelWait(e.getPlayer().getUniqueId(), "움직임 감지");
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (waiting.isEmpty() || !(e.getEntity() instanceof Player p)) return;
        if (waiting.containsKey(p.getUniqueId())) cancelWait(p.getUniqueId(), "피해를 입음");
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        stop(u);
        Req mine = bySender.remove(u);
        if (mine != null) { Player t = Bukkit.getPlayer(mine.target()); if (t != null) Txt.info(t, pl.names.display(e.getPlayer()) + "님이 접속을 종료하여 요청이 취소되었습니다."); }
        Iterator<Req> it = bySender.values().iterator();
        while (it.hasNext()) {
            Req r = it.next();
            if (r.target().equals(u)) { it.remove(); Player s = Bukkit.getPlayer(r.sender()); if (s != null) Txt.info(s, "상대가 접속을 종료하여 요청이 취소되었습니다."); }
        }
        for (UUID s : new ArrayList<>(waiting.keySet())) {
            // 수락 후 대기 중인 보낸 사람의 목적지 플레이어가 나가면 타이머가 다음 틱에 취소 처리
        }
    }

    public void shutdown() { for (BukkitTask t : waiting.values()) t.cancel(); waiting.clear(); bySender.clear(); }
}
