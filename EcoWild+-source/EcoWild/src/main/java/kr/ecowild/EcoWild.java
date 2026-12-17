package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.command.PluginCommand;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.IOException;
import java.time.ZoneId;
import java.util.logging.Level;

public final class EcoWild extends JavaPlugin {
    public Db db;
    public Econ econ;
    public Notes notes;
    public Mail mail;
    public ShopManager shop;
    public AuctionManager auction;
    public LandManager land;
    public Names names;
    public Homes homes;
    public Tpa tpa;
    public Prompts prompts;
    private OwnerBar ownerBar;
    private BukkitTask auctionTask;
    private FileConfiguration landCfg;

    public static final String[] EDITABLE = {"economy.starting-balance", "auction.fee-percent", "auction.duration-hours",
        "home.max-homes", "tpa.expire-seconds", "tpa.wait-seconds", "top.cooldown-seconds", "shop.default-daily-limit"};

    private static final String[] COMMANDS = {"money", "moneyof", "pay", "givemoney", "takemoney", "baltop", "note", "shop", "shopadmin",
        "ah", "ahsell", "ahadmin", "land", "landadmin", "noteadmin", "ecoadmin", "claimmail",
        "home", "top", "tpa", "tpaccept", "tpdeny", "tpacancel", "sellall", "nickset", "nickdel", "nicklist"};

    public FileConfiguration landCfg() { return landCfg; }

    @Override
    public void onEnable() {
        saveDefaultConfig();
        if (!new File(getDataFolder(), "shop.yml").exists()) saveResource("shop.yml", false);
        if (!new File(getDataFolder(), "land.yml").exists()) saveResource("land.yml", false);
        try {
            db = new Db(new File(getDataFolder(), "economy.db"));
        } catch (Exception e) {
            getLogger().log(Level.SEVERE, "데이터베이스 초기화 실패 - 플러그인을 비활성화합니다.", e);
            getServer().getPluginManager().disablePlugin(this);
            return;
        }
        Escrow.recoverAll(this);   // 비정상 종료로 GUI 안에 남은 아이템 복구
        econ = new Econ(this);
        notes = new Notes(this);
        mail = new Mail(this);
        shop = new ShopManager(this);
        auction = new AuctionManager(this);
        land = new LandManager(this);
        names = new Names(this);
        homes = new Homes(this);
        tpa = new Tpa(this);
        prompts = new Prompts(this);
        ownerBar = new OwnerBar(this);
        loadConfigs();
        auction.migrateExpiry();

        var pm = getServer().getPluginManager();
        pm.registerEvents(new GuiListener(this), this);
        pm.registerEvents(new CoreListener(this), this);
        pm.registerEvents(new LandListener(this), this);
        pm.registerEvents(tpa, this);
        pm.registerEvents(prompts, this);

        Commands cmds = new Commands(this);
        for (String n : COMMANDS) {
            PluginCommand pc = getCommand(n);
            if (pc == null) { getLogger().warning("명령어 등록 실패: " + n); continue; }
            pc.setExecutor(cmds);
            pc.setTabCompleter(cmds);
        }
        for (Player p : Bukkit.getOnlinePlayers()) econ.ensure(p);   // /reload 대비

        ownerBar.start();
        auctionTask = Bukkit.getScheduler().runTaskTimer(this, () -> { if (auction.expireDue() > 0) auction.notifyExpired(); }, 1200L, 1200L);
        getLogger().info("EcoWild 활성화 완료");
    }

    private void loadConfigs() {
        reloadConfig();
        try { Txt.ZONE = ZoneId.of(getConfig().getString("timezone", "Asia/Seoul")); }
        catch (Exception e) { getLogger().warning("timezone 값이 올바르지 않아 Asia/Seoul 사용"); }
        landCfg = YamlConfiguration.loadConfiguration(new File(getDataFolder(), "land.yml"));
        names.load();
        shop.load();
        land.load();
    }

    /** 설정 다시 불러오기 (열려 있는 GUI는 모두 닫고 입력형 GUI 아이템은 반환) */
    public void reloadAll() {
        closeGuis();
        loadConfigs();
        ownerBar.start();
    }

    /** /경제 설정 : 허용된 키만, 범위 검증 후 config.yml 에 저장. 오류 메시지 또는 null */
    public String setConfigValue(String key, String raw) {
        boolean ok = false;
        for (String k : EDITABLE) if (k.equals(key)) ok = true;
        if (!ok) return "변경할 수 없는 설정입니다. 가능: " + String.join(", ", EDITABLE);
        try {
            double v = Double.parseDouble(raw);
            if (key.equals("auction.fee-percent")) { if (v < 0 || v > 100) return "0~100 사이여야 합니다."; getConfig().set(key, v); }
            else {
                long l = (long) v;
                if (v != l || l < 0) return "0 이상의 정수여야 합니다.";
                long min = 0, max = 1_000_000_000L;
                switch (key) {
                    case "home.max-homes" -> { min = 1; max = 50; }
                    case "tpa.wait-seconds" -> { min = 1; max = 30; }
                    case "tpa.expire-seconds" -> { min = 5; max = 3600; }
                    case "auction.duration-hours" -> { min = 1; max = 8760; }
                    default -> { }
                }
                if (l < min || l > max) return min + " ~ " + max + " 사이여야 합니다.";
                getConfig().set(key, l);
            }
        } catch (NumberFormatException e) { return "숫자를 입력하세요."; }
        saveConfig();
        return null;
    }

    public String setLandValue(String key, String raw) {
        String path = switch (key) { case "base" -> "price.base"; case "increment" -> "price.increment"; case "max" -> "price.max"; case "limit" -> "limits.max-chunks-per-player"; default -> null; };
        if (path == null) return "base / increment / max / limit 중 하나를 입력하세요.";
        Long v = Parse.price(raw, 1_000_000_000L, false);
        if (v == null) return "0 이상의 정수를 입력하세요.";
        landCfg.set(path, v);
        try { landCfg.save(new File(getDataFolder(), "land.yml")); } catch (IOException e) { getLogger().log(Level.SEVERE, "land.yml 저장 실패", e); return "저장 실패"; }
        return null;
    }

    private void closeGuis() {
        for (Player p : Bukkit.getOnlinePlayers())
            if (p.getOpenInventory().getTopInventory().getHolder(false) instanceof Gui) p.closeInventory();   // 입력형 GUI 아이템 반환
    }

    @Override
    public void onDisable() {
        closeGuis();
        if (auctionTask != null) auctionTask.cancel();
        if (ownerBar != null) ownerBar.stop();
        if (tpa != null) tpa.shutdown();
        if (land != null) land.stopTasks();
        if (db != null) db.close();
    }
}
