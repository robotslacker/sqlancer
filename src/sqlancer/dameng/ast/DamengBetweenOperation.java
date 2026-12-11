package sqlancer.dameng.ast;

import sqlancer.common.ast.newast.NewBetweenOperatorNode;

public class DamengBetweenOperation extends NewBetweenOperatorNode<DamengExpression> implements DamengExpression {

    public DamengBetweenOperation(DamengExpression left, DamengExpression middle, DamengExpression right,
            boolean isTrue) {
        super(left, middle, right, isTrue);
    }

}
