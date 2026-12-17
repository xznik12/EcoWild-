package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;

import java.util.Map;

public final class Inv {
    private Inv() { }

    public static boolean canFit(PlayerInventory inv, ItemStack proto, int qty) {
        int max = proto.getMaxStackSize();
        long space = 0;
        for (ItemStack s : inv.getStorageContents()) {
            if (s == null || s.getType().isAir()) space += max;
            else if (s.isSimilar(proto)) space += Math.max(0, max - s.getAmount());
            if (space >= qty) return true;
        }
        return space >= qty;
    }

    /** 공간은 미리 확인되어야 한다. 그래도 넘치면 발밑에 떨어뜨려 아이템이 사라지지 않게 한다. */
    public static void give(Player p, ItemStack proto, int qty) {
        int max = proto.getMaxStackSize();
        while (qty > 0) {
            int n = Math.min(max, qty);
            ItemStack s = proto.clone();
            s.setAmount(n);
            Map<Integer, ItemStack> left = p.getInventory().addItem(s);
            for (ItemStack l : left.values()) p.getWorld().dropItem(p.getLocation(), l);
            qty -= n;
        }
    }

    public static int count(PlayerInventory inv, Material m) {
        int n = 0;
        for (ItemStack s : inv.getStorageContents())
            if (s != null && s.getType() == m && !s.hasItemMeta()) n += s.getAmount();
        return n;
    }

    public static void remove(PlayerInventory inv, Material m, int n) {
        ItemStack[] c = inv.getStorageContents();
        for (int i = 0; i < c.length && n > 0; i++) {
            ItemStack s = c[i];
            if (s == null || s.getType() != m || s.hasItemMeta()) continue;
            int t = Math.min(n, s.getAmount());
            if (t == s.getAmount()) c[i] = null; else s.setAmount(s.getAmount() - t);
            n -= t;
        }
        inv.setStorageContents(c);
    }

    public static int countSimilar(PlayerInventory inv, ItemStack proto) {
        int n = 0;
        for (ItemStack s : inv.getStorageContents()) if (s != null && s.isSimilar(proto)) n += s.getAmount();
        return n;
    }

    public static void removeSimilar(PlayerInventory inv, ItemStack proto, int n) {
        ItemStack[] c = inv.getStorageContents();
        for (int i = 0; i < c.length && n > 0; i++) {
            ItemStack s = c[i];
            if (s == null || !s.isSimilar(proto)) continue;
            int t = Math.min(n, s.getAmount());
            if (t == s.getAmount()) c[i] = null; else s.setAmount(s.getAmount() - t);
            n -= t;
        }
        inv.setStorageContents(c);
    }
}
