package sqlancer.dameng.oracle;

import java.sql.SQLException;
import java.util.List;
import java.util.stream.Collectors;

import sqlancer.common.gen.ExpressionGenerator;
import sqlancer.common.oracle.TernaryLogicPartitioningOracleBase;
import sqlancer.common.oracle.TestOracle;
import sqlancer.common.oracle.TestOracleUtils;
import sqlancer.common.schema.AbstractTables;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.ast.DamengColumnReference;
import sqlancer.dameng.ast.DamengExpression;
import sqlancer.dameng.ast.DamengSelect;
import sqlancer.dameng.gen.DamengExpressionGenerator;

/**
 * The common part of the TLP oracles for GROUP BY, HAVING, DISTINCT and aggregates: a SELECT over a random non-empty
 * set of tables and views, maybe joined, and a predicate p with its partitions NOT p and p IS NULL. The predicate comes
 * from {@link #getGen()}, which a subclass can change before calling initializeTernaryPredicateVariants.
 */
public abstract class DamengTLPBase extends TernaryLogicPartitioningOracleBase<DamengExpression, DamengGlobalState>
        implements TestOracle<DamengGlobalState> {

    protected DamengExpressionGenerator gen;
    protected DamengExpressionGenerator predicateGen;
    protected List<DamengColumn> targetColumns;
    protected DamengSelect select;
    protected boolean targetHasView;

    protected DamengTLPBase(DamengGlobalState state) {
        super(state);
        DamengErrors.addExpressionErrors(errors);
        DamengErrors.addGroupByErrors(errors);
    }

    @Override
    public void check() throws SQLException {
        AbstractTables<DamengTable, DamengColumn> targetTables = TestOracleUtils
                .getRandomTableNonEmptyTables(state.getSchema());
        gen = new DamengExpressionGenerator(state).setTablesAndColumns(targetTables);
        // the columns of the tables, and of the common table expressions the generator adds
        targetColumns = gen.getColumns();
        select = gen.generateSelect();
        targetHasView = targetTables.getTables().stream().anyMatch(t -> t.isView())
                || !select.getWithClause().isEmpty();
        predicateGen = gen;
        select.setJoinClauses(gen.getRandomJoinClauses());
        select.setFromList(gen.getTableRefs());
    }

    protected static List<DamengExpression> references(List<DamengColumn> columns) {
        return columns.stream().map(DamengColumnReference::new).collect(Collectors.toList());
    }

    @Override
    protected ExpressionGenerator<DamengExpression> getGen() {
        return predicateGen;
    }

}
