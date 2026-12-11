package sqlancer.dameng.oracle;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import sqlancer.ComparatorHelper;
import sqlancer.IgnoreMeException;
import sqlancer.Randomly;
import sqlancer.dameng.DamengBugs;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengCompositeDataType;
import sqlancer.dameng.ast.DamengExpression;
import sqlancer.dameng.gen.DamengExpressionGenerator;

/**
 * TLP for HAVING: the groups of a grouped query are partitioned by a HAVING predicate p (over the grouping columns and
 * aggregates) into those where p is true, false and unknown, so the three queries together (UNION ALL) give the
 * original groups. The first selected column, the one that is compared, is an aggregate or a grouping column.
 */
public class DamengTLPHavingOracle extends DamengTLPBase {

    public DamengTLPHavingOracle(DamengGlobalState state) {
        super(state);
    }

    @Override
    public void check() throws SQLException {
        super.check();
        if (DamengBugs.bug13 && targetHasView) {
            throw new IgnoreMeException();
        }
        if (Randomly.getBoolean()) {
            select.setWhereClause(gen.generatePredicate());
        }
        List<DamengColumn> groupColumns = Randomly.nonEmptySubset(targetColumns);
        List<DamengExpression> groupBy = references(groupColumns);
        select.setGroupByExpressions(groupBy);
        DamengExpressionGenerator havingGen = new DamengExpressionGenerator(state).setColumns(groupColumns);
        havingGen.setAggregateColumns(targetColumns);
        List<DamengExpression> fetch = new ArrayList<>();
        if (Randomly.getBoolean()) {
            // SUM is left out: over DOUBLE, its result depends on the order of the rows
            fetch.add(havingGen.generateAggregate(DamengCompositeDataType.getRandomStorable(), false));
        }
        fetch.addAll(groupBy);
        select.setFetchColumns(fetch);
        select.setHavingClause(null);
        String originalQueryString = select.asString();
        List<String> resultSet = ComparatorHelper.getResultSetFirstColumnAsString(originalQueryString, errors, state);

        predicateGen = havingGen;
        initializeTernaryPredicateVariants();
        select.setHavingClause(predicate);
        String firstQueryString = select.asString();
        select.setHavingClause(negatedPredicate);
        String secondQueryString = select.asString();
        select.setHavingClause(isNullPredicate);
        String thirdQueryString = select.asString();
        List<String> combinedString = new ArrayList<>();
        List<String> secondResultSet = ComparatorHelper.getCombinedResultSet(firstQueryString, secondQueryString,
                thirdQueryString, combinedString, true, state, errors);
        ComparatorHelper.assumeResultSetsAreEqual(resultSet, secondResultSet, originalQueryString, combinedString,
                state, ComparatorHelper::canonicalizeResultValue);
    }

}
