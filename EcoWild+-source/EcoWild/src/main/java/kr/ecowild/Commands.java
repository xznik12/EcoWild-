package kr.ecowild;

import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;

import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.*;
import java.util.logging.Level;

public final class Commands implements CommandExecutor, TabCompleter {
    private final EcoWild pl;
    private record Pending(UUID target, long amount, long expire) { }
    private final Map<UUID, Pending> pending = new HashMap<>();

    public Commands(EcoWild pl) { this.pl = pl; }

    private Player player(CommandSender s) {
        if (s instanceof Player p) return p;
        Txt.err(s, "플레이어만 사용할 수 있는 명령어입니다.");
        return null;
    }

    private long amt(CommandSender s, String str) {
        try {
            long v = Long.parseLong(str.replace(",", "").replace("원", ""));
            if (v <= 0 || v > Econ.MAX) { Txt.err(s, "금액은 1 이상의 정수여야 합니다."); return -1; }
            return v;
        } catch (NumberFormatException e) { Txt.err(s, "올바른 금액을 입력하세요."); return -1; }
    }

    private Material mat(CommandSender s, String n) {
        Material m = Material.matchMaterial(n);
        if (m == null || !m.isItem() || m.isAir()) { Txt.err(s, "알 수 없는 아이템입니다: " + n); return null; }
        return m;
    }

    private boolean need(CommandSender s, String perm) {
        boolean ok = switch (perm) {
            case "ecowild.admin.shop" -> Perm.shop(s);
            case "ecowild.admin.land" -> Perm.land(s);
            case "ecowild.admin.money" -> Perm.money(s);
            default -> s.hasPermission(perm) || Perm.admin(s);
        };
        if (ok) return true;
        Txt.err(s, "권한이 없습니다.");
        return false;
    }

    private String errText(String code) {
        return switch (code) {
            case "NOFUNDS" -> "잔액이 부족합니다.";
            case "NOACC" -> "존재하지 않는 계정입니다.";
            case "MAX" -> "보유 가능한 최대 금액을 초과합니다.";
            default -> "오류가 발생했습니다.";
        };
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        try {
            switch (cmd.getName().toLowerCase()) {
                case "money" -> cmdMoney(s, a);
                case "moneyof" -> cmdMoneyOf(s, a);
                case "pay" -> cmdPay(s, a);
                case "givemoney" -> cmdAdjust(s, a, true);
                case "takemoney" -> cmdAdjust(s, a, false);
                case "baltop" -> cmdBaltop(s);
                case "note" -> cmdNote(s, a);
                case "shop" -> { Player p = player(s); if (p != null) new ShopGui(pl, p).open(); }
                case "shopadmin" -> cmdShopAdmin(s, a);
                case "ah" -> cmdAh(s, a);
                case "ahsell" -> cmdAhSell(s, a);
                case "ahadmin" -> cmdAhAdmin(s, a);
                case "land" -> cmdLand(s, a);
                case "landadmin" -> cmdLandAdmin(s, a);
                case "noteadmin" -> cmdNoteAdmin(s, a);
                case "ecoadmin" -> cmdEcoAdmin(s, a);
                case "home" -> cmdHome(s, a);
                case "top" -> cmdTop(s);
                case "tpa" -> { Player p = player(s); if (p != null) { if (a.length < 1) Txt.err(p, "사용법: /tpa <닉네임>"); else pl.tpa.request(p, a[0]); } }
                case "tpaccept" -> { Player p = player(s); if (p != null) pl.tpa.accept(p); }
                case "tpdeny" -> { Player p = player(s); if (p != null) pl.tpa.deny(p); }
                case "tpacancel" -> { Player p = player(s); if (p != null) pl.tpa.cancel(p); }
                case "sellall" -> { Player p = player(s); if (p != null) new SellAllGui(pl, p).open(); }
                case "nickset" -> cmdNickSet(s, a);
                case "nickdel" -> cmdNickDel(s, a);
                case "nicklist" -> cmdNickList(s);
                case "claimmail" -> { Player p = player(s); if (p != null) pl.mail.deliver(p); }
                default -> { return false; }
            }
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "명령어 처리 중 오류: " + cmd.getName(), e);
            Txt.err(s, "명령어 처리 중 오류가 발생했습니다.");
        }
        return true;
    }

    // ================= 경제 =================
    private void cmdMoney(CommandSender s, String[] a) {
        if (a.length > 0) {
            String[] rest = Arrays.copyOfRange(a, 1, a.length);
            switch (a[0]) {
                case "보내기", "send" -> cmdPay(s, rest);
                case "지급", "give" -> cmdAdjust(s, rest, true);
                case "차감", "take" -> cmdAdjust(s, rest, false);
                case "설정", "set" -> cmdSetMoney(s, rest);
                case "확인", "check" -> cmdMoneyOf(s, rest);
                default -> Txt.err(s, "사용법: /돈 [보내기 <닉> <금액> | 지급 | 차감 | 설정 <닉> <금액>]");
            }
            return;
        }
        Player p = player(s); if (p == null) return;
        Txt.info(p, "내 잔액: &e" + Txt.money(Math.max(0, pl.econ.balance(p.getUniqueId()))));
    }

    private void cmdMoneyOf(CommandSender s, String[] a) {
        if (a.length < 1) { Txt.err(s, "사용법: /돈확인 [닉네임]"); return; }
        Econ.Acc t = pl.names.findAcc(a[0]);
        if (t == null) { Txt.err(s, "존재하지 않는 플레이어입니다."); return; }
        Txt.info(s, pl.names.of(t) + "님의 잔액: &e" + Txt.money(t.balance()));
    }

    private void cmdPay(CommandSender s, String[] a) {
        if (a.length == 1) { cmdMoneyOf(s, a); return; }   // /송금 <닉네임> : 상대 잔액 확인
        Player p = player(s); if (p == null) return;
        if (a.length < 2) { Txt.err(p, "사용법: /송금 <닉네임> (잔액 확인) | /돈 보내기 <닉네임> <금액>"); return; }
        long v = amt(p, a[1]); if (v < 0) return;
        Econ.Acc t = pl.names.findAcc(a[0]);
        if (t == null) { Txt.err(p, "존재하지 않는 플레이어입니다."); return; }
        if (t.uuid().equals(p.getUniqueId())) { Txt.err(p, "자기 자신에게는 송금할 수 없습니다."); return; }
        boolean confirmNeeded = pl.getConfig().getBoolean("economy.pay-confirm", true);
        if (confirmNeeded) {
            boolean confirmed = a.length >= 3 && a[2].equals("확인");
            if (!confirmed) {
                long secs = pl.getConfig().getLong("economy.pay-confirm-seconds", 30);
                pending.put(p.getUniqueId(), new Pending(t.uuid(), v, System.currentTimeMillis() + secs * 1000));
                Txt.info(p, "&e" + pl.names.of(t) + "&f님에게 &e" + Txt.money(v) + "&f을 송금합니다.");
                Txt.info(p, "확인하려면 다음을 입력하세요: &a/송금 " + pl.names.of(t) + " " + v + " 확인 &7(" + secs + "초 안에)");
                return;
            }
            Pending pd = pending.remove(p.getUniqueId());
            if (pd == null || System.currentTimeMillis() > pd.expire() || !pd.target().equals(t.uuid()) || pd.amount() != v) {
                Txt.err(p, "송금 확인 시간이 지났거나 내용이 다릅니다. 처음부터 다시 입력해 주세요."); return;
            }
        }
        String r = pl.econ.transfer(p.getUniqueId(), t.uuid(), v, "PAY", null);
        if (r != null) { Txt.err(p, errText(r)); return; }
        Txt.ok(p, pl.names.of(t) + "님에게 " + Txt.money(v) + "을 송금했습니다. 남은 잔액: " + Txt.money(pl.econ.balance(p.getUniqueId())));
        Player tp = Bukkit.getPlayer(t.uuid());
        if (tp != null) Txt.ok(tp, pl.names.display(p) + "님에게서 " + Txt.money(v) + "을 받았습니다.");
    }

    private void cmdAdjust(CommandSender s, String[] a, boolean give) {
        if (!need(s, "ecowild.admin.money")) return;
        if (a.length < 2) { Txt.err(s, "사용법: /" + (give ? "돈지급" : "돈차감") + " [닉네임] [금액]"); return; }
        long v = amt(s, a[1]); if (v < 0) return;
        Econ.Acc t = pl.names.findAcc(a[0]);
        if (t == null) { Txt.err(s, "존재하지 않는 플레이어입니다."); return; }
        String r = pl.econ.adjust(t.uuid(), give ? v : -v, "by " + s.getName());
        if (r != null) { Txt.err(s, errText(r)); return; }
        Txt.ok(s, pl.names.of(t) + "님에게서 " + Txt.money(v) + (give ? " 지급 완료." : " 차감 완료.") + " (현재 " + Txt.money(pl.econ.balance(t.uuid())) + ")");
        Player tp = Bukkit.getPlayer(t.uuid());
        if (tp != null) Txt.info(tp, "관리자에 의해 " + Txt.money(v) + "이(가) " + (give ? "지급" : "차감") + "되었습니다.");
    }

    private void cmdSetMoney(CommandSender s, String[] a) {
        if (!need(s, "ecowild.admin.money")) return;
        if (a.length < 2) { Txt.err(s, "사용법: /돈 설정 <닉네임> <금액>"); return; }
        Long v = Parse.price(a[1], Econ.MAX, false);
        if (v == null) { Txt.err(s, "올바른 금액을 입력하세요. (0 이상 정수)"); return; }
        Econ.Acc t = pl.names.findAcc(a[0]);
        if (t == null) { Txt.err(s, "존재하지 않는 플레이어입니다."); return; }
        String r = pl.econ.setBalance(t.uuid(), v, "by " + s.getName());
        if (r != null) { Txt.err(s, errText(r)); return; }
        Txt.ok(s, pl.names.of(t) + "님의 잔액을 " + Txt.money(v) + "으로 설정했습니다.");
        Player tp = Bukkit.getPlayer(t.uuid());
        if (tp != null) Txt.info(tp, "관리자에 의해 잔액이 " + Txt.money(v) + "으로 설정되었습니다.");
    }

    private void cmdBaltop(CommandSender s) {
        List<Econ.Acc> top = pl.econ.top(10);
        Txt.raw(s, "&6===== 부자 순위 TOP 10 =====");
        int i = 1;
        for (Econ.Acc x : top) Txt.raw(s, "&e" + (i++) + "위 &f" + pl.names.of(x) + " &7- &6" + Txt.money(x.balance()));
        if (s instanceof Player p) {
            int r = pl.econ.rank(p.getUniqueId());
            if (r > 0) Txt.raw(s, "&7내 순위: &f" + r + "위");
        }
    }

    // ================= 지폐 =================
    private void cmdNote(CommandSender s, String[] a) {
        Player p = player(s); if (p == null) return;
        if (a.length < 1) { Txt.err(p, "사용법: /지폐 [금액]"); return; }
        long v = amt(p, a[0]); if (v < 0) return;
        pl.notes.issue(p, v, false);
    }

    private void cmdNoteAdmin(CommandSender s, String[] a) {
        if (!need(s, "ecowild.admin.note")) return;
        if (a.length < 2) { Txt.err(s, "사용법: /지폐관리 발행 [금액] | 무효 [고유번호] | 정보 [고유번호]"); return; }
        switch (a[0]) {
            case "발행", "issue" -> {
                Player p = player(s); if (p == null) return;
                long v = amt(s, a[1]); if (v < 0) return;
                pl.notes.issue(p, v, true);
            }
            case "무효", "void" -> Txt.info(s, pl.notes.voidNote(a[1]));
            case "정보", "info" -> Txt.raw(s, pl.notes.info(a[1]));
            default -> Txt.err(s, "알 수 없는 하위 명령어입니다.");
        }
    }

    // ================= 상점 관리 =================
    private void cmdShopAdmin(CommandSender s, String[] a) {
        if (!need(s, "ecowild.admin.shop")) return;
        if (a.length < 1 && s instanceof Player gp) { new ShopAdminGui(pl, gp).open(); return; }
        if (a.length < 1 || a[0].equals("도움말")) {
            Txt.raw(s, "&6/상점관리 &f카테고리추가 <id> <이름> [아이콘] | 카테고리삭제 <id>");
            Txt.raw(s, "&6/상점관리 &f추가 <카테고리> <구매가> <판매가> &7(손에 든 아이템, -1=불가)");
            Txt.raw(s, "&6/상점관리 &f삭제|구매가|판매가|한도|이동 <카테고리> <아이템> [값...]");
            Txt.raw(s, "&6/상점관리 &f페이지추가 <카테고리> | 페이지삭제 <카테고리> <페이지> | 목록 [카테고리] | 저장");
            return;
        }
        String r = null;
        switch (a[0]) {
            case "카테고리추가" -> {
                if (a.length < 3) { Txt.err(s, "사용법: /상점관리 카테고리추가 <id> <이름> [아이콘]"); return; }
                Material icon = a.length >= 4 ? mat(s, a[3]) : Material.CHEST;
                if (icon == null) return;
                r = pl.shop.addCategory(a[1], a[2].replace('_', ' '), icon);
            }
            case "카테고리삭제" -> { if (a.length < 2) return; r = pl.shop.removeCategory(a[1]); }
            case "추가" -> {
                Player p = player(s); if (p == null) return;
                if (a.length < 4) { Txt.err(s, "사용법: /상점관리 추가 <카테고리> <구매가> <판매가>"); return; }
                Material m = p.getInventory().getItemInMainHand().getType();
                if (m.isAir()) { Txt.err(s, "손에 추가할 아이템을 들어주세요."); return; }
                try { r = pl.shop.addItem(a[1], m, Long.parseLong(a[2]), Long.parseLong(a[3])); }
                catch (NumberFormatException e) { Txt.err(s, "가격은 정수여야 합니다."); return; }
            }
            case "삭제" -> { if (a.length < 3) return; Material m = mat(s, a[2]); if (m == null) return; r = pl.shop.removeItem(a[1], m); }
            case "구매가", "판매가" -> {
                if (a.length < 4) { Txt.err(s, "사용법: /상점관리 " + a[0] + " <카테고리> <아이템> <가격>"); return; }
                Material m = mat(s, a[2]); if (m == null) return;
                try { r = pl.shop.setPrice(a[1], m, a[0].equals("구매가"), Long.parseLong(a[3])); }
                catch (NumberFormatException e) { Txt.err(s, "가격은 정수여야 합니다."); return; }
            }
            case "한도" -> {
                if (a.length < 4) { Txt.err(s, "사용법: /상점관리 한도 <카테고리> <아이템> <일일한도|-1>"); return; }
                Material m = mat(s, a[2]); if (m == null) return;
                try { r = pl.shop.setLimit(a[1], m, Integer.parseInt(a[3])); }
                catch (NumberFormatException e) { Txt.err(s, "한도는 정수여야 합니다."); return; }
            }
            case "이동" -> {
                if (a.length < 5) { Txt.err(s, "사용법: /상점관리 이동 <카테고리> <아이템> <페이지> <슬롯>"); return; }
                Material m = mat(s, a[2]); if (m == null) return;
                try { r = pl.shop.move(a[1], m, Integer.parseInt(a[3]), Integer.parseInt(a[4])); }
                catch (NumberFormatException e) { Txt.err(s, "페이지/슬롯은 정수여야 합니다."); return; }
            }
            case "페이지추가" -> { if (a.length < 2) return; r = pl.shop.addPage(a[1]); }
            case "페이지삭제" -> {
                if (a.length < 3) return;
                try { r = pl.shop.deletePage(a[1], Integer.parseInt(a[2])); }
                catch (NumberFormatException e) { Txt.err(s, "페이지는 정수여야 합니다."); return; }
            }
            case "목록" -> {
                if (a.length < 2) { for (ShopManager.Category c : pl.shop.categories()) Txt.raw(s, "&e" + c.id + " &7- &f" + c.name + " (" + c.items.size() + "종, " + c.pages + "페이지)"); }
                else {
                    ShopManager.Category c = pl.shop.category(a[1]);
                    if (c == null) { Txt.err(s, "존재하지 않는 카테고리입니다."); return; }
                    for (ShopManager.Product p : c.items) Txt.raw(s, "&7" + p.page + "p/" + p.slot + " &f" + p.mat + " &a구매 " + p.buy + " &c판매 " + p.sell + " &7한도 " + p.limit);
                }
                return;
            }
            case "저장" -> { pl.shop.save(); Txt.ok(s, "shop.yml 에 저장했습니다."); return; }
            default -> { Txt.err(s, "알 수 없는 하위 명령어입니다. /상점관리 로 도움말을 확인하세요."); return; }
        }
        if (r != null) Txt.err(s, r); else Txt.ok(s, "적용되었습니다.");
    }

    // ================= 경매장 =================
    private void cmdAh(CommandSender s, String[] a) {
        Player p = player(s); if (p == null) return;
        if (a.length == 0) { new AuctionGui(pl, p, false, null).open(); return; }
        switch (a[0]) {
            case "검색", "search" -> {
                if (a.length < 2) { Txt.err(p, "사용법: /경매장 검색 <이름>"); return; }
                new AuctionGui(pl, p, false, String.join(" ", Arrays.copyOfRange(a, 1, a.length))).open();
            }
            case "내상품", "내판매", "my" -> new AuctionGui(pl, p, true, null).open();
            case "등록", "sell" -> {
                if (a.length < 2) { Txt.err(p, "사용법: /경매장등록 [가격]"); return; }
                long v = amt(p, a[1]); if (v < 0) return;
                pl.auction.register(p, v);
            }
            default -> Txt.err(p, "사용법: /경매장 [검색 <이름> | 내상품 | 등록 <가격>]");
        }
    }

    private void cmdAhSell(CommandSender s, String[] a) {
        Player p = player(s); if (p == null) return;
        if (a.length < 1) { Txt.err(p, "사용법: /경매장등록 [가격]  (손에 든 아이템 전체가 등록됩니다)"); return; }
        long v = amt(p, a[0]); if (v < 0) return;
        pl.auction.register(p, v);
    }

    private void cmdAhAdmin(CommandSender s, String[] a) {
        if (!need(s, "ecowild.admin.auction")) return;
        if (a.length < 1) { Txt.err(s, "사용법: /경매관리 목록 [닉네임] | 삭제 [상품번호]"); return; }
        switch (a[0]) {
            case "목록", "list" -> {
                UUID filter = null;
                if (a.length >= 2) {
                    Econ.Acc t = pl.names.findAcc(a[1]);
                    if (t == null) { Txt.err(s, "존재하지 않는 플레이어입니다."); return; }
                    filter = t.uuid();
                }
                try {
                    List<AuctionManager.Listing> l = pl.auction.page(null, filter, 2, 0);
                    if (l.isEmpty()) { Txt.info(s, "등록된 상품이 없습니다."); return; }
                    for (AuctionManager.Listing x : l)
                        Txt.raw(s, "&7#" + x.id() + " &f" + x.sellerName() + " &7- &f" + x.item().getType() + " x" + x.item().getAmount() + " &e" + Txt.money(x.price()) + " &7" + Txt.time(x.created()));
                    Txt.info(s, "최근 최대 " + AuctionManager.PER_PAGE + "건만 표시됩니다.");
                } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경매 목록 실패", e); Txt.err(s, "오류가 발생했습니다."); }
            }
            case "삭제", "remove" -> {
                if (a.length < 2) { Txt.err(s, "사용법: /경매관리 삭제 [상품번호]"); return; }
                try { Txt.info(s, pl.auction.adminRemove(Long.parseLong(a[1].replace("#", "")))); }
                catch (NumberFormatException e) { Txt.err(s, "상품번호는 정수입니다."); }
            }
            default -> Txt.err(s, "알 수 없는 하위 명령어입니다.");
        }
    }

    // ================= 토지 =================
    private void cmdLand(CommandSender s, String[] a) {
        Player p = player(s); if (p == null) return;
        if (a.length == 0) { new LandGui(pl, p).open(); return; }
        switch (a[0]) {
            case "구매", "buy" -> pl.land.buy(p);
            case "설정", "관리", "manage" -> new LandManageGui(pl, p).open();
            case "판매", "sell" -> pl.land.sell(p);
            case "정보", "info" -> {
                LandManager.Land l = pl.land.at(p.getLocation());
                if (l == null) Txt.info(p, "주인 없는 땅입니다. 구매 가격: " + Txt.money(pl.land.priceFor(pl.land.count(p.getUniqueId()))));
                else Txt.info(p, "소유자: &e" + pl.names.display(l.owner(), l.ownerName()) + "&f | 청크 (" + l.cx() + ", " + l.cz() + ") | 구매일 " + Txt.time(l.boughtAt()) + " | 구매가 " + Txt.money(l.price()));
            }
            case "목록", "list" -> {
                List<LandManager.Land> list = pl.land.landsOf(p.getUniqueId());
                if (list.isEmpty()) { Txt.info(p, "보유한 땅이 없습니다."); return; }
                Txt.raw(p, "&6===== 내 토지 (" + list.size() + "개) =====");
                for (LandManager.Land l : list)
                    Txt.raw(p, "&7" + l.world() + " &f청크(" + l.cx() + ", " + l.cz() + ") &7블록 " + (l.cx() << 4) + "," + (l.cz() << 4) + " ~ " + ((l.cx() << 4) + 15) + "," + ((l.cz() << 4) + 15));
            }
            case "경계", "border" -> {
                boolean on = pl.land.toggleBorder(p);
                Txt.info(p, on ? "토지 경계 표시를 켰습니다. (초록=내 땅, 노랑=허용됨, 빨강=타인 땅)" : "토지 경계 표시를 껐습니다.");
            }
            case "친구", "friend" -> {
                if (a.length < 2) { Txt.err(p, "사용법: /땅 친구 추가|삭제 <닉네임> | /땅 친구 목록"); return; }
                if (a[1].equals("목록") || a[1].equals("list")) {
                    Txt.info(p, "허용된 플레이어: " + String.join(", ", pl.land.trustNames(p.getUniqueId())));
                    return;
                }
                if (a.length < 3) { Txt.err(p, "닉네임을 입력하세요."); return; }
                Econ.Acc t = pl.names.findAcc(a[2]);
                if (t == null) { Txt.err(p, "존재하지 않는 플레이어입니다."); return; }
                String r = (a[1].equals("추가") || a[1].equals("add")) ? pl.land.addTrust(p.getUniqueId(), t.uuid(), t.name())
                         : pl.land.removeTrust(p.getUniqueId(), t.uuid());
                if (r != null) Txt.err(p, r); else Txt.ok(p, "적용되었습니다. (내 모든 땅에 적용)");
            }
            default -> Txt.err(p, "사용법: /땅 [구매 | 판매 | 정보 | 목록 | 경계 | 친구 추가|삭제|목록 <닉네임>]");
        }
    }

    private void cmdLandAdmin(CommandSender s, String[] a) {
        if (!need(s, "ecowild.admin.land")) return;
        if (a.length < 1) { Txt.err(s, "사용법: /땅관리 정보 | 회수 [환불] | 소유권 <닉네임> | 목록 <닉네임>"); return; }
        switch (a[0]) {
            case "정보", "info" -> {
                Player p = player(s); if (p == null) return;
                LandManager.Land l = pl.land.at(p.getLocation());
                Txt.info(s, l == null ? "주인 없는 땅" : "소유자 " + l.ownerName() + " (" + l.owner() + ") 구매가 " + Txt.money(l.price()) + " " + Txt.time(l.boughtAt()));
            }
            case "회수", "revoke" -> {
                Player p = player(s); if (p == null) return;
                String r = pl.land.adminRevoke(p.getLocation(), a.length >= 2 && a[1].equals("환불"));
                if (r != null) Txt.err(s, r); else Txt.ok(s, "토지를 회수했습니다.");
            }
            case "소유권", "setowner" -> {
                Player p = player(s); if (p == null) return;
                if (a.length < 2) { Txt.err(s, "닉네임을 입력하세요."); return; }
                Econ.Acc t = pl.names.findAcc(a[1]);
                if (t == null) { Txt.err(s, "존재하지 않는 플레이어입니다."); return; }
                String r = pl.land.adminSetOwner(p.getLocation(), t.uuid(), pl.names.of(t));
                if (r != null) Txt.err(s, r); else Txt.ok(s, "소유권을 " + pl.names.of(t) + "님에게 이전했습니다.");
            }
            case "가격설정", "price" -> {
                if (a.length < 3) { Txt.err(s, "사용법: /땅관리 가격설정 <base|increment|max> <금액>"); return; }
                String r = pl.setLandValue(a[1], a[2]);
                if (r != null) Txt.err(s, r); else Txt.ok(s, "땅 가격 설정 " + a[1] + " = " + a[2] + " 저장 완료.");
            }
            case "목록", "list" -> {
                if (a.length < 2) { Txt.err(s, "닉네임을 입력하세요."); return; }
                Econ.Acc t = pl.names.findAcc(a[1]);
                if (t == null) { Txt.err(s, "존재하지 않는 플레이어입니다."); return; }
                List<LandManager.Land> list = pl.land.landsOf(t.uuid());
                Txt.info(s, pl.names.of(t) + "님의 토지 " + list.size() + "개");
                for (LandManager.Land l : list) Txt.raw(s, "&7" + l.world() + " 청크(" + l.cx() + ", " + l.cz() + ") 구매가 " + Txt.money(l.price()));
            }
            default -> Txt.err(s, "알 수 없는 하위 명령어입니다.");
        }
    }

    // ================= 경제 관리 =================
    private void cmdEcoAdmin(CommandSender s, String[] a) {
        if (!need(s, "ecowild.admin.economy")) return;
        if (a.length < 1) { Txt.err(s, "사용법: /경제 리로드 | 정보 | 초기화 [땅포함] 확인"); return; }
        switch (a[0]) {
            case "리로드", "reload" -> { pl.reloadAll(); Txt.ok(s, "설정(config/shop/land)을 다시 불러왔습니다."); }
            case "설정", "set" -> {
                if (a.length < 3) { Txt.err(s, "사용법: /경제 설정 <" + String.join("|", EcoWild.EDITABLE) + "> <값>"); return; }
                String r = pl.setConfigValue(a[1], a[2]);
                if (r != null) Txt.err(s, r); else Txt.ok(s, a[1] + " = " + a[2] + " 으로 저장했습니다.");
            }
            case "정보", "info" -> {
                try {
                    String res = pl.db.tx(c -> {
                        StringBuilder sb = new StringBuilder();
                        sb.append(one(c, "SELECT COUNT(*),COALESCE(SUM(balance),0) FROM accounts", "&7계정 %d개 / 총 통화량 &f%s\n", true));
                        sb.append(one(c, "SELECT COUNT(*),COALESCE(SUM(amount),0) FROM notes WHERE status='ACTIVE'", "&7유통 중 지폐 %d장 / 액면 합계 &f%s\n", true));
                        sb.append(one(c, "SELECT COUNT(*),COALESCE(SUM(price),0) FROM auctions WHERE status='ACTIVE'", "&7경매 상품 %d개 / 가격 합계 &f%s\n", true));
                        sb.append(one(c, "SELECT COUNT(*),COALESCE(SUM(fee),0) FROM auctions WHERE status='SOLD'", "&7경매 거래 %d건 / 누적 수수료(소각) &f%s\n", true));
                        sb.append(one(c, "SELECT COUNT(*),COALESCE(SUM(price),0) FROM lands", "&7토지 %d개 / 구매가 합계 &f%s", true));
                        return sb.toString();
                    });
                    Txt.raw(s, "&6===== 경제 현황 =====");
                    Txt.raw(s, res);
                } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경제 정보 실패", e); Txt.err(s, "오류가 발생했습니다."); }
            }
            case "초기화", "reset" -> {
                boolean withLand = Arrays.asList(a).contains("땅포함");
                if (!Arrays.asList(a).contains("확인")) {
                    Txt.err(s, "&c모든 잔액을 시작 금액으로 되돌리고, 지폐를 무효화하며, 경매 상품을 보관함으로 돌려보냅니다." + (withLand ? " 모든 토지도 삭제됩니다." : ""));
                    Txt.err(s, "정말 실행하려면: /경제 초기화 " + (withLand ? "땅포함 " : "") + "확인");
                    return;
                }
                long start = pl.getConfig().getLong("economy.starting-balance", 5000);
                try {
                    pl.db.tx(c -> {
                        long now = System.currentTimeMillis();
                        try (PreparedStatement ps = c.prepareStatement("INSERT INTO mailbox(owner_uuid,item,reason,created) SELECT seller_uuid,item,'ECONOMY_RESET',? FROM auctions WHERE status='ACTIVE'")) {
                            ps.setLong(1, now); ps.executeUpdate();
                        }
                        try (java.sql.Statement st = c.createStatement()) {
                            st.executeUpdate("UPDATE auctions SET status='REMOVED', closed_at=" + now + " WHERE status='ACTIVE'");
                            st.executeUpdate("UPDATE notes SET status='VOID' WHERE status='ACTIVE'");
                            st.executeUpdate("UPDATE accounts SET balance=" + start);
                            st.executeUpdate("DELETE FROM shop_sold");
                            if (withLand) { st.executeUpdate("DELETE FROM lands"); st.executeUpdate("DELETE FROM land_trust"); }
                        }
                        Econ.log(c, "ECONOMY_RESET", null, null, start, "by " + s.getName() + (withLand ? " +land" : ""));
                        return null;
                    });
                    if (withLand) pl.land.reloadFromDb();
                    Txt.ok(s, "서버 경제를 초기화했습니다.");
                } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "경제 초기화 실패", e); Txt.err(s, "초기화 중 오류가 발생했습니다. (변경 사항은 롤백됨)"); }
            }
            default -> Txt.err(s, "알 수 없는 하위 명령어입니다.");
        }
    }

    private static String one(java.sql.Connection c, String sql, String fmt, boolean money) throws java.sql.SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql); ResultSet r = ps.executeQuery()) {
            r.next();
            return String.format(fmt, r.getInt(1), Txt.money(r.getLong(2)));
        }
    }

    // ================= 홈 / TOP =================
    private void cmdHome(CommandSender s, String[] a) {
        Player p = player(s); if (p == null) return;
        String sub = a.length > 0 ? a[0] : "";
        switch (sub) {
            case "설정", "set" -> {
                String name = a.length > 1 ? a[1] : "home";
                String r = pl.homes.set(p, name);
                if (r != null) Txt.err(p, r); else Txt.ok(p, "현재 위치를 홈 '" + name + "' 으로 설정했습니다.");
            }
            case "삭제", "delete" -> {
                List<Homes.Home> l = pl.homes.list(p.getUniqueId());
                String name = a.length > 1 ? a[1] : (l.size() == 1 ? l.get(0).name() : "home");
                String r = pl.homes.delete(p.getUniqueId(), name);
                if (r != null) Txt.err(p, r); else Txt.ok(p, "홈 '" + name + "' 을(를) 삭제했습니다.");
            }
            case "정보", "info" -> {
                List<Homes.Home> l = pl.homes.list(p.getUniqueId());
                if (l.isEmpty()) { Txt.info(p, "설정된 홈이 없습니다. /홈 설정"); return; }
                Txt.raw(p, "&6===== 내 홈 (" + l.size() + " / " + pl.homes.maxHomes() + ") =====");
                for (Homes.Home h : l) Txt.raw(p, "&e" + h.name() + " &7- &f" + h.world() + " " + (int) h.x() + ", " + (int) h.y() + ", " + (int) h.z());
            }
            default -> {
                List<Homes.Home> l = pl.homes.list(p.getUniqueId());
                if (l.isEmpty()) { Txt.err(p, "설정된 홈이 없습니다. 오버월드에서 /홈 설정 을 입력하세요."); return; }
                Homes.Home target = null;
                if (a.length == 0) { if (l.size() == 1) target = l.get(0); else { Txt.info(p, "홈이 여러 개입니다. /홈 <이름> 으로 이동하세요: " + l.stream().map(Homes.Home::name).reduce((x, y) -> x + ", " + y).orElse("")); return; } }
                else for (Homes.Home h : l) if (h.name().equalsIgnoreCase(a[0])) target = h;
                if (target == null) { Txt.err(p, "해당 이름의 홈이 없습니다."); return; }
                pl.homes.go(p, target);
            }
        }
    }

    private final Map<UUID, Long> topCooldown = new HashMap<>();

    private void cmdTop(CommandSender s) {
        Player p = player(s); if (p == null) return;
        long cd = pl.getConfig().getLong("top.cooldown-seconds", 3) * 1000L;
        Long last = topCooldown.get(p.getUniqueId());
        if (last != null && System.currentTimeMillis() - last < cd) { Txt.err(p, "잠시 후 다시 사용해 주세요."); return; }
        org.bukkit.Location target = Safe.top(p.getLocation());
        if (target == null) { Txt.err(p, "이 위치의 위쪽에서 안전하게 설 수 있는 곳을 찾지 못했습니다. (이미 지상이거나, 용암/막힘/물 위)"); return; }
        topCooldown.put(p.getUniqueId(), System.currentTimeMillis());
        p.teleport(target);
        Txt.ok(p, "지상으로 이동했습니다. (Y " + target.getBlockY() + ")");
    }

    // ================= 별칭 =================
    private void cmdNickSet(CommandSender s, String[] a) {
        if (!Perm.nick(s)) { Txt.err(s, "권한이 없습니다."); return; }
        if (a.length < 2) { Txt.err(s, "사용법: /닉네임설정 <실제닉네임> <별칭>"); return; }
        Econ.Acc t = pl.names.findAcc(a[0]);
        if (t == null) { Txt.err(s, "존재하지 않는 플레이어입니다. (한 번이라도 접속한 플레이어만 가능)"); return; }
        String r = pl.names.set(t, a[1], s.getName());
        if (r != null) { Txt.err(s, r); return; }
        Txt.ok(s, t.name() + " → 별칭 '" + a[1] + "' 설정 완료. (/tpa " + a[1] + " 등으로 사용 가능)");
        Player tp = Bukkit.getPlayer(t.uuid());
        if (tp != null) Txt.info(tp, "EcoWild 별칭이 '" + a[1] + "' 으로 설정되었습니다.");
    }

    private void cmdNickDel(CommandSender s, String[] a) {
        if (!Perm.nick(s)) { Txt.err(s, "권한이 없습니다."); return; }
        if (a.length < 1) { Txt.err(s, "사용법: /닉네임삭제 <실제닉네임>"); return; }
        Econ.Acc t = pl.names.findAcc(a[0]);
        if (t == null) { Txt.err(s, "존재하지 않는 플레이어입니다."); return; }
        String r = pl.names.remove(t.uuid());
        if (r != null) Txt.err(s, r); else Txt.ok(s, t.name() + " 님의 별칭을 삭제했습니다. (실제 닉네임으로 복구)");
    }

    private void cmdNickList(CommandSender s) {
        if (!Perm.nick(s)) { Txt.err(s, "권한이 없습니다."); return; }
        if (pl.names.all().isEmpty()) { Txt.info(s, "설정된 별칭이 없습니다."); return; }
        Txt.raw(s, "&6===== 별칭 목록 (" + pl.names.all().size() + ") =====");
        for (Map.Entry<UUID, String> e : pl.names.all().entrySet()) {
            Econ.Acc a = pl.econ.findByUuid(e.getKey());
            Txt.raw(s, "&e" + e.getValue() + " &7← &f" + (a == null ? e.getKey() : a.name()));
        }
    }

    // ================= 탭 완성 =================
    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String alias, String[] a) {
        String n = cmd.getName().toLowerCase();
        List<String> opts = new ArrayList<>();
        if (a.length == 1) {
            switch (n) {
                case "land" -> opts = List.of("구매", "판매", "정보", "목록", "경계", "친구", "설정");
                case "landadmin" -> opts = List.of("정보", "회수", "소유권", "목록", "가격설정");
                case "ah" -> opts = List.of("검색", "내상품", "등록");
                case "ahadmin" -> opts = List.of("목록", "삭제");
                case "noteadmin" -> opts = List.of("발행", "무효", "정보");
                case "ecoadmin" -> opts = List.of("리로드", "정보", "설정", "초기화");
                case "shopadmin" -> opts = List.of("카테고리추가", "카테고리삭제", "추가", "삭제", "구매가", "판매가", "한도", "이동", "페이지추가", "페이지삭제", "목록", "저장");
                case "money" -> opts = List.of("보내기", "지급", "차감", "설정");
                case "home" -> opts = List.of("설정", "삭제", "정보");
                case "moneyof", "pay", "givemoney", "takemoney", "tpa", "nickset", "nickdel" -> { for (Player p : Bukkit.getOnlinePlayers()) { opts.add(p.getName()); String al = pl.names.aliasOf(p.getUniqueId()); if (al != null) opts.add(al); } }
                default -> { }
            }
        } else if (a.length == 2 && n.equals("land") && a[0].equals("친구")) opts = List.of("추가", "삭제", "목록");
        else if (a.length == 2 && n.equals("shopadmin") && !a[0].equals("카테고리추가")) { for (ShopManager.Category c : pl.shop.categories()) opts.add(c.id); }
        String last = a.length == 0 ? "" : a[a.length - 1].toLowerCase();
        List<String> out = new ArrayList<>();
        for (String o : opts) if (o.toLowerCase().startsWith(last)) out.add(o);
        return out;
    }
}
