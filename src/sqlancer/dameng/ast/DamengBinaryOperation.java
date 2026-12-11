package sqlancer.dameng.ast;

import sqlancer.Randomly;
import sqlancer.common.ast.BinaryOperatorNode.Operator;
import sqlancer.common.ast.newast.NewBinaryOperatorNode;

public class DamengBinaryOperation extends NewBinaryOperatorNode<DamengExpression> implements DamengExpression {

    public DamengBinaryOperation(DamengExpression left, DamengExpression right, Operator op) {
        super(left, right, op);
    }

    public enum DamengBinaryLogicalOperator implements Operator {
        AND, OR;

        @Override
        public String getTextRepresentation() {
            return " " + name() + " ";
        }

        public static DamengBinaryLogicalOperator getRandom() {
            return Randomly.fromOptions(values());
        }
    }

    public enum DamengBinaryComparisonOperator implements Operator {
        EQUALS("="), NOT_EQUALS("<>"), NOT_EQUALS2("!="), LESS("<"), LESS_EQUALS("<="), GREATER(">"),
        GREATER_EQUALS(">=");

        private final String text;

        DamengBinaryComparisonOperator(String text) {
            this.text = text;
        }

        @Override
        public String getTextRepresentation() {
            return " " + text + " ";
        }

        public static DamengBinaryComparisonOperator getRandom() {
            return Randomly.fromOptions(values());
        }
    }

    public enum DamengBinaryArithmeticOperator implements Operator {
        ADD("+"), SUB("-"), MULT("*"), DIV("/");

        private final String text;

        DamengBinaryArithmeticOperator(String text) {
            this.text = text;
        }

        @Override
        public String getTextRepresentation() {
            return " " + text + " ";
        }

        public static DamengBinaryArithmeticOperator getRandom() {
            return Randomly.fromOptions(values());
        }
    }

    public enum DamengStringOperator implements Operator {
        CONCAT("||");

        private final String text;

        DamengStringOperator(String text) {
            this.text = text;
        }

        @Override
        public String getTextRepresentation() {
            return " " + text + " ";
        }
    }

    public enum DamengLikeOperator implements Operator {
        LIKE("LIKE"), NOT_LIKE("NOT LIKE");

        private final String text;

        DamengLikeOperator(String text) {
            this.text = text;
        }

        @Override
        public String getTextRepresentation() {
            return " " + text + " ";
        }

        public static DamengLikeOperator getRandom() {
            return Randomly.fromOptions(values());
        }
    }

}
