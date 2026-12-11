package sqlancer.dameng.ast;

import sqlancer.common.ast.newast.ColumnReferenceNode;
import sqlancer.dameng.DamengSchema.DamengColumn;

public class DamengColumnReference extends ColumnReferenceNode<DamengExpression, DamengColumn>
        implements DamengExpression {

    public DamengColumnReference(DamengColumn column) {
        super(column);
    }

}
