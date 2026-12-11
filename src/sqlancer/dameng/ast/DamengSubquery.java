package sqlancer.dameng.ast;

/**
 * A subquery used as an expression: a scalar subquery "(SELECT ...)", "[NOT] EXISTS (SELECT ...)", or a comparison of a
 * value with the rows of a subquery, "x [NOT] IN (SELECT ...)" and "x op ANY|ALL (SELECT ...)".
 */
public class DamengSubquery implements DamengExpression {

    public enum Kind {
        SCALAR(""), EXISTS("EXISTS"), NOT_EXISTS("NOT EXISTS"), IN("IN"), NOT_IN("NOT IN"), ANY("ANY"), ALL("ALL");

        private final String text;

        Kind(String text) {
            this.text = text;
        }

        public String getText() {
            return text;
        }
    }

    private final Kind kind;
    private final DamengExpression left;
    private final String comparison;
    private final DamengSelect select;

    public DamengSubquery(Kind kind, DamengExpression left, String comparison, DamengSelect select) {
        this.kind = kind;
        this.left = left;
        this.comparison = comparison;
        this.select = select;
    }

    public static DamengSubquery scalar(DamengSelect select) {
        return new DamengSubquery(Kind.SCALAR, null, null, select);
    }

    public Kind getKind() {
        return kind;
    }

    // the compared value, for IN, NOT IN, ANY and ALL
    public DamengExpression getLeft() {
        return left;
    }

    // the comparison operator before ANY or ALL
    public String getComparison() {
        return comparison;
    }

    public DamengSelect getSelect() {
        return select;
    }

}
