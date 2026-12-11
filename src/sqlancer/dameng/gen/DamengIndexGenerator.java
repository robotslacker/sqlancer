package sqlancer.dameng.gen;

import sqlancer.Randomly;
import sqlancer.common.gen.AbstractIndexGenerator;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengTable;

public class DamengIndexGenerator extends AbstractIndexGenerator<DamengColumn> {

    private final DamengGlobalState globalState;

    public DamengIndexGenerator(DamengGlobalState globalState) {
        this.globalState = globalState;
        this.canAffectSchema = true;
    }

    public static SQLQueryAdapter getQuery(DamengGlobalState globalState) {
        return new DamengIndexGenerator(globalState).getStatement();
    }

    @Override
    public void buildStatement() {
        DamengTable table = globalState.getSchema().getRandomTableNoViewOrBailout();
        // index names are unique per schema in DM, not per table
        String indexName = table.getName() + "_" + globalState.getSchema().getFreeIndexName();
        appendCreateIndex(Randomly.getBooleanWithRatherLowProbability());
        sb.append(indexName);
        sb.append(" ON ");
        sb.append(table.getName());
        appendIndexColumnList(table.getRandomNonEmptyColumnSubset(), true);
        DamengErrors.addIndexErrors(errors);
    }

}
