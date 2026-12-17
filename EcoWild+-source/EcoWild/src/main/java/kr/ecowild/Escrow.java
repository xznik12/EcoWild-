package kr.ecowild;

import org.bukkit.inventory.ItemStack;

import java.io.*;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Level;

/**
 * 입력형 GUI(모두 판매/물품 등록)에 들어간 아이템의 DB 사본.
 * GUI 내용이 바뀔 때마다 갱신되고, 정상 종료 시 삭제된다. 서버가 비정상 종료되어 남아 있으면
 * 다음 시작 때 소유자의 보관함(mailbox)으로 옮겨 아이템 유실을 막는다.
 */
public final class Escrow {
    private Escrow() { }

    public static byte[] pack(List<byte[]> items) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        try (DataOutputStream d = new DataOutputStream(bo)) {
            d.writeInt(items.size());
            for (byte[] b : items) { d.writeInt(b.length); d.write(b); }
        }
        return bo.toByteArray();
    }

    public static List<byte[]> unpack(byte[] data) throws IOException {
        List<byte[]> out = new ArrayList<>();
        try (DataInputStream d = new DataInputStream(new ByteArrayInputStream(data))) {
            int n = d.readInt();
            if (n < 0 || n > 10_000) throw new IOException("invalid count");
            for (int i = 0; i < n; i++) {
                int len = d.readInt();
                if (len < 0 || len > 4_000_000) throw new IOException("invalid length");
                byte[] b = new byte[len]; d.readFully(b); out.add(b);
            }
        }
        return out;
    }

    public static void save(EcoWild pl, UUID u, String kind, List<ItemStack> items) {
        try {
            List<byte[]> raw = new ArrayList<>();
            for (ItemStack i : items) raw.add(i.serializeAsBytes());
            byte[] data = pack(raw);
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO escrow(uuid,kind,data,ts) VALUES(?,?,?,?)")) {
                    ps.setString(1, u.toString()); ps.setString(2, kind); ps.setBytes(3, data); ps.setLong(4, System.currentTimeMillis());
                    ps.executeUpdate();
                }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "에스크로 저장 실패", e); }
    }

    public static void clear(EcoWild pl, UUID u) {
        try {
            pl.db.tx(c -> {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM escrow WHERE uuid=?")) { ps.setString(1, u.toString()); ps.executeUpdate(); }
                return null;
            });
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "에스크로 삭제 실패", e); }
    }

    /** 시작 시 호출: 비정상 종료로 남은 아이템을 보관함으로 이동 */
    public static void recoverAll(EcoWild pl) {
        try {
            int n = pl.db.tx(c -> {
                int cnt = 0;
                try (PreparedStatement ps = c.prepareStatement("SELECT uuid,data FROM escrow"); ResultSet r = ps.executeQuery()) {
                    while (r.next()) {
                        UUID u = UUID.fromString(r.getString(1));
                        try { for (byte[] b : unpack(r.getBytes(2))) { Mail.add(c, u, b, "ESCROW_RECOVER"); cnt++; } }
                        catch (IOException ex) { pl.getLogger().warning("손상된 에스크로 데이터: " + u); }
                    }
                }
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM escrow")) { ps.executeUpdate(); }
                return cnt;
            });
            if (n > 0) pl.getLogger().warning("[에스크로] 비정상 종료로 남은 아이템 " + n + "개를 보관함으로 복구했습니다.");
        } catch (Exception e) { pl.getLogger().log(Level.SEVERE, "에스크로 복구 실패", e); }
    }

    /** 거래 트랜잭션 안에서 에스크로 내용을 함께 갱신 (돈 지급과 아이템 제거가 같은 커밋으로 묶임) */
    public static void write(java.sql.Connection c, UUID u, String kind, List<ItemStack> items) throws java.sql.SQLException {
        try {
            if (items.isEmpty()) {
                try (PreparedStatement ps = c.prepareStatement("DELETE FROM escrow WHERE uuid=?")) { ps.setString(1, u.toString()); ps.executeUpdate(); }
                return;
            }
            List<byte[]> raw = new ArrayList<>();
            for (ItemStack i : items) raw.add(i.serializeAsBytes());
            byte[] data = pack(raw);
            try (PreparedStatement ps = c.prepareStatement("INSERT OR REPLACE INTO escrow(uuid,kind,data,ts) VALUES(?,?,?,?)")) {
                ps.setString(1, u.toString()); ps.setString(2, kind); ps.setBytes(3, data); ps.setLong(4, System.currentTimeMillis());
                ps.executeUpdate();
            }
        } catch (IOException e) { throw new java.sql.SQLException(e); }
    }
}
