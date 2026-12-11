package sqlancer.dameng.ast;

import java.util.List;

import sqlancer.common.ast.newast.NewInOperatorNode;

public class DamengInOperation extends NewInOperatorNode<DamengExpression> implements DamengExpression {

    public DamengInOperation(DamengExpression left, List<DamengExpression> right, boolean isNegated) {
        super(left, right, isNegated);
    }

}
