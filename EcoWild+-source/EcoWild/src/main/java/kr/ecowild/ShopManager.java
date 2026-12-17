package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.io.IOException;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.logging.Level;

/**
 * 상점 데이터의 유일한 원본. /상점, /모두판매, 관리자 GUI 모두 이 클래스의 Product 객체를 직접 읽으므로
 * 가격 수정은 즉시 모든 곳에 반영된다. 변경 시마다 shop.yml 에 저장된다.
 */
public final class ShopManager {
    public static final class Product {
        public final Material mat;
        public final String key;          // 일반 아이템: 재료 이름(기존 shop.yml / shop_sold 와 호환), 커스텀: CUSTOM_n
        public ItemStack template;        // null 이면 일반 아이템. 커스텀(이름/설명/인챈트/내구도 등)은 전체 보존
        public long buy, sell;
        public int limit;
        public int page, slot;            // page 1부터, slot 0~44
        Product(Material m, String key, ItemStack t) { this.mat = m; this.key = key; this.template = t; }

        public ItemStack stack() { return template != null ? template.clone() : new ItemStack(mat); }
        public String label() {
            if (template != null && template.hasItemMeta() && template.getItemMeta().hasDisplayName())
                return Txt.plain(template.getItemMeta().displayName());
            return mat.name();
        }
    }

    public static final class Category {
        public final String id;
        public String name;
        public Material icon;
        public int pages = 1;
        public final List<Product> items = new ArrayList<>();
        Category(String id, String name, Material icon) { this.id = id; this.name = name; this.icon = icon; }
    }

    private final EcoWild pl;
    private final LinkedHashMap<String, Category> cats = new LinkedHashMap<>();

    public ShopManager(EcoWild pl) { this.pl = pl; }

    public Collection<Category> categories() { return cats.values(); }
    public Category category(String id) { return id == null ? null : cats.get(id.toLowerCase()); }
    public long maxPrice() { return pl.getConfig().getLong("shop.max-price", 1_000_000_000L); }

    public Product product(Category c, Material m) {
        for (Product p : c.items) if (p.template == null && p.mat == m) return p;
        return null;
    }

    /** 판매 가능한 상점 상품 찾기 (/상점 과 /모두판매 가 같은 데이터를 사용) */
    public Product matchSell(ItemStack s) {
        if (s == null || s.getType().isAir()) return null;
        for (Category c : cats.values())
            for (Product p : c.items) {
                if (p.sell < 0) continue;
                if (p.template == null) { if (p.mat == s.getType() && !s.hasItemMeta()) return p; }
                else if (p.template.isSimilar(s)) return p;
            }
        return null;
    }

    // ---------- 불러오기 / 저장 ----------
    public void load() {
        cats.clear();
        File f = new File(pl.getDataFolder(), "shop.yml");
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        int defLimit = pl.getConfig().getInt("shop.default-daily-limit", 256);
        double ratio = pl.getConfig().getDouble("shop.max-sell-ratio", 0.6);
        ConfigurationSection cs = y.getConfigurationSection("categories");
        if (cs != null) {
            for (String id : cs.getKeys(false)) {
                ConfigurationSection c = cs.getConfigurationSection(id);
                if (c == null) continue;
                Material icon = Material.matchMaterial(c.getString("icon", "CHEST"));
                Category cat = new Category(id.toLowerCase(), c.getString("name", id), icon == null ? Material.CHEST : icon);
                cat.pages = Math.max(1, c.getInt("pages", 1));
                ConfigurationSection is = c.getConfigurationSection("items");
                if (is != null) {
                    for (String key : is.getKeys(false)) {
                        ConfigurationSection s = is.getConfigurationSection(key);
                        if (s == null) continue;
                        Product p;
                        String enc = s.getString("item");
                        if (enc != null) {
                            try {
                                ItemStack t = ItemStack.deserializeBytes(Base64.getDecoder().decode(enc));
                                t.setAmount(1);
                                p = new Product(t.getType(), key, t);
                            } catch (Exception ex) { pl.getLogger().warning("[상점] 손상된 커스텀 아이템 무시: " + id + "/" + key); continue; }
                        } else {
                            Material m = Material.matchMaterial(key);
                            if (m == null || !m.isItem() || m.isAir()) { pl.getLogger().warning("[상점] 알 수 없는 아이템 무시: " + id + "/" + key); continue; }
                            p = new Product(m, m.name(), null);
                        }
                        p.buy = s.getLong("buy", -1);
                        p.sell = s.getLong("sell", -1);
                        p.limit = s.getInt("limit", defLimit);
                        p.page = s.getInt("page", 0);
                        p.slot = s.getInt("slot", -1);
                        if (p.buy >= 0 && p.sell > (long) Math.floor(p.buy * ratio)) {
                            long fixed = (long) Math.floor(p.buy * ratio);
                            pl.getLogger().warning("[상점] " + p.key + " 판매가가 구매가 대비 너무 높아 " + fixed + "원으로 조정됨 (max-sell-ratio)");
                            p.sell = fixed;
                        }
                        cat.items.add(p);
                    }
                }
                cats.put(cat.id, cat);
            }
        }
        for (Category c : cats.values()) layout(c);
        pl.getLogger().info("[상점] 카테고리 " + cats.size() + "개 로드");
    }

    private void layout(Category c) {
        Set<Integer> used = new HashSet<>();
        for (Product p : c.items) {
            boolean ok = p.page > 0 && p.slot >= 0 && p.slot < 45 && used.add(p.page * 100 + p.slot);
            if (!ok) { p.page = 0; p.slot = -1; }
        }
        int pg = 1, sl = 0;
        for (Product p : c.items) {
            if (p.page != 0) continue;
            while (used.contains(pg * 100 + sl)) { sl++; if (sl >= 45) { sl = 0; pg++; } }
            p.page = pg; p.slot = sl; used.add(pg * 100 + sl);
        }
        for (Product p : c.items) c.pages = Math.max(c.pages, p.page);
    }

    /** shop.yml 에 원자적으로 저장 (임시 파일 → 이동) + 백업 1개 유지 */
    public synchronized void save() {
        YamlConfiguration y = new YamlConfiguration();
        for (Category c : cats.values()) {
            String b = "categories." + c.id;
            y.set(b + ".name", c.name);
            y.set(b + ".icon", c.icon.name());
            y.set(b + ".pages", c.pages);
            for (Product p : c.items) {
                String k = b + ".items." + p.key;
                y.set(k + ".buy", p.buy); y.set(k + ".sell", p.sell); y.set(k + ".limit", p.limit);
                y.set(k + ".page", p.page); y.set(k + ".slot", p.slot);
                if (p.template != null) y.set(k + ".item", Base64.getEncoder().encodeToString(p.template.serializeAsBytes()));
            }
        }
        File f = new File(pl.getDataFolder(), "shop.yml");
        File tmp = new File(pl.getDataFolder(), "shop.yml.tmp");
        try {
            y.save(tmp);
            if (f.exists()) java.nio.file.Files.copy(f.toPath(), new File(pl.getDataFolder(), "shop.yml.bak").toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            java.nio.file.Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { pl.getLogger().log(Level.SEVERE, "shop.yml 저장 실패", e); }
    }

    // ---------- 관리자 편집 (오류 메시지 또는 null) ----------
    public String addCategory(String id, String name, Material icon) {
        id = id.toLowerCase();
        if (!Parse.validId(id)) return "카테고리 ID는 영문 소문자/숫자/_ 만 사용할 수 있습니다.";
        if (cats.containsKey(id)) return "이미 존재하는 카테고리입니다.";
        if (cats.size() >= 21) return "카테고리는 최대 21개까지 만들 수 있습니다.";
        cats.put(id, new Category(id, name, icon)); save(); return null;
    }
    public String renameCategory(String id, String name, Material icon) {
        Category c = category(id); if (c == null) return "존재하지 않는 카테고리입니다.";
        if (name != null && !name.isBlank()) c.name = name;
        if (icon != null) c.icon = icon;
        save(); return null;
    }
    public String removeCategory(String id) {
        if (id == null || cats.remove(id.toLowerCase()) == null) return "존재하지 않는 카테고리입니다.";
        save(); return null;
    }
    public String addItem(String cat, Material m, long buy, long sell) {
        Category c = category(cat); if (c == null) return "존재하지 않는 카테고리입니다.";
        if (product(c, m) != null) return "이미 등록된 아이템입니다.";
        String v = validate(buy, sell); if (v != null) return v;
        Product p = new Product(m, m.name(), null); p.buy = buy; p.sell = sell;
        p.limit = pl.getConfig().getInt("shop.default-daily-limit", 256);
        c.items.add(p); layout(c); save(); return null;
    }
    /** 이름/설명/인챈트/내구도/커스텀 데이터가 있는 아이템은 전체를 보존하여 등록 */
    public String addCustom(String cat, ItemStack stack, long buy, long sell) {
        Category c = category(cat); if (c == null) return "존재하지 않는 카테고리입니다.";
        if (stack == null || stack.getType().isAir()) return "아이템이 없습니다.";
        if (!stack.hasItemMeta()) return addItem(cat, stack.getType(), buy, sell);
        String v = validate(buy, sell); if (v != null) return v;
        ItemStack t = stack.clone(); t.setAmount(1);
        for (Category oc : cats.values()) for (Product op : oc.items) if (op.template != null && op.template.isSimilar(t) && oc == c) return "이미 같은 아이템이 이 카테고리에 등록되어 있습니다.";
        int n = 1; Set<String> keys = new HashSet<>();
        for (Category oc : cats.values()) for (Product op : oc.items) keys.add(op.key);
        while (keys.contains("CUSTOM_" + n)) n++;
        Product p = new Product(t.getType(), "CUSTOM_" + n, t); p.buy = buy; p.sell = sell;
        p.limit = pl.getConfig().getInt("shop.default-daily-limit", 256);
        c.items.add(p); layout(c); save(); return null;
    }
    public String removeItem(String cat, Material m) {
        Category c = category(cat); if (c == null) return "존재하지 않는 카테고리입니다.";
        Product p = product(c, m); if (p == null) return "등록되지 않은 아이템입니다.";
        c.items.remove(p); save(); return null;
    }
    public String removeProduct(Category c, Product p) {
        if (c == null || p == null || !c.items.remove(p)) return "이미 삭제되었거나 존재하지 않는 물품입니다.";
        save(); return null;
    }

    private String validate(long buy, long sell) {
        long max = maxPrice();
        if (buy < -1 || sell < -1 || buy > max || sell > max) return "가격은 -1(불가) 또는 0~" + Txt.num(max) + " 사이여야 합니다.";
        double ratio = pl.getConfig().getDouble("shop.max-sell-ratio", 0.6);
        if (buy >= 0 && sell > (long) Math.floor(buy * ratio))
            return "판매가는 구매가의 " + (int) (ratio * 100) + "%(" + Txt.money((long) Math.floor(buy * ratio)) + ") 이하여야 합니다.";
        return null;
    }

    /** 구매가/판매가를 한 번에 검증·저장 (즉시 상점/모두판매에 반영) */
    public String setPrices(Product p, long buy, long sell) {
        String v = validate(buy, sell); if (v != null) return v;
        p.buy = buy; p.sell = sell; save(); return null;
    }
    public String setPrice(String cat, Material m, boolean buy, long price) {
        Category c = category(cat); if (c == null) return "존재하지 않는 카테고리입니다.";
        Product p = product(c, m); if (p == null) return "등록되지 않은 아이템입니다.";
        return setPrices(p, buy ? price : p.buy, buy ? p.sell : price);
    }
    public String setLimit(String cat, Material m, int limit) {
        Category c = category(cat); if (c == null) return "존재하지 않는 카테고리입니다.";
        Product p = product(c, m); if (p == null) return "등록되지 않은 아이템입니다.";
        p.limit = limit; save(); return null;
    }
    public String move(String cat, Material m, int page, int slot) {
        Category c = category(cat); if (c == null) return "존재하지 않는 카테고리입니다.";
        Product p = product(c, m); if (p == null) return "등록되지 않은 아이템입니다.";
        if (page < 1 || page > 50 || slot < 0 || slot > 44) return "페이지는 1~50, 슬롯은 0~44 입니다.";
        for (Product o : c.items) if (o != p && o.page == page && o.slot == slot) return "그 위치에는 이미 " + o.label() + " 이(가) 있습니다.";
        p.page = page; p.slot = slot; c.pages = Math.max(c.pages, page); save(); return null;
    }
    public String addPage(String cat) {
        Category c = category(cat); if (c == null) return "존재하지 않는 카테고리입니다.";
        if (c.pages >= 50) return "페이지는 최대 50개입니다.";
        c.pages++; save(); return null;
    }
    public String deletePage(String cat, int page) {
        Category c = category(cat); if (c == null) return "존재하지 않는 카테고리입니다.";
        if (page < 1 || page > c.pages) return "존재하지 않는 페이지입니다.";
        if (c.pages <= 1) return "마지막 남은 페이지는 삭제할 수 없습니다.";
        c.items.removeIf(p -> p.page == page);
        for (Product p : c.items) if (p.page > page) p.page--;
        c.pages--; save(); return null;
    }

    // ---------- 거래 ----------
    public Map<String, Long> soldToday(UUID u) {
        try {
            return pl.db.tx(c -> {
                Map<String, Long> m = new HashMap<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT material,qty FROM shop_sold WHERE uuid=? AND day=?")) {
                    ps.setString(1, u.toString()); ps.setLong(2, Txt.today());
                    try (ResultSet r = ps.executeQuery()) { while (r.next()) m.put(r.getString(1), r.getLong(2)); }
                }
                return m;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "판매 기록 조회 실패", e); return new HashMap<>(); }
    }

    public long remainingToday(Product it, Map<String, Long> sold) {
        if (it.limit < 0) return Long.MAX_VALUE;
        return Math.max(0, it.limit - sold.getOrDefault(it.key, 0L));
    }

    public void buy(Player p, Product it, int qty) {
        if (qty <= 0) return;
        if (it.buy < 0) { Txt.err(p, "이 아이템은 상점에서 구매할 수 없습니다."); return; }
        final long total;
        try { total = Math.multiplyExact(it.buy, (long) qty); } catch (ArithmeticException e) { return; }
        ItemStack proto = it.stack();
        if (!Inv.canFit(p.getInventory(), proto, qty)) { Txt.err(p, "인벤토리에 공간이 부족합니다."); return; }
        try {
            pl.db.tx(c -> {
                if (!Econ.sub(c, p.getUniqueId(), total)) throw new Db.Abort("NOFUNDS");
                Econ.log(c, "SHOP_BUY", p.getUniqueId(), null, total, it.key + " x" + qty);
                return null;
            });
        } catch (Db.Abort a) {
            Txt.err(p, "잔액이 부족합니다. 필요: " + Txt.money(total)); return;
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "상점 구매 실패", e); Txt.err(p, "오류가 발생했습니다."); return;
        }
        Inv.give(p, proto, qty);
        Txt.ok(p, it.label() + " " + qty + "개를 " + Txt.money(total) + "에 구매했습니다.");
    }

    public void sell(Player p, Product it, int want) {
        if (it.sell < 0) { Txt.err(p, "이 아이템은 상점에 판매할 수 없습니다."); return; }
        ItemStack proto = it.stack();
        int have = Inv.countSimilar(p.getInventory(), proto);
        if (have <= 0) { Txt.err(p, "판매할 아이템이 없습니다. (이름/인챈트 등이 다른 아이템은 판매 불가)"); return; }
        long remaining = remainingToday(it, soldToday(p.getUniqueId()));
        final int n = (int) Math.min(Math.min(want, have), remaining);
        if (n <= 0) { Txt.err(p, "오늘 이 아이템의 판매 한도(" + it.limit + "개)를 모두 사용했습니다."); return; }
        final long total = it.sell * n;
        try {
            pl.db.tx(c -> {
                if (!Econ.add(c, p.getUniqueId(), total)) throw new Db.Abort("MAX");
                try (PreparedStatement ps = c.prepareStatement("INSERT INTO shop_sold(uuid,material,day,qty) VALUES(?,?,?,?) ON CONFLICT(uuid,material,day) DO UPDATE SET qty=qty+excluded.qty")) {
                    ps.setString(1, p.getUniqueId().toString()); ps.setString(2, it.key); ps.setLong(3, Txt.today()); ps.setLong(4, n);
                    ps.executeUpdate();
                }
                Econ.log(c, "SHOP_SELL", null, p.getUniqueId(), total, it.key + " x" + n);
                return null;
            });
        } catch (Db.Abort a) {
            Txt.err(p, "보유 가능한 최대 금액을 초과합니다."); return;
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "상점 판매 실패", e); Txt.err(p, "오류가 발생했습니다."); return;
        }
        Inv.removeSimilar(p.getInventory(), proto, n);
        Txt.ok(p, it.label() + " " + n + "개를 " + Txt.money(total) + "에 판매했습니다.");
    }
}
