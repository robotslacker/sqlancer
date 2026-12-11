package sqlancer.dameng.oracle;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import sqlancer.ComparatorHelper;
import sqlancer.Randomly;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.ast.DamengExpression;

/**
 * TLP for GROUP BY: grouping by the selected columns gives the distinct rows, which are the distinct rows of the three
 * partitions together (UNION).
 */
public class DamengTLPGroupByOracle extends DamengTLPBase {

    public DamengTLPGroupByOracle(DamengGlobalState state) {
        super(state);
    }

    @Override
    public void check() throws SQLException {
        super.check();
        List<DamengExpression> columns = references(Randomly.nonEmptySubset(targetColumns));
        select.setFetchColumns(columns);
        select.setGroupByExpressions(columns);
        select.setWhereClause(null);
        String originalQueryString = select.asString();
        List<String> resultSet = ComparatorHelper.getResultSetFirstColumnAsString(originalQueryString, errors, state);

        initializeTernaryPredicateVariants();
        select.setWhereClause(predicate);
        String firstQueryString = select.asString();
        select.setWhereClause(negatedPredicate);
        String secondQueryString = select.asString();
        select.setWhereClause(isNullPredicate);
        String thirdQueryString = select.asString();
        List<String> combinedString = new ArrayList<>();
        List<String> secondResultSet = ComparatorHelper.getCombinedResultSetNoDuplicates(firstQueryString,
                secondQueryString, thirdQueryString, combinedString, true, state, errors);
        ComparatorHelper.assumeResultSetsAreEqual(resultSet, secondResultSet, originalQueryString, combinedString,
                state, ComparatorHelper::canonicalizeResultValue);
    }

}
