package kr.ecowild;

import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.entity.*;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.*;
import org.bukkit.event.entity.EntityChangeBlockEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.hanging.HangingBreakByEntityEvent;
import org.bukkit.event.hanging.HangingPlaceEvent;
import org.bukkit.event.inventory.InventoryMoveItemEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.player.*;
import org.bukkit.event.world.StructureGrowEvent;
import org.bukkit.Location;
import org.bukkit.event.Event;
import org.bukkit.event.block.Action;

import java.util.UUID;

/** 토지 보호. 모든 판정은 메모리 캐시만 사용한다(DB 접근 없음). */
public final class LandListener implements Listener {
    private final EcoWild pl;
    private final LandManager land;

    public LandListener(EcoWild pl) { this.pl = pl; this.land = pl.land; }

    private boolean deny(Player p, Block b) {
        if (b == null || land.canAccess(p, b)) return false;
        land.notifyDenied(p, b);
        return true;
    }
    private UUID ownerOf(Block b) { LandManager.Land l = land.at(b); return l == null ? null : l.owner(); }
    private UUID ownerOf(Location l) { LandManager.Land x = land.at(l); return x == null ? null : x.owner(); }
    private static boolean eq(UUID a, UUID b) { return a == null ? b == null : a.equals(b); }
    private Player actor(Entity e) {
        if (e instanceof Player p) return p;
        if (e instanceof Projectile pr && pr.getShooter() instanceof Player p) return p;
        return null;
    }
    private boolean claimedFlag(String key) { return pl.landCfg().getBoolean("protection." + key, true); }

    // ----- 블록 -----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) { if (deny(e.getPlayer(), e.getBlock())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) { if (deny(e.getPlayer(), e.getBlockPlaced())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent e) {
        if (deny(e.getPlayer(), e.getBlock()) || deny(e.getPlayer(), e.getBlockClicked())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent e) {
        if (deny(e.getPlayer(), e.getBlock()) || deny(e.getPlayer(), e.getBlockClicked())) e.setCancelled(true);
    }

    /** 상자/셜커/화로/작업대/문/버튼/레버/레드스톤 장치/농작물(수확·밟기)/액자 등 모든 블록 상호작용 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        Block b = e.getClickedBlock();
        if (b == null) return;
        Action a = e.getAction();
        if (a == Action.RIGHT_CLICK_BLOCK || a == Action.PHYSICAL) {
            if (deny(e.getPlayer(), b)) e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onIgnite(BlockIgniteEvent e) {
        Player p = e.getPlayer();
        if (p != null) { if (deny(p, e.getBlock())) e.setCancelled(true); return; }
        if (claimedFlag("fire") && land.at(e.getBlock()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBurn(BlockBurnEvent e) { if (claimedFlag("fire") && land.at(e.getBlock()) != null) e.setCancelled(true); }

    // ----- 엔티티 -----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent e) {
        Entity t = e.getRightClicked();
        if (t instanceof Player) return;
        if (deny(e.getPlayer(), t.getLocation().getBlock())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onArmorStand(PlayerArmorStandManipulateEvent e) {
        if (deny(e.getPlayer(), e.getRightClicked().getLocation().getBlock())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageByEntityEvent e) {
        Entity v = e.getEntity();
        if (v instanceof Player || v instanceof Monster) return;
        Player p = actor(e.getDamager());
        Block b = v.getLocation().getBlock();
        if (p != null) { if (deny(p, b)) e.setCancelled(true); return; }
        // 플레이어가 아닌 가해자(폭발물, 몬스터 등)가 보호 대상(동물, 액자, 갑옷 거치대 등)을 해치는 것도 방지
        if (land.at(b) != null && !(e.getDamager() instanceof Monster)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingBreak(HangingBreakByEntityEvent e) {
        Player p = actor(e.getRemover());
        Block b = e.getEntity().getLocation().getBlock();
        if (p != null) { if (deny(p, b)) e.setCancelled(true); return; }
        if (land.at(b) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHangingPlace(HangingPlaceEvent e) {
        Player p = e.getPlayer();
        if (p != null && deny(p, e.getEntity().getLocation().getBlock())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityChangeBlock(EntityChangeBlockEvent e) {
        if (e.getEntity() instanceof Player || e.getEntity() instanceof FallingBlock) return;
        if (land.at(e.getBlock()) != null) e.setCancelled(true);   // 엔더맨/좀비 문 부수기/농지 밟기/와서 등
    }

    // ----- 폭발 -----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onEntityExplode(EntityExplodeEvent e) {
        if (claimedFlag("explosions")) e.blockList().removeIf(b -> land.at(b) != null);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        if (claimedFlag("explosions")) e.blockList().removeIf(b -> land.at(b) != null);
    }

    // ----- 피스톤 -----
    private boolean pistonViolates(Block piston, java.util.List<Block> moved, BlockFace dir) {
        UUID po = ownerOf(piston);
        if (!eq(ownerOf(piston.getRelative(dir)), po) && ownerOf(piston.getRelative(dir)) != null) return true;
        for (Block b : moved) {
            UUID a = ownerOf(b), c = ownerOf(b.getRelative(dir)), d = ownerOf(b.getRelative(dir.getOppositeFace()));
            if (a != null && !a.equals(po)) return true;
            if (c != null && !c.equals(po)) return true;
            if (d != null && !d.equals(po)) return true;
        }
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonExtend(BlockPistonExtendEvent e) { if (pistonViolates(e.getBlock(), e.getBlocks(), e.getDirection())) e.setCancelled(true); }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPistonRetract(BlockPistonRetractEvent e) { if (pistonViolates(e.getBlock(), e.getBlocks(), e.getDirection())) e.setCancelled(true); }

    // ----- 물/용암, 디스펜서 -----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        Block from = e.getBlock(), to = e.getToBlock();
        if ((from.getX() >> 4) == (to.getX() >> 4) && (from.getZ() >> 4) == (to.getZ() >> 4)) return;
        UUID t = ownerOf(to);
        if (t != null && !t.equals(ownerOf(from))) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDispense(BlockDispenseEvent e) {
        Block d = e.getBlock();
        if (!(d.getBlockData() instanceof Directional dir)) return;
        Block target = d.getRelative(dir.getFacing());
        UUID t = ownerOf(target);
        if (t != null && !t.equals(ownerOf(d))) e.setCancelled(true);
    }

    // ----- 호퍼 -----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopper(InventoryMoveItemEvent e) {
        Location s = e.getSource().getLocation(), d = e.getDestination().getLocation();
        if (s == null || d == null) return;
        UUID so = ownerOf(s);
        if (so != null && !so.equals(ownerOf(d))) e.setCancelled(true);       // 소유 토지의 보관함에서 다른 곳으로 빼가기 차단
        else if (so == null) {
            UUID dO = ownerOf(d);
            if (dO != null) e.setCancelled(true);                               // 야생 호퍼가 소유 토지 보관함으로 넣는 것도 차단
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent e) {
        Location h = e.getInventory().getLocation();
        if (h == null) return;
        UUID io = ownerOf(e.getItem().getLocation());
        if (io != null && !io.equals(ownerOf(h))) e.setCancelled(true);
    }

    // ----- 나무 성장 -----
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onGrow(StructureGrowEvent e) {
        UUID base = ownerOf(e.getLocation());
        e.getBlocks().removeIf(s -> { UUID o = ownerOf(s.getBlock()); return o != null && !o.equals(base); });
    }
}
