package kr.ecowild;

import org.bukkit.command.CommandSender;

/** 관리자 권한 검사 (명령어 + GUI 클릭 + 데이터 수정 시점마다 호출) */
public final class Perm {
    private Perm() { }
    public static boolean admin(CommandSender s) { return s.hasPermission("ecowild.admin"); }
    public static boolean shop(CommandSender s) { return admin(s) || s.hasPermission("ecowild.shop.admin") || s.hasPermission("ecowild.admin.shop"); }
    public static boolean land(CommandSender s) { return admin(s) || s.hasPermission("ecowild.land.admin") || s.hasPermission("ecowild.admin.land"); }
    public static boolean nick(CommandSender s) { return admin(s) || s.hasPermission("ecowild.nickname.admin"); }
    public static boolean money(CommandSender s) { return admin(s) || s.hasPermission("ecowild.admin.money"); }
}
