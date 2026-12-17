package kr.ecowild;

import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/** 보관함: 관리자 회수/초기화 등으로 돌려줘야 하는 아이템을 DB 에 안전하게 보관 */
public final class Mail {
    private final EcoWild pl;
    private record Row(long id, byte[] data) { }

    public Mail(EcoWild pl) { this.pl = pl; }

    public static void add(Connection c, UUID owner, byte[] item, String reason) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement("INSERT INTO mailbox(owner_uuid,item,reason,created) VALUES(?,?,?,?)")) {
            ps.setString(1, owner.toString()); ps.setBytes(2, item); ps.setString(3, reason); ps.setLong(4, System.currentTimeMillis());
            ps.executeUpdate();
        }
    }

    public void deliver(Player p) {
        try {
            List<Row> rows = pl.db.tx(c -> {
                List<Row> l = new ArrayList<>();
                try (PreparedStatement ps = c.prepareStatement("SELECT id,item FROM mailbox WHERE owner_uuid=? ORDER BY id")) {
                    ps.setString(1, p.getUniqueId().toString());
                    try (ResultSet r = ps.executeQuery()) { while (r.next()) l.add(new Row(r.getLong(1), r.getBytes(2))); }
                }
                return l;
            });
            int given = 0;
            for (Row row : rows) {
                ItemStack it;
                try { it = ItemStack.deserializeBytes(row.data()); } catch (Exception ex) { continue; }
                if (!Inv.canFit(p.getInventory(), it, it.getAmount())) {
                    Txt.info(p, "인벤토리가 가득 차 보관함 아이템을 모두 받지 못했습니다. 공간을 비우고 /수령 을 입력하세요.");
                    break;
                }
                boolean removed = pl.db.tx(c -> {
                    try (PreparedStatement ps = c.prepareStatement("DELETE FROM mailbox WHERE id=?")) {
                        ps.setLong(1, row.id());
                        return ps.executeUpdate() == 1;
                    }
                });
                if (removed) { Inv.give(p, it, it.getAmount()); given++; }
            }
            if (given > 0) Txt.ok(p, "보관함에서 아이템 " + given + "건을 받았습니다.");
        } catch (Exception e) {
            pl.getLogger().log(Level.SEVERE, "보관함 수령 실패", e);
        }
    }
}
