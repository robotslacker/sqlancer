package sqlancer.dameng.ast;

import java.util.List;

/** A searched CASE: {@code CASE WHEN c1 THEN e1 ... [ELSE e] END}. */
public class DamengCaseOperation implements DamengExpression {

    private final List<DamengExpression> conditions;
    private final List<DamengExpression> expressions;
    private final DamengExpression elseExpr;

    public DamengCaseOperation(List<DamengExpression> conditions, List<DamengExpression> expressions,
            DamengExpression elseExpr) {
        if (conditions.size() != expressions.size() || conditions.isEmpty()) {
            throw new IllegalArgumentException();
        }
        this.conditions = conditions;
        this.expressions = expressions;
        this.elseExpr = elseExpr;
    }

    public List<DamengExpression> getConditions() {
        return conditions;
    }

    public List<DamengExpression> getExpressions() {
        return expressions;
    }

    public DamengExpression getElseExpr() {
        return elseExpr;
    }

}
