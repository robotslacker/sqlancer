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
        String indexName = getFreeIndexName(table);
        appendCreateIndex(Randomly.getBooleanWithRatherLowProbability());
        sb.append(indexName);
        sb.append(" ON ");
        sb.append(table.getName());
        appendIndexColumnList(table.getRandomNonEmptyColumnSubset(), true);
        DamengErrors.addIndexErrors(errors);
    }

    // index names are unique per schema in DM, not per table, and are stored in upper case
    private String getFreeIndexName(DamengTable table) {
        for (int i = 0;; i++) {
            String name = table.getName() + "_I" + i;
            boolean taken = globalState.getSchema().getDatabaseTables().stream().flatMap(t -> t.getIndexes().stream())
                    .anyMatch(index -> index.getIndexName().equalsIgnoreCase(name));
            if (!taken) {
                return name;
            }
        }
    }

}
