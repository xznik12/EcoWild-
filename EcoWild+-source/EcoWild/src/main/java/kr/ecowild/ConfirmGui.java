package kr.ecowild;

import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

/** 공용 확인 화면 (삭제 확인, 경매 구매 확인 등) */
public final class ConfirmGui extends Gui {
    private final ItemStack info;
    private final Runnable yes, no;
    private final String yesLabel;

    public ConfirmGui(EcoWild pl, Player viewer, String title, ItemStack info, String yesLabel, Runnable yes, Runnable no) {
        super(pl, viewer, title);
        this.info = info; this.yes = yes; this.no = no; this.yesLabel = yesLabel;
    }

    @Override
    protected void render() {
        fillBackground();
        inv.setItem(13, info);
        inv.setItem(29, Txt.icon(Material.LIME_CONCRETE, "&a" + yesLabel, "&7클릭하여 진행"));
        inv.setItem(33, Txt.icon(Material.RED_CONCRETE, "&c취소", "&7아무 것도 변경하지 않습니다"));
        inv.setItem(45, Txt.icon(Material.ARROW, "&e뒤로가기"));
    }

    @Override
    public void onClick(int slot, ClickType type) {
        if (slot == 29) yes.run();
        else if (slot == 33 || slot == 45) { if (no != null) no.run(); else viewer.closeInventory(); }
    }
}
