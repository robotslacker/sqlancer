package sqlancer.dameng.gen;

import java.util.List;

import sqlancer.Randomly;
import sqlancer.common.gen.AbstractInsertGenerator;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;

public class DamengInsertGenerator extends AbstractInsertGenerator<DamengColumn> {

    private final DamengGlobalState globalState;
    private final DamengExpressionGenerator gen;

    public DamengInsertGenerator(DamengGlobalState globalState) {
        this.globalState = globalState;
        this.gen = new DamengExpressionGenerator(globalState);
    }

    public static SQLQueryAdapter getQuery(DamengGlobalState globalState) {
        return new DamengInsertGenerator(globalState).getStatement();
    }

    @Override
    public void buildStatement() {
        DamengTable table = globalState.getSchema().getRandomTableNoViewOrBailout();
        List<DamengColumn> columns = table.getRandomNonEmptyColumnSubset();
        sb.append("INSERT INTO ");
        sb.append(table.getName());
        appendColumnList(columns);
        // a multi-row VALUES list is a DM extension; one row is the portable form
        sb.append(" VALUES ");
        int rows = Randomly.getBoolean() ? 1 : Randomly.smallNumber() + 1;
        for (int row = 0; row < rows; row++) {
            if (row != 0) {
                sb.append(", ");
            }
            sb.append("(");
            for (int i = 0; i < columns.size(); i++) {
                if (i != 0) {
                    sb.append(", ");
                }
                insertValue(columns.get(i));
            }
            sb.append(")");
        }
        DamengErrors.addInsertUpdateErrors(errors);
    }

    @Override
    protected void insertValue(DamengColumn column) {
        sb.append(DamengToStringVisitor.asString(gen.generateConstant(column.getType())));
    }

}
