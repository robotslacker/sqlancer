package sqlancer.dameng.gen;

import java.util.List;

import sqlancer.Randomly;
import sqlancer.common.gen.AbstractInsertGenerator;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengDataType;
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
        String nextval = nextval(globalState, column);
        if (nextval != null) {
            sb.append(nextval);
            return;
        }
        sb.append(DamengToStringVisitor.asString(gen.generateConstant(column.getType())));
    }

    /**
     * Now and then, for a numeric or string column, the next value of a sequence of the schema; otherwise null.
     *
     * @param globalState
     *            the state
     * @param column
     *            the column the value is for
     *
     * @return "SEQ.NEXTVAL" or null
     */
    static String nextval(DamengGlobalState globalState, DamengColumn column) {
        List<String> sequences = globalState.getSchema().getSequences();
        DamengDataType t = column.getType().getType();
        if (sequences.isEmpty() || !(t.isNumeric() || t == DamengDataType.VARCHAR)
                || !Randomly.getBooleanWithRatherLowProbability()) {
            return null;
        }
        return Randomly.fromList(sequences) + ".NEXTVAL";
    }

}
