package sqlancer.dameng.gen;

import java.util.ArrayList;
import java.util.List;

import sqlancer.Randomly;
import sqlancer.common.gen.AbstractTableGenerator;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengCompositeDataType;

public class DamengTableGenerator extends AbstractTableGenerator<DamengColumn> {

    private final DamengGlobalState globalState;
    private final List<DamengColumn> columns = new ArrayList<>();

    public DamengTableGenerator(DamengGlobalState globalState) {
        this.globalState = globalState;
        this.canAffectSchema = true;
    }

    public static SQLQueryAdapter getQuery(DamengGlobalState globalState) {
        return new DamengTableGenerator(globalState).getStatement();
    }

    @Override
    public void buildStatement() {
        String tableName = globalState.getSchema().getFreeTableName();
        for (int i = 0; i < Randomly.smallNumber() + 1; i++) {
            columns.add(new DamengColumn("c" + i, null, DamengCompositeDataType.getRandomStorable()));
        }
        appendCreateTable(tableName);
        sb.append("(");
        appendColumnDefinitionList(columns);
        if (Randomly.getBooleanWithRatherLowProbability()) {
            sb.append(", ");
            sb.append(Randomly.fromOptions("PRIMARY KEY", "UNIQUE"));
            appendColumnNames(Randomly.nonEmptySubset(columns));
        }
        sb.append(")");
        DamengErrors.addIndexErrors(errors);
    }

    private void appendColumnNames(List<DamengColumn> cols) {
        sb.append("(");
        for (int i = 0; i < cols.size(); i++) {
            if (i != 0) {
                sb.append(", ");
            }
            sb.append(cols.get(i).getName());
        }
        sb.append(")");
    }

    @Override
    protected void appendColumnDefinition(DamengColumn column) {
        sb.append(column.getName());
        sb.append(" ");
        sb.append(column.getType().toDDL());
        if (Randomly.getBooleanWithRatherLowProbability()) {
            sb.append(" NOT NULL");
        }
        if (Randomly.getBooleanWithSmallProbability()) {
            sb.append(" UNIQUE");
        }
    }

}
