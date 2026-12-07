package com.saltgranule.smpcore.economy;

import java.math.BigDecimal;
import java.util.Locale;

/** Money is stored as whole cents in a long, so there are no rounding errors. */
public final class Money {

    private Money() { }

    /** "12.5" → 1250. Throws IllegalArgumentException for anything that isn't a plain amount with at most 2 decimals. */
    public static long parse(String input) {
        try {
            return new BigDecimal(input.replace(",", "")).movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) {
            throw new IllegalArgumentException("Not a valid amount: " + input);
        }
    }

    /** Short form for lists: 1245000 → "$12.45K", 99950 → "$999.50". */
    public static String compact(long cents) {
        double dollars = cents / 100.0;
        String[] units = {"K", "M", "B", "T"};
        int u = -1;
        while (Math.abs(dollars) >= 1000 && u < units.length - 1) {
            dollars /= 1000;
            u++;
        }
        return u < 0 ? format(cents) : String.format(Locale.US, "$%.2f%s", dollars, units[u]);
    }

    /** 1245000 → "$12,450.00" */
    public static String format(long cents) {
        return String.format(Locale.US, "$%,.2f", BigDecimal.valueOf(cents, 2));
    }
}
