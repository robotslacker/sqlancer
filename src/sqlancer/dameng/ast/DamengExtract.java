package sqlancer.dameng.ast;

/** {@code EXTRACT(field FROM expr)}. */
public class DamengExtract implements DamengExpression {

    public enum Field {
        YEAR, MONTH, DAY, HOUR, MINUTE, SECOND
    }

    private final Field field;
    private final DamengExpression expr;

    public DamengExtract(Field field, DamengExpression expr) {
        this.field = field;
        this.expr = expr;
    }

    public Field getField() {
        return field;
    }

    public DamengExpression getExpr() {
        return expr;
    }

}
