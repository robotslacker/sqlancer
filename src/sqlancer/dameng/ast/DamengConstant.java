package sqlancer.dameng.ast;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;

/** A literal, kept as the text DM parses. */
public final class DamengConstant implements DamengExpression {

    private final String text;

    private DamengConstant(String text) {
        this.text = text;
    }

    public static DamengConstant createNull() {
        return new DamengConstant("NULL");
    }

    /**
     * A NULL of the given type, e.g. {@code CAST(NULL AS TIMESTAMP)}. A bare NULL is typed as a number in arithmetic,
     * so "NULL + 1" in a TIMESTAMP context is a type mismatch; and a CASE whose branches are all bare NULLs is not
     * BOOLEAN and is rejected as a condition.
     *
     * @param sqlType
     *            the DM type name
     *
     * @return the typed NULL literal
     */
    public static DamengConstant createTypedNull(String sqlType) {
        return new DamengConstant("CAST(NULL AS " + sqlType + ")");
    }

    public static DamengConstant createInt(long value) {
        return new DamengConstant(Long.toString(value));
    }

    public static DamengConstant createDecimal(BigDecimal value) {
        return new DamengConstant(value.toPlainString());
    }

    public static DamengConstant createDouble(double value) {
        if (Double.isNaN(value) || Double.isInfinite(value)) {
            throw new IllegalArgumentException(Double.toString(value));
        }
        // DM reads an exponent literal (1.5E3) as a DOUBLE and a plain one (1500.0) as a DECIMAL
        return new DamengConstant(String.valueOf(value).contains("E") ? String.valueOf(value) : value + "E0");
    }

    public static DamengConstant createBoolean(boolean value) {
        return new DamengConstant(value ? "TRUE" : "FALSE");
    }

    public static DamengConstant createDate(LocalDate date) {
        return new DamengConstant("DATE '" + formatDate(date) + "'");
    }

    public static DamengConstant createTime(LocalTime time) {
        return new DamengConstant("TIME '" + formatTime(time) + "'");
    }

    public static DamengConstant createTimestamp(LocalDate date, LocalTime time) {
        return new DamengConstant("TIMESTAMP '" + formatDate(date) + " " + formatTime(time) + "'");
    }

    private static String formatDate(LocalDate date) {
        return String.format("%04d-%02d-%02d", date.getYear(), date.getMonthValue(), date.getDayOfMonth());
    }

    // HH:MM:SS with up to six fractional digits (DM's maximum), without trailing zeros
    private static String formatTime(LocalTime time) {
        String s = String.format("%02d:%02d:%02d", time.getHour(), time.getMinute(), time.getSecond());
        int micros = time.getNano() / 1000;
        if (micros != 0) {
            s += "." + String.format("%06d", micros).replaceAll("0+$", "");
        }
        return s;
    }

    public boolean isNull() {
        return "NULL".equals(text) || text.startsWith("CAST(NULL ");
    }

    public static DamengConstant createString(String value) {
        return new DamengConstant("'" + value.replace("'", "''") + "'");
    }

    @Override
    public String toString() {
        return text;
    }

}
