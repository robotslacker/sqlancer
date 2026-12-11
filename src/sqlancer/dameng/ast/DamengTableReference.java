package sqlancer.dameng.ast;

import sqlancer.common.ast.newast.TableReferenceNode;
import sqlancer.dameng.DamengSchema.DamengTable;

public class DamengTableReference extends TableReferenceNode<DamengExpression, DamengTable>
        implements DamengExpression {

    public DamengTableReference(DamengTable table) {
        super(table);
    }

}
