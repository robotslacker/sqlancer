package sqlancer.dameng.ast;

import sqlancer.Randomly;
import sqlancer.common.ast.newast.Join;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengTable;

public class DamengJoin implements DamengExpression, Join<DamengExpression, DamengTable, DamengColumn> {

    public enum JoinType {
        INNER("INNER JOIN"), LEFT("LEFT OUTER JOIN"), RIGHT("RIGHT OUTER JOIN"), FULL("FULL OUTER JOIN"),
        CROSS("CROSS JOIN");

        private final String text;

        JoinType(String text) {
            this.text = text;
        }

        public String getText() {
            return text;
        }

        public static JoinType getRandom() {
            return Randomly.fromOptions(values());
        }
    }

    private final DamengTableReference leftTable;
    private final DamengTableReference rightTable;
    private final JoinType joinType;
    private DamengExpression onCondition;

    public DamengJoin(DamengTableReference leftTable, DamengTableReference rightTable, JoinType joinType,
            DamengExpression onCondition) {
        this.leftTable = leftTable;
        this.rightTable = rightTable;
        this.joinType = joinType;
        this.onCondition = onCondition;
    }

    public DamengTableReference getLeftTable() {
        return leftTable;
    }

    public DamengTableReference getRightTable() {
        return rightTable;
    }

    public JoinType getJoinType() {
        return joinType;
    }

    public DamengExpression getOnCondition() {
        return onCondition;
    }

    @Override
    public void setOnClause(DamengExpression onClause) {
        this.onCondition = onClause;
    }

}
