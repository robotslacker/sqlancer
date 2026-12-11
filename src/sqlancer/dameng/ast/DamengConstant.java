package sqlancer.dameng.ast;

import java.math.BigDecimal;

/** A literal, kept as the text DM parses. */
public final class DamengConstant implements DamengExpression {

    private final String text;

    private DamengConstant(String text) {
        this.text = text;
    }

    public static DamengConstant createNull() {
        return new DamengConstant("NULL");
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

    public static DamengConstant createString(String value) {
        return new DamengConstant("'" + value.replace("'", "''") + "'");
    }

    @Override
    public String toString() {
        return text;
    }

}
