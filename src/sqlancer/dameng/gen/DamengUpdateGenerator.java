package sqlancer.dameng.gen;

import java.util.List;

import sqlancer.Randomly;
import sqlancer.common.gen.AbstractUpdateGenerator;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;

public class DamengUpdateGenerator extends AbstractUpdateGenerator<DamengColumn> {

    private final DamengGlobalState globalState;
    private DamengExpressionGenerator gen;

    public DamengUpdateGenerator(DamengGlobalState globalState) {
        this.globalState = globalState;
    }

    public static SQLQueryAdapter getQuery(DamengGlobalState globalState) {
        return new DamengUpdateGenerator(globalState).getStatement();
    }

    @Override
    public void buildStatement() {
        DamengTable table = globalState.getSchema().getRandomTableNoViewOrBailout();
        gen = new DamengExpressionGenerator(globalState).setColumns(table.getColumns());
        List<DamengColumn> columns = table.getRandomNonEmptyColumnSubset();
        sb.append("UPDATE ");
        sb.append(table.getName());
        sb.append(" SET ");
        updateColumns(columns);
        if (Randomly.getBoolean()) {
            appendWhereClause(DamengToStringVisitor.asString(gen.generatePredicate()));
        }
        DamengErrors.addInsertUpdateErrors(errors);
        DamengErrors.addExpressionErrors(errors);
    }

    @Override
    protected void updateValue(DamengColumn column) {
        String nextval = DamengInsertGenerator.nextval(globalState, column);
        if (nextval != null) {
            sb.append(nextval);
        } else if (Randomly.getBoolean()) {
            sb.append(DamengToStringVisitor.asString(gen.generateConstant(column.getType())));
        } else {
            sb.append(DamengToStringVisitor.asString(gen.generateExpression(column.getType())));
        }
    }

}
