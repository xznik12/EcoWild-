package kr.ecowild;

/** 숫자 입력 검증 (순수 Java: 단위 테스트 대상) */
public final class Parse {
    private Parse() { }

    /** 유효하면 값, 아니면 null. allowDisabled=true 이면 "-1"(불가) 허용. */
    public static Long price(String s, long max, boolean allowDisabled) {
        if (s == null) return null;
        String t = s.trim().replace(",", "").replace("원", "").replace(" ", "");
        if (t.isEmpty() || t.length() > 18) return null;
        try {
            long v = Long.parseLong(t);
            if (v == -1 && allowDisabled) return -1L;
            if (v < 0 || v > max) return null;
            return v;
        } catch (NumberFormatException e) { return null; }
    }

    public static boolean validAlias(String s) { return s != null && s.matches("^[\\p{L}\\p{N}_]{1,16}$"); }
    public static boolean validId(String s) { return s != null && s.matches("[a-z0-9_]{1,24}"); }
}
