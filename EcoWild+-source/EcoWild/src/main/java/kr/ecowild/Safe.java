package kr.ecowild;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;

import java.util.EnumSet;
import java.util.Set;

/** 순간이동 안전 위치 검사 (홈 / TOP 공용) */
public final class Safe {
    private Safe() { }

    private static final Set<Material> BAD = EnumSet.of(
        Material.LAVA, Material.FIRE, Material.SOUL_FIRE, Material.CAMPFIRE, Material.SOUL_CAMPFIRE,
        Material.SWEET_BERRY_BUSH, Material.WITHER_ROSE, Material.POWDER_SNOW, Material.COBWEB, Material.CACTUS,
        Material.MAGMA_BLOCK, Material.NETHER_PORTAL, Material.END_PORTAL, Material.END_GATEWAY,
        Material.POINTED_DRIPSTONE, Material.LAVA_CAULDRON);

    private static boolean free(Block b) { return b.isPassable() && !b.isLiquid() && !BAD.contains(b.getType()); }
    private static boolean ground(Block b) { return b.getType().isSolid() && !b.isLiquid() && !BAD.contains(b.getType()); }

    /** feet 위치(블록 좌표 기준)에 서도 안전한가: 발/머리 공간이 비어 있고 발밑이 단단하며 주변에 용암·불이 없음 */
    public static boolean isSafe(World w, int x, int y, int z) {
        if (y <= w.getMinHeight() + 1 || y + 2 >= w.getMaxHeight()) return false;
        Block feet = w.getBlockAt(x, y, z);
        if (!free(feet) || !free(feet.getRelative(BlockFace.UP)) || !ground(feet.getRelative(BlockFace.DOWN))) return false;
        for (BlockFace f : new BlockFace[]{BlockFace.NORTH, BlockFace.SOUTH, BlockFace.EAST, BlockFace.WEST}) {
            Material m = feet.getRelative(f).getType();
            if (m == Material.LAVA || m == Material.FIRE || m == Material.SOUL_FIRE) return false;
        }
        return true;
    }

    private static Location center(World w, int x, int y, int z, float yaw, float pitch) {
        return new Location(w, x + 0.5, y, z + 0.5, yaw, pitch);
    }

    /** 저장된 위치 주변(상하 ±2, 수평 ±1)에서 안전한 곳을 찾는다. 없으면 null */
    public static Location near(Location base) {
        World w = base.getWorld();
        if (w == null) return null;
        int bx = base.getBlockX(), by = base.getBlockY(), bz = base.getBlockZ();
        int[] dys = {0, 1, -1, 2, -2};
        int[][] dxz = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
        for (int[] d : dxz) for (int dy : dys)
            if (isSafe(w, bx + d[0], by + dy, bz + d[1])) return center(w, bx + d[0], by + dy, bz + d[1], base.getYaw(), base.getPitch());
        return null;
    }

    /** /top 대상 위치. 현재 위치보다 높은 안전 지점만 반환(없으면 null) */
    public static Location top(Location cur) {
        World w = cur.getWorld();
        int x = cur.getBlockX(), z = cur.getBlockZ(), cy = cur.getBlockY();
        switch (w.getEnvironment()) {
            case NETHER -> {
                int roof = Math.min(w.getMaxHeight(), 127);   // 네더 천장(바위) 아래에서만 탐색
                for (int y = roof - 2; y > cy; y--) if (isSafe(w, x, y, z)) return center(w, x, y, z, cur.getYaw(), cur.getPitch());
                return null;
            }
            default -> {
                int top = w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
                int[][] dxz = {{0, 0}, {1, 0}, {-1, 0}, {0, 1}, {0, -1}, {1, 1}, {1, -1}, {-1, 1}, {-1, -1}};
                for (int[] d : dxz) {
                    int tx = x + d[0], tz = z + d[1];
                    int ty = (d[0] == 0 && d[1] == 0) ? top : w.getHighestBlockYAt(tx, tz, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1;
                    if (ty > cy && isSafe(w, tx, ty, tz)) return center(w, tx, ty, tz, cur.getYaw(), cur.getPitch());
                }
                return null;
            }
        }
    }
}
