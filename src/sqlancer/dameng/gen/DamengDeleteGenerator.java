package sqlancer.dameng.gen;

import sqlancer.Randomly;
import sqlancer.common.gen.AbstractDeleteGenerator;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;

public class DamengDeleteGenerator extends AbstractDeleteGenerator {

    private final DamengGlobalState globalState;

    public DamengDeleteGenerator(DamengGlobalState globalState) {
        this.globalState = globalState;
    }

    public static SQLQueryAdapter getQuery(DamengGlobalState globalState) {
        return new DamengDeleteGenerator(globalState).getStatement();
    }

    @Override
    public void buildStatement() {
        DamengTable table = globalState.getSchema().getRandomTableNoViewOrBailout();
        appendDeleteFromTable(table.getName());
        if (Randomly.getBoolean()) {
            DamengExpressionGenerator gen = new DamengExpressionGenerator(globalState).setColumns(table.getColumns());
            appendWhereClause(DamengToStringVisitor.asString(gen.generatePredicate()));
        }
        DamengErrors.addExpressionErrors(errors);
    }

}
