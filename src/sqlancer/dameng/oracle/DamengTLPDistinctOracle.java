package sqlancer.dameng.oracle;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

import sqlancer.ComparatorHelper;
import sqlancer.Randomly;
import sqlancer.dameng.DamengProvider.DamengGlobalState;

/**
 * TLP for DISTINCT: the distinct rows of a query are the distinct rows of its three partitions together (UNION), with
 * or without DISTINCT in the partitions.
 */
public class DamengTLPDistinctOracle extends DamengTLPBase {

    public DamengTLPDistinctOracle(DamengGlobalState state) {
        super(state);
    }

    @Override
    public void check() throws SQLException {
        super.check();
        select.setFetchColumns(references(Randomly.nonEmptySubset(targetColumns)));
        select.setDistinct(true);
        select.setWhereClause(null);
        String originalQueryString = select.asString();
        List<String> resultSet = ComparatorHelper.getResultSetFirstColumnAsString(originalQueryString, errors, state);

        if (Randomly.getBoolean()) {
            select.setDistinct(false);
        }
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
