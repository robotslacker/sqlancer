package sqlancer.dameng.gen;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import sqlancer.Randomly;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.dameng.DamengBugs;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;

/**
 * MERGE INTO t USING source MS ON (...) [WHEN MATCHED THEN UPDATE SET ... [WHERE ...] [DELETE WHERE ...]] [WHEN NOT
 * MATCHED THEN INSERT (...) VALUES (...) [WHERE ...]]. The source is a table, a view or a derived table under the alias
 * MS. The UPDATE clause never sets a column that the ON condition refers to, which DM refuses ([-4064] Columns
 * referenced in the ON Clause cannot be updated).
 *
 * For the DML oracle ({@link #forOracle}), the source is a derived table over a base table with an extra column
 * {@link #MARKER} that is 1 on every row, there is no DELETE clause, and, while the outer join bugs are open, no
 * subqueries in the parts that the oracle evaluates in an outer join.
 */
public final class DamengMergeGenerator {

    public static final String SOURCE_ALIAS = "MS";
    public static final String MARKER = "MK";
    private static final String INNER_ALIAS = "MX";

    private final DamengGlobalState globalState;
    private final boolean forOracle;

    private DamengTable target;
    private String sourceItem;
    private String on;
    private List<DamengColumn> setColumns = new ArrayList<>();
    private final List<String> setValues = new ArrayList<>();
    private String updateWhere;
    private String deleteWhere;
    private List<DamengColumn> insertColumns = new ArrayList<>();
    private final List<String> insertValues = new ArrayList<>();
    private String insertWhere;

    private DamengMergeGenerator(DamengGlobalState globalState, boolean forOracle) {
        this.globalState = globalState;
        this.forOracle = forOracle;
    }

    public static SQLQueryAdapter getQuery(DamengGlobalState globalState) {
        DamengMergeGenerator merge = generate(globalState, globalState.getSchema().getRandomTableNoViewOrBailout(),
                false);
        ExpectedErrors errors = new ExpectedErrors();
        DamengErrors.addMergeErrors(errors);
        return new SQLQueryAdapter(merge.asString(), errors);
    }

    /**
     * Generates a MERGE statement.
     *
     * @param globalState
     *            the state
     * @param target
     *            the table it merges into
     * @param forOracle
     *            whether it is for the DML oracle (see the class comment)
     *
     * @return the generator, which holds the parts of the statement
     */
    public static DamengMergeGenerator generate(DamengGlobalState globalState, DamengTable target, boolean forOracle) {
        DamengMergeGenerator merge = new DamengMergeGenerator(globalState, forOracle);
        merge.target = target;
        merge.generate();
        return merge;
    }

    private DamengExpressionGenerator gen(List<DamengColumn> columns, boolean outerJoined) {
        DamengExpressionGenerator gen = new DamengExpressionGenerator(globalState).setColumns(columns);
        // the oracle evaluates these parts in an outer join: robotslacker/sqlancer#4, #5, #11
        if (outerJoined && forOracle && (DamengBugs.bug4 || DamengBugs.bug5 || DamengBugs.bug11)) {
            gen.withoutSubqueries();
        }
        return gen;
    }

    private void generate() {
        DamengTable base = forOracle ? globalState.getSchema().getRandomTableNoViewOrBailout()
                : Randomly.fromList(globalState.getSchema().getDatabaseTables());
        DamengTable source = DamengExpressionGenerator.aliasedTable(base, SOURCE_ALIAS);
        if (forOracle || Randomly.getBoolean()) {
            DamengTable inner = DamengExpressionGenerator.aliasedTable(base, INNER_ALIAS);
            StringBuilder sb = new StringBuilder("(SELECT ");
            if (forOracle) {
                sb.append("1 AS ").append(MARKER).append(", ");
            }
            sb.append(inner.getColumns().stream().map(c -> INNER_ALIAS + "." + c.getName() + " AS " + c.getName())
                    .collect(Collectors.joining(", ")));
            sb.append(" FROM ").append(inner.getFromItem());
            if (Randomly.getBoolean()) {
                sb.append(" WHERE ").append(DamengToStringVisitor.asString(
                        new DamengExpressionGenerator(globalState).setColumns(inner.getColumns()).generatePredicate()));
            }
            sb.append(") ").append(SOURCE_ALIAS);
            sourceItem = sb.toString();
        } else {
            sourceItem = source.getFromItem();
        }

        boolean update;
        boolean insert;
        switch (Randomly.fromOptions(0, 1, 2)) {
        case 0:
            update = true;
            insert = false;
            break;
        case 1:
            update = false;
            insert = true;
            break;
        default:
            update = true;
            insert = true;
            break;
        }

        List<DamengColumn> targetColumns = target.getColumns();
        List<DamengColumn> sourceColumns = source.getColumns();
        if (update) {
            setColumns = new ArrayList<>(Randomly.nonEmptySubset(targetColumns));
            // keep a target column for the ON condition, or a matched target row matches every source row
            if (setColumns.size() == targetColumns.size() && setColumns.size() > 1) {
                setColumns.remove(Randomly.fromList(setColumns));
            }
        }
        // the ON condition refers to the target columns that are not set, and to the source
        List<DamengColumn> onColumns = new ArrayList<>(targetColumns);
        onColumns.removeAll(setColumns);
        List<DamengColumn> onSourceColumns = sourceColumns;
        if (DamengBugs.bug18 && (base.equals(target) || base.isView())) {
            // robotslacker/sqlancer#18: when the source is the target table (or a view, which may be over it), DM takes
            // its columns for the target's
            List<String> setNames = setColumns.stream().map(DamengColumn::getName).collect(Collectors.toList());
            onSourceColumns = sourceColumns.stream().filter(c -> !setNames.contains(c.getName()))
                    .collect(Collectors.toList());
        }
        onColumns.addAll(onSourceColumns);
        on = generateOn(onColumns, onSourceColumns);

        List<DamengColumn> bothColumns = new ArrayList<>(targetColumns);
        bothColumns.addAll(sourceColumns);
        if (update) {
            DamengExpressionGenerator gen = gen(bothColumns, true);
            for (DamengColumn c : setColumns) {
                setValues.add(DamengToStringVisitor.asString(Randomly.getBoolean() ? gen.generateExpression(c.getType())
                        : gen.generateConstant(c.getType())));
            }
            if (Randomly.getBoolean()) {
                updateWhere = DamengToStringVisitor.asString(gen.generatePredicate());
            }
            if (!forOracle && Randomly.getBooleanWithRatherLowProbability()) {
                deleteWhere = DamengToStringVisitor.asString(gen(bothColumns, false).generatePredicate());
            }
        }
        if (insert) {
            // the VALUES and the WHERE of the INSERT clause can only refer to the source
            DamengExpressionGenerator gen = gen(sourceColumns, false);
            // robotslacker/sqlancer#20: subqueries in the INSERT clause see the rows that the UPDATE clause changed
            if (DamengBugs.bug20 && update) {
                gen.withoutSubqueries();
            }
            List<DamengColumn> subset = Randomly.nonEmptySubset(targetColumns);
            insertColumns = targetColumns.stream().filter(subset::contains).collect(Collectors.toList());
            for (DamengColumn c : insertColumns) {
                insertValues.add(DamengToStringVisitor.asString(Randomly.getBoolean()
                        ? gen.generateExpression(c.getType()) : gen.generateConstant(c.getType())));
            }
            if (Randomly.getBoolean()) {
                insertWhere = DamengToStringVisitor.asString(gen.generatePredicate());
            }
        }
    }

    // an equality of a target column and a source column of the same type, maybe with more conditions, or a random
    // predicate
    private String generateOn(List<DamengColumn> onColumns, List<DamengColumn> sourceColumns) {
        DamengExpressionGenerator gen = gen(onColumns, true);
        List<String> equalities = new ArrayList<>();
        for (DamengColumn t : onColumns) {
            if (sourceColumns.contains(t)) {
                continue;
            }
            for (DamengColumn s : sourceColumns) {
                if (t.getType().getType() == s.getType().getType()) {
                    equalities
                            .add(t.getTable().getName() + "." + t.getName() + " = " + SOURCE_ALIAS + "." + s.getName());
                }
            }
        }
        if (equalities.isEmpty() || Randomly.getBooleanWithRatherLowProbability()) {
            return DamengToStringVisitor.asString(gen.generatePredicate());
        }
        String equality = Randomly.fromList(equalities);
        if (Randomly.getBoolean()) {
            return equality;
        }
        return equality + " AND " + DamengToStringVisitor.asString(gen.generatePredicate());
    }

    public String asString() {
        StringBuilder sb = new StringBuilder("MERGE INTO ");
        sb.append(target.getName());
        sb.append(" USING ").append(sourceItem);
        sb.append(" ON (").append(on).append(")");
        if (hasUpdate()) {
            sb.append(" WHEN MATCHED THEN UPDATE SET ");
            for (int i = 0; i < setColumns.size(); i++) {
                if (i != 0) {
                    sb.append(", ");
                }
                sb.append(target.getName()).append(".").append(setColumns.get(i).getName()).append(" = ")
                        .append(setValues.get(i));
            }
            if (updateWhere != null) {
                sb.append(" WHERE ").append(updateWhere);
            }
            if (deleteWhere != null) {
                sb.append(" DELETE WHERE ").append(deleteWhere);
            }
        }
        if (hasInsert()) {
            sb.append(" WHEN NOT MATCHED THEN INSERT (");
            sb.append(insertColumns.stream().map(DamengColumn::getName).collect(Collectors.joining(", ")));
            sb.append(") VALUES (").append(String.join(", ", insertValues)).append(")");
            if (insertWhere != null) {
                sb.append(" WHERE ").append(insertWhere);
            }
        }
        return sb.toString();
    }

    public boolean hasUpdate() {
        return !setColumns.isEmpty();
    }

    public boolean hasInsert() {
        return !insertColumns.isEmpty();
    }

    public String getSourceItem() {
        return sourceItem;
    }

    public String getOn() {
        return on;
    }

    public List<DamengColumn> getSetColumns() {
        return setColumns;
    }

    public List<String> getSetValues() {
        return setValues;
    }

    public String getUpdateWhere() {
        return updateWhere;
    }

    public List<DamengColumn> getInsertColumns() {
        return insertColumns;
    }

    public List<String> getInsertValues() {
        return insertValues;
    }

    public String getInsertWhere() {
        return insertWhere;
    }

}
