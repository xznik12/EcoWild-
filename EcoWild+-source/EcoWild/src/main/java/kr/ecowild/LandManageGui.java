package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;

import java.util.ArrayList;
import java.util.List;

/** 땅 관리: 소유 정보, 플레이어 초대(허용), 권한 제거, 땅 판매. (/땅 설정, /땅 관리) */
public final class LandManageGui extends Gui {
    private final List<String> trusted = new ArrayList<>();

    public LandManageGui(EcoWild pl, Player viewer) { super(pl, viewer, title(pl, "landmanage", "&8[ &6땅 관리 &8]")); }

    @Override
    protected void render() {
        fillBackground();
        trusted.clear();
        trusted.addAll(pl.land.trustNames(viewer.getUniqueId()));
        LandManager.Land here = pl.land.at(viewer.getLocation());
        int owned = pl.land.count(viewer.getUniqueId());
        inv.setItem(4, Txt.icon(Material.GRASS_BLOCK, "&a내 토지 정보", "&7보유 청크: &f" + owned + " / " + pl.landCfg().getInt("limits.max-chunks-per-player", 30),
            "&7다음 청크 가격: &f" + Txt.money(pl.land.priceFor(owned)), "&7청크 크기: &f16 x 16 (전체 높이)",
            "&7현재 위치: " + (here == null ? "&f주인 없는 땅" : "&f" + pl.names.display(here.owner(), here.ownerName()) + "님의 땅")));
        inv.setItem(11, Txt.icon(Material.EMERALD, "&a플레이어 초대(허용)", "&7내 모든 땅에서 활동할 수 있게 허용", "&7클릭 후 닉네임/별칭을 채팅 입력"));
        inv.setItem(13, Txt.icon(Material.ENDER_EYE, "&e경계 표시 켜기/끄기"));
        inv.setItem(15, Txt.icon(Material.RED_CONCRETE, "&c현재 위치 땅 판매", "&7구매가의 " + pl.landCfg().getInt("sell-refund-percent", 50) + "% 환불", "&7내 땅 위에 서서 클릭"));
        for (int i = 0; i < Math.min(trusted.size(), 18); i++)
            inv.setItem(27 + i, Txt.icon(Material.PLAYER_HEAD, "&f" + trusted.get(i), "&c클릭: 허용 해제"));
        inv.setItem(22, Txt.icon(Material.BOOK, "&f허용된 플레이어 (" + trusted.size() + "명)", "&7아래 목록에서 클릭하면 허용이 해제됩니다"));
        inv.setItem(45, Txt.icon(Material.ARROW, "&e뒤로가기"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (slot == 45) { new LandGui(pl, viewer).open(); return; }
        if (slot == 13) { boolean on = pl.land.toggleBorder(viewer); Txt.info(viewer, on ? "토지 경계 표시를 켰습니다." : "토지 경계 표시를 껐습니다."); return; }
        if (slot == 11) {
            pl.prompts.ask(viewer, "허용할 플레이어의 닉네임(또는 별칭)을 입력하세요.", s -> {
                if (s != null) {
                    Econ.Acc t = pl.names.findAcc(s);
                    if (t == null) Txt.err(viewer, "존재하지 않는 플레이어입니다.");
                    else { String r = pl.land.addTrust(viewer.getUniqueId(), t.uuid(), t.name()); if (r != null) Txt.err(viewer, r); else Txt.ok(viewer, pl.names.of(t) + "님을 허용했습니다."); }
                }
                if (viewer.isOnline()) new LandManageGui(pl, viewer).open();
            });
            return;
        }
        if (slot == 15) {
            LandManager.Land l = pl.land.at(viewer.getLocation());
            if (l == null || !l.owner().equals(viewer.getUniqueId())) { Txt.err(viewer, "내 땅 위에서만 판매할 수 있습니다."); return; }
            new ConfirmGui(pl, viewer, "&8[ &c땅 판매 확인 &8]", Txt.icon(Material.GRASS_BLOCK, "&f청크 (" + l.cx() + ", " + l.cz() + ")", "&c판매하면 보호가 해제됩니다"), "판매",
                () -> { pl.land.sell(viewer); new LandManageGui(pl, viewer).open(); }, () -> new LandManageGui(pl, viewer).open()).open();
            return;
        }
        if (slot >= 27 && slot < 45 && slot - 27 < trusted.size()) {
            String name = trusted.get(slot - 27);
            Econ.Acc t = pl.econ.find(name);
            if (t != null) { String r = pl.land.removeTrust(viewer.getUniqueId(), t.uuid()); if (r != null) Txt.err(viewer, r); else Txt.ok(viewer, name + " 님의 허용을 해제했습니다."); }
            render();
        }
    }
}
