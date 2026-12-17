package kr.ecowild;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ParseTest {
    @Test void priceAcceptsPlainAndFormatted() {
        assertEquals(4000L, Parse.price("4000", 1_000_000, false));
        assertEquals(4000L, Parse.price("4,000원", 1_000_000, false));
        assertEquals(0L, Parse.price("0", 1_000_000, false));
    }
    @Test void priceRejectsInvalid() {
        assertNull(Parse.price("-5", 1_000_000, true));
        assertNull(Parse.price("abc", 1_000_000, false));
        assertNull(Parse.price("", 1_000_000, false));
        assertNull(Parse.price(null, 1_000_000, false));
        assertNull(Parse.price("1000001", 1_000_000, false));
        assertNull(Parse.price("99999999999999999999", Long.MAX_VALUE, false));
        assertNull(Parse.price("-1", 1_000_000, false));
    }
    @Test void minusOneOnlyWhenDisabledAllowed() { assertEquals(-1L, Parse.price("-1", 1_000_000, true)); }
    @Test void aliasValidation() {
        assertTrue(Parse.validAlias("철수"));
        assertTrue(Parse.validAlias("Player_1"));
        assertFalse(Parse.validAlias("철 수"));
        assertFalse(Parse.validAlias("&c철수"));
        assertFalse(Parse.validAlias(""));
        assertFalse(Parse.validAlias("a".repeat(17)));
    }
    @Test void categoryIdValidation() { assertTrue(Parse.validId("ore_1")); assertFalse(Parse.validId("Ore")); assertFalse(Parse.validId("a.b")); }

    @Test void escrowRoundTrip() throws IOException {
        List<byte[]> in = List.of(new byte[]{1, 2, 3}, new byte[]{}, new byte[]{9});
        List<byte[]> out = Escrow.unpack(Escrow.pack(in));
        assertEquals(3, out.size());
        assertArrayEquals(in.get(0), out.get(0));
        assertArrayEquals(in.get(1), out.get(1));
        assertArrayEquals(in.get(2), out.get(2));
    }
    @Test void escrowRejectsCorrupt() { assertThrows(IOException.class, () -> Escrow.unpack(new byte[]{127, 127, 127, 127})); }
}
