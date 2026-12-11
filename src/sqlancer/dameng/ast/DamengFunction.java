package sqlancer.dameng.ast;

import java.util.List;

import sqlancer.common.ast.newast.NewFunctionNode;

public class DamengFunction extends NewFunctionNode<DamengExpression, String> implements DamengExpression {

    public DamengFunction(List<DamengExpression> args, String name) {
        super(args, name);
    }

}
