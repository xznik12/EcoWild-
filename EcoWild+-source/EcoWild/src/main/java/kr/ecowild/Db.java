package kr.ecowild;

import java.io.File;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/** SQLite 단일 커넥션. 모든 접근은 메인 스레드 + synchronized 트랜잭션으로 직렬화된다. */
public final class Db {
    private final Connection conn;

    public interface Work<T> { T run(Connection c) throws SQLException; }

    /** 트랜잭션 도중 업무 규칙 위반으로 롤백할 때 사용 */
    public static final class Abort extends RuntimeException {
        public final String code;
        public Abort(String code) { super(code, null, false, false); this.code = code; }
    }

    private static final String[] SCHEMA = {
        "CREATE TABLE IF NOT EXISTS accounts(uuid TEXT PRIMARY KEY, name TEXT NOT NULL, name_lower TEXT NOT NULL, balance INTEGER NOT NULL DEFAULT 0 CHECK(balance>=0), created INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS idx_acc_name ON accounts(name_lower)",
        "CREATE INDEX IF NOT EXISTS idx_acc_bal ON accounts(balance)",
        "CREATE TABLE IF NOT EXISTS tx_log(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, type TEXT NOT NULL, from_uuid TEXT, to_uuid TEXT, amount INTEGER NOT NULL, memo TEXT)",
        "CREATE TABLE IF NOT EXISTS notes(id TEXT PRIMARY KEY, amount INTEGER NOT NULL, issuer_uuid TEXT, issuer_name TEXT, admin INTEGER NOT NULL DEFAULT 0, created INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'ACTIVE', used_by TEXT, used_at INTEGER)",
        "CREATE TABLE IF NOT EXISTS auctions(id INTEGER PRIMARY KEY AUTOINCREMENT, seller_uuid TEXT NOT NULL, seller_name TEXT NOT NULL, item BLOB NOT NULL, search TEXT NOT NULL, amount INTEGER NOT NULL, price INTEGER NOT NULL, created INTEGER NOT NULL, status TEXT NOT NULL DEFAULT 'ACTIVE', buyer_uuid TEXT, buyer_name TEXT, closed_at INTEGER, fee INTEGER)",
        "CREATE INDEX IF NOT EXISTS idx_auc_status ON auctions(status, price)",
        "CREATE INDEX IF NOT EXISTS idx_auc_seller ON auctions(seller_uuid, status)",
        "CREATE TABLE IF NOT EXISTS mailbox(id INTEGER PRIMARY KEY AUTOINCREMENT, owner_uuid TEXT NOT NULL, item BLOB NOT NULL, reason TEXT, created INTEGER NOT NULL)",
        "CREATE INDEX IF NOT EXISTS idx_mail_owner ON mailbox(owner_uuid)",
        "CREATE TABLE IF NOT EXISTS shop_sold(uuid TEXT NOT NULL, material TEXT NOT NULL, day INTEGER NOT NULL, qty INTEGER NOT NULL, PRIMARY KEY(uuid, material, day))",
        "CREATE TABLE IF NOT EXISTS lands(world TEXT NOT NULL, cx INTEGER NOT NULL, cz INTEGER NOT NULL, owner_uuid TEXT NOT NULL, owner_name TEXT NOT NULL, bought_at INTEGER NOT NULL, price INTEGER NOT NULL, PRIMARY KEY(world, cx, cz))",
        "CREATE INDEX IF NOT EXISTS idx_land_owner ON lands(owner_uuid)",
        "CREATE TABLE IF NOT EXISTS land_trust(owner_uuid TEXT NOT NULL, friend_uuid TEXT NOT NULL, friend_name TEXT NOT NULL, PRIMARY KEY(owner_uuid, friend_uuid))",
        "CREATE TABLE IF NOT EXISTS land_log(id INTEGER PRIMARY KEY AUTOINCREMENT, ts INTEGER NOT NULL, type TEXT NOT NULL, world TEXT, cx INTEGER, cz INTEGER, uuid TEXT, name TEXT, amount INTEGER)",
        "CREATE TABLE IF NOT EXISTS homes(uuid TEXT NOT NULL, name TEXT NOT NULL, world TEXT NOT NULL, x REAL NOT NULL, y REAL NOT NULL, z REAL NOT NULL, yaw REAL, pitch REAL, created INTEGER, PRIMARY KEY(uuid, name))",
        "CREATE TABLE IF NOT EXISTS aliases(uuid TEXT PRIMARY KEY, alias TEXT NOT NULL, alias_lower TEXT NOT NULL UNIQUE, set_by TEXT, ts INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS escrow(uuid TEXT PRIMARY KEY, kind TEXT, data BLOB NOT NULL, ts INTEGER NOT NULL)"
    };

    /** 컬럼 추가 마이그레이션: 이미 있으면 무시. 기존 데이터는 절대 삭제/초기화하지 않는다. */
    private static final String[] MIGRATIONS = {
        "ALTER TABLE auctions ADD COLUMN expires INTEGER"
    };

    public Db(File file) throws Exception {
        Class.forName("org.sqlite.JDBC");
        conn = DriverManager.getConnection("jdbc:sqlite:" + file.getAbsolutePath());
        try (Statement s = conn.createStatement()) {
            s.execute("PRAGMA journal_mode=WAL");
            s.execute("PRAGMA synchronous=FULL");
            s.execute("PRAGMA busy_timeout=5000");
            for (String q : SCHEMA) s.execute(q);
            for (String q : MIGRATIONS) {
                try { s.execute(q); } catch (SQLException ignore) { /* duplicate column = 이미 적용됨 */ }
            }
        }
    }

    public synchronized <T> T tx(Work<T> w) throws SQLException {
        boolean prev = conn.getAutoCommit();
        conn.setAutoCommit(false);
        try {
            T r = w.run(conn);
            conn.commit();
            return r;
        } catch (SQLException | RuntimeException e) {
            try { conn.rollback(); } catch (SQLException ignore) { }
            throw e;
        } finally {
            try { conn.setAutoCommit(prev); } catch (SQLException ignore) { }
        }
    }

    public synchronized void close() {
        try { conn.close(); } catch (SQLException ignore) { }
    }
}
