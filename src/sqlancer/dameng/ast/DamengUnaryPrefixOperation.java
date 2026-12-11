package sqlancer.dameng.ast;

import sqlancer.common.ast.BinaryOperatorNode.Operator;
import sqlancer.common.ast.newast.NewUnaryPrefixOperatorNode;

public class DamengUnaryPrefixOperation extends NewUnaryPrefixOperatorNode<DamengExpression>
        implements DamengExpression {

    public DamengUnaryPrefixOperation(DamengExpression expr, DamengUnaryPrefixOperator op) {
        super(expr, op);
    }

    public enum DamengUnaryPrefixOperator implements Operator {
        NOT("NOT"), PLUS("+"), MINUS("-");

        private final String text;

        DamengUnaryPrefixOperator(String text) {
            this.text = text;
        }

        @Override
        public String getTextRepresentation() {
            return text;
        }
    }

}
