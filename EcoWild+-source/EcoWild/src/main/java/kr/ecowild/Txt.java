package kr.ecowild;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class Txt {
    private static final LegacyComponentSerializer L = LegacyComponentSerializer.legacyAmpersand();
    public static ZoneId ZONE = ZoneId.of("Asia/Seoul");

    private Txt() { }

    public static Component c(String s) { return L.deserialize(s).decoration(TextDecoration.ITALIC, false); }
    public static String plain(Component c) { return c == null ? "" : PlainTextComponentSerializer.plainText().serialize(c); }
    public static String money(long v) { return String.format(Locale.US, "%,d원", v); }
    public static String num(long v) { return String.format(Locale.US, "%,d", v); }

    public static void ok(CommandSender s, String m) { s.sendMessage(L.deserialize("&a[경제] &f" + m)); }
    public static void err(CommandSender s, String m) { s.sendMessage(L.deserialize("&c[경제] &f" + m)); }
    public static void info(CommandSender s, String m) { s.sendMessage(L.deserialize("&e[경제] &f" + m)); }
    public static void raw(CommandSender s, String m) { s.sendMessage(L.deserialize(m)); }

    public static ItemStack icon(Material m, String name, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta im = it.getItemMeta();
        im.displayName(c(name));
        if (lore.length > 0) {
            List<Component> l = new ArrayList<>();
            for (String s : lore) l.add(c(s));
            im.lore(l);
        }
        it.setItemMeta(im);
        return it;
    }

    public static String time(long ms) {
        return DateTimeFormatter.ofPattern("MM-dd HH:mm").format(Instant.ofEpochMilli(ms).atZone(ZONE));
    }

    public static long today() { return LocalDate.now(ZONE).toEpochDay(); }
}
