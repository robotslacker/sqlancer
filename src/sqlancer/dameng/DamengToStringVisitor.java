package sqlancer.dameng;

import sqlancer.common.ast.newast.NewToStringVisitor;
import sqlancer.dameng.ast.DamengCaseOperation;
import sqlancer.dameng.ast.DamengConstant;
import sqlancer.dameng.ast.DamengExpression;
import sqlancer.dameng.ast.DamengExtract;
import sqlancer.dameng.ast.DamengJoin;
import sqlancer.dameng.ast.DamengKeyword;
import sqlancer.dameng.ast.DamengSelect;
import sqlancer.dameng.ast.DamengSubquery;

public class DamengToStringVisitor extends NewToStringVisitor<DamengExpression> {

    public static String asString(DamengExpression expr) {
        DamengToStringVisitor v = new DamengToStringVisitor();
        v.visit(expr);
        return v.get();
    }

    @Override
    public void visitSpecific(DamengExpression expr) {
        if (expr instanceof DamengConstant) {
            sb.append(expr.toString());
        } else if (expr instanceof DamengSelect) {
            visit((DamengSelect) expr);
        } else if (expr instanceof DamengJoin) {
            visit((DamengJoin) expr);
        } else if (expr instanceof DamengCaseOperation) {
            visit((DamengCaseOperation) expr);
        } else if (expr instanceof DamengExtract) {
            DamengExtract extract = (DamengExtract) expr;
            sb.append("EXTRACT(");
            sb.append(extract.getField());
            sb.append(" FROM ");
            visit(extract.getExpr());
            sb.append(")");
        } else if (expr instanceof DamengSubquery) {
            visit((DamengSubquery) expr);
        } else if (expr instanceof DamengKeyword) {
            sb.append(((DamengKeyword) expr).getKeyword());
        } else {
            throw new AssertionError(expr.getClass());
        }
    }

    private void visit(DamengSubquery q) {
        switch (q.getKind()) {
        case SCALAR:
            break;
        case EXISTS:
        case NOT_EXISTS:
            sb.append(q.getKind().getText());
            sb.append(" ");
            break;
        case IN:
        case NOT_IN:
            sb.append("(");
            visit(q.getLeft());
            sb.append(") ");
            sb.append(q.getKind().getText());
            sb.append(" ");
            break;
        case ANY:
        case ALL:
            sb.append("(");
            visit(q.getLeft());
            sb.append(") ");
            sb.append(q.getComparison());
            sb.append(" ");
            sb.append(q.getKind().getText());
            sb.append(" ");
            break;
        default:
            throw new AssertionError(q.getKind());
        }
        sb.append("(");
        visit(q.getSelect());
        sb.append(")");
    }

    private void visit(DamengCaseOperation c) {
        sb.append("(CASE");
        for (int i = 0; i < c.getConditions().size(); i++) {
            sb.append(" WHEN ");
            visit(c.getConditions().get(i));
            sb.append(" THEN ");
            visit(c.getExpressions().get(i));
        }
        if (c.getElseExpr() != null) {
            sb.append(" ELSE ");
            visit(c.getElseExpr());
        }
        sb.append(" END)");
    }

    private void visit(DamengJoin join) {
        visit((DamengExpression) join.getLeftTable());
        sb.append(" ");
        sb.append(join.getJoinType().getText());
        sb.append(" ");
        visit((DamengExpression) join.getRightTable());
        if (join.getJoinType() != DamengJoin.JoinType.CROSS) {
            sb.append(" ON ");
            visit(join.getOnCondition());
        }
    }

    private void visit(DamengSelect select) {
        sb.append("SELECT ");
        if (select.isDistinct()) {
            sb.append("DISTINCT ");
        }
        visit(select.getFetchColumns());
        sb.append(" FROM ");
        visit(select.getFromList());
        if (!select.getFromList().isEmpty() && !select.getJoinList().isEmpty()) {
            sb.append(", ");
        }
        if (!select.getJoinList().isEmpty()) {
            visit(select.getJoinList());
        }
        if (select.getWhereClause() != null) {
            sb.append(" WHERE ");
            visit(select.getWhereClause());
        }
        if (!select.getGroupByExpressions().isEmpty()) {
            sb.append(" GROUP BY ");
            visit(select.getGroupByExpressions());
        }
        if (select.getHavingClause() != null) {
            sb.append(" HAVING ");
            visit(select.getHavingClause());
        }
        if (!select.getOrderByClauses().isEmpty()) {
            sb.append(" ORDER BY ");
            visit(select.getOrderByClauses());
        }
        if (select.getOffsetClause() != null) {
            sb.append(" OFFSET ");
            visit(select.getOffsetClause());
            sb.append(" ROWS");
        }
        if (select.getLimitClause() != null) {
            sb.append(" FETCH FIRST ");
            visit(select.getLimitClause());
            sb.append(" ROWS ONLY");
        }
    }

}
