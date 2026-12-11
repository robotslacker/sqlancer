package sqlancer.dameng.gen;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import sqlancer.Randomly;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.common.schema.AbstractTables;
import sqlancer.dameng.DamengBugs;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengCompositeDataType;
import sqlancer.dameng.DamengSchema.DamengDataType;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;
import sqlancer.dameng.ast.DamengColumnReference;
import sqlancer.dameng.ast.DamengExpression;

/**
 * CREATE VIEW over a random subset of the tables and views. Half of the views are plain (expressions of the columns,
 * maybe DISTINCT, maybe a WHERE clause), the other half grouped (GROUP BY some columns, which are selected along with
 * aggregates, maybe a HAVING clause; or aggregates over the whole input). The columns are named C0, C1, ...; their
 * types are read back from DM along with the rest of the schema.
 */
public final class DamengViewGenerator {

    private DamengViewGenerator() {
    }

    public static SQLQueryAdapter getQuery(DamengGlobalState globalState) {
        List<DamengTable> tables = globalState.getSchema().getDatabaseTablesRandomSubsetNotEmpty();
        AbstractTables<DamengTable, DamengColumn> from = new AbstractTables<>(tables);
        List<DamengColumn> columns = from.getColumns();
        int nrColumns = Randomly.smallNumber() + 1;
        List<DamengExpression> fetch = new ArrayList<>();
        DamengExpression where = null;
        List<DamengExpression> groupBy = new ArrayList<>();
        DamengExpression having = null;
        boolean distinct = false;
        DamengExpressionGenerator plain = new DamengExpressionGenerator(globalState).setColumns(columns);
        if (Randomly.getBoolean()) {
            distinct = !DamengBugs.bug8 && Randomly.getBooleanWithRatherLowProbability();
            for (int i = 0; i < nrColumns; i++) {
                fetch.add(Randomly.getBooleanWithRatherLowProbability() ? plain.generateWindowFunction()
                        : viewColumn(plain));
            }
        } else {
            List<DamengColumn> groupColumns = Randomly.getBooleanWithRatherLowProbability() ? List.of()
                    : Randomly.nonEmptySubset(columns);
            groupBy.addAll(groupColumns.stream().map(DamengColumnReference::new).collect(Collectors.toList()));
            DamengExpressionGenerator aggregate = new DamengExpressionGenerator(globalState).setColumns(groupColumns);
            aggregate.setAggregateColumns(columns);
            fetch.addAll(groupBy);
            for (int i = 0; i < nrColumns; i++) {
                fetch.add(viewColumn(aggregate));
            }
            if (Randomly.getBooleanWithRatherLowProbability()) {
                having = aggregate.generateExpression(DamengCompositeDataType.fromType(DamengDataType.PREDICATE));
            }
        }
        if (Randomly.getBoolean()) {
            where = plain.generatePredicate();
            // robotslacker/sqlancer#14: a constant WHERE (that may be false) in an aggregate view
            for (int i = 0; DamengBugs.bug14 && i < 10 && !DamengExpressionGenerator.referencesColumn(where); i++) {
                where = plain.generatePredicate();
            }
        }

        StringBuilder sb = new StringBuilder("CREATE VIEW ");
        sb.append(getFreeViewName(globalState));
        sb.append(" AS SELECT ");
        if (distinct) {
            sb.append("DISTINCT ");
        }
        for (int i = 0; i < fetch.size(); i++) {
            if (i != 0) {
                sb.append(", ");
            }
            sb.append(DamengToStringVisitor.asString(fetch.get(i)));
            sb.append(" AS C");
            sb.append(i);
        }
        sb.append(" FROM ");
        sb.append(tables.stream().map(DamengTable::getName).collect(Collectors.joining(", ")));
        if (where != null) {
            sb.append(" WHERE ");
            sb.append(DamengToStringVisitor.asString(where));
        }
        if (!groupBy.isEmpty()) {
            sb.append(" GROUP BY ");
            sb.append(groupBy.stream().map(DamengToStringVisitor::asString).collect(Collectors.joining(", ")));
        }
        if (having != null) {
            sb.append(" HAVING ");
            sb.append(DamengToStringVisitor.asString(having));
        }
        ExpectedErrors errors = new ExpectedErrors();
        DamengErrors.addExpressionErrors(errors);
        DamengErrors.addViewErrors(errors);
        return new SQLQueryAdapter(sb.toString(), errors, true);
    }

    // AbstractSchema.getFreeViewName compares names case-sensitively, and DM stores them in upper case
    private static String getFreeViewName(DamengGlobalState globalState) {
        for (int i = 0;; i++) {
            String name = "V" + i;
            if (globalState.getSchema().getDatabaseTables().stream()
                    .noneMatch(t -> t.getName().equalsIgnoreCase(name))) {
                return name;
            }
        }
    }

    // robotslacker/sqlancer#6: a column-free view column that is NULL compares wrongly with itself (V0.C0 = V0.C0)
    private static DamengExpression viewColumn(DamengExpressionGenerator gen) {
        DamengExpression column = gen.generateExpression(DamengCompositeDataType.getRandomStorable());
        for (int i = 0; DamengBugs.bug6 && i < 10 && !DamengExpressionGenerator.referencesColumn(column); i++) {
            column = gen.generateExpression(DamengCompositeDataType.getRandomStorable());
        }
        return column;
    }

}
