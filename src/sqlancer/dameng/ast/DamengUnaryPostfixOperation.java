package sqlancer.dameng.ast;

import sqlancer.Randomly;
import sqlancer.common.ast.BinaryOperatorNode.Operator;
import sqlancer.common.ast.newast.NewUnaryPostfixOperatorNode;

public class DamengUnaryPostfixOperation extends NewUnaryPostfixOperatorNode<DamengExpression>
        implements DamengExpression {

    public DamengUnaryPostfixOperation(DamengExpression expr, DamengUnaryPostfixOperator op) {
        super(expr, op);
    }

    public enum DamengUnaryPostfixOperator implements Operator {
        IS_NULL("IS NULL"), IS_NOT_NULL("IS NOT NULL");

        private final String text;

        DamengUnaryPostfixOperator(String text) {
            this.text = text;
        }

        @Override
        public String getTextRepresentation() {
            return text;
        }

        public static DamengUnaryPostfixOperator getRandom() {
            return Randomly.fromOptions(values());
        }
    }

}
