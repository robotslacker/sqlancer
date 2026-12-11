package sqlancer.dameng.ast;

/** A bare keyword argument, such as the unit of {@code DATEDIFF(DAY, a, b)}. */
public class DamengKeyword implements DamengExpression {

    private final String keyword;

    public DamengKeyword(String keyword) {
        this.keyword = keyword;
    }

    public String getKeyword() {
        return keyword;
    }

}
