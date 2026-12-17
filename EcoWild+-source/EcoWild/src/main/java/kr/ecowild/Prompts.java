package kr.ecowild;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/** 채팅창 숫자/텍스트 입력 (모루 GUI 라이브러리 없이 안정적으로 동작하는 입력 방식) */
public final class Prompts implements Listener {
    private record Prompt(Consumer<String> cb, long expire) { }

    private final EcoWild pl;
    private final Map<UUID, Prompt> map = new ConcurrentHashMap<>();

    public Prompts(EcoWild pl) { this.pl = pl; }

    public void ask(Player p, String message, Consumer<String> cb) {
        map.put(p.getUniqueId(), new Prompt(cb, System.currentTimeMillis() + 60_000));
        p.closeInventory();
        Txt.info(p, message);
        Txt.info(p, "&7채팅창에 입력하세요. (취소: &f취소&7 입력, 60초 후 자동 취소)");
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncChatEvent e) {
        Prompt pr = map.remove(e.getPlayer().getUniqueId());
        if (pr == null) return;
        e.setCancelled(true);
        String msg = PlainTextComponentSerializer.plainText().serialize(e.message()).trim();
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTask(pl, () -> {
            if (System.currentTimeMillis() > pr.expire()) { Txt.err(p, "입력 시간이 지나 취소되었습니다."); return; }
            if (msg.equals("취소") || msg.equalsIgnoreCase("cancel")) { Txt.info(p, "입력을 취소했습니다."); pr.cb().accept(null); return; }
            try { pr.cb().accept(msg); } catch (Exception ex) { pl.getLogger().warning("입력 처리 오류: " + ex); Txt.err(p, "오류가 발생했습니다."); }
        });
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) { map.remove(e.getPlayer().getUniqueId()); }
}
