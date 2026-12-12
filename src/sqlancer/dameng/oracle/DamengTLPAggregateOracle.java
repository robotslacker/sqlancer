package sqlancer.dameng.oracle;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.List;

import sqlancer.ComparatorHelper;
import sqlancer.IgnoreMeException;
import sqlancer.Randomly;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.common.query.SQLancerResultSet;
import sqlancer.dameng.DamengBugs;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengCompositeDataType;
import sqlancer.dameng.DamengSchema.DamengDataType;
import sqlancer.dameng.DamengToStringVisitor;
import sqlancer.dameng.ast.DamengExpression;
import sqlancer.dameng.ast.DamengFunction;
import sqlancer.dameng.ast.DamengKeyword;

/**
 * TLP for aggregates: AGG(e) over all rows equals the aggregate of the three partial aggregates over the rows where p
 * is true, false and unknown: MIN of MINs, MAX of MAXs, SUM of SUMs and SUM of COUNTs.
 */
public class DamengTLPAggregateOracle extends DamengTLPBase {

    private enum Aggregate {
        MIN("MIN"), MAX("MAX"), SUM("SUM"), COUNT("SUM");

        private final String outer;

        Aggregate(String outer) {
            this.outer = outer;
        }
    }

    public DamengTLPAggregateOracle(DamengGlobalState state) {
        super(state);
    }

    @Override
    public void check() throws SQLException {
        super.check();
        Aggregate aggregate = DamengBugs.bug9 ? Randomly.fromOptions(Aggregate.SUM, Aggregate.COUNT)
                : Randomly.fromOptions(Aggregate.values());
        DamengDataType type;
        if (aggregate == Aggregate.SUM) {
            type = Randomly.fromOptions(DamengDataType.INT, DamengDataType.DECIMAL, DamengDataType.DOUBLE);
        } else {
            type = DamengDataType.getRandomStorable();
        }
        DamengExpression arg = gen.generateExpression(DamengCompositeDataType.fromType(type));
        DamengExpression call = new DamengFunction(List.of(arg), aggregate.name());
        select.setFetchColumns(List.of(call));
        select.setWhereClause(null);
        String originalQuery = select.asString();
        String firstResult = getAggregateResult(originalQuery);

        initializeTernaryPredicateVariants();
        select.setFetchColumns(List.of(new DamengKeyword(DamengToStringVisitor.asString(call) + " AS AGG0")));
        select.setWhereClause(predicate);
        String first = select.asString();
        select.setWhereClause(negatedPredicate);
        String second = select.asString();
        select.setWhereClause(isNullPredicate);
        String third = select.asString();
        String metamorphicQuery = "SELECT " + aggregate.outer + "(AGG0) FROM (" + first + " UNION ALL " + second
                + " UNION ALL " + third + ") AGGU";
        String secondResult = getAggregateResult(metamorphicQuery);

        state.getState().getLocalState().log(
                "--" + originalQuery + ";\n--" + metamorphicQuery + ";\n-- " + firstResult + "\n-- " + secondResult);
        if (!sameValue(firstResult, secondResult) && !(aggregate == Aggregate.SUM
                && withinRounding(firstResult, secondResult, arg, originalQuery, call))) {
            throw new AssertionError("the aggregate results mismatch: " + firstResult + " vs. " + secondResult);
        }
    }

    // A DOUBLE sum whose terms cancel out (1E10 - 1E10 + 0.001) can be off by much more than its own magnitude: the
    // rounding error is relative to the terms, so the tolerance is relative to the sum of their absolute values.
    private boolean withinRounding(String a, String b, DamengExpression arg, String originalQuery,
            DamengExpression call) throws SQLException {
        if (a == null || b == null) {
            return false;
        }
        double x;
        double y;
        try {
            x = Double.parseDouble(a);
            y = Double.parseDouble(b);
        } catch (NumberFormatException e) {
            return false;
        }
        String absCall = "SUM(ABS(" + DamengToStringVisitor.asString(arg) + "))";
        String scaleQuery = originalQuery.replace(DamengToStringVisitor.asString(call), absCall);
        String scale = getAggregateResult(scaleQuery);
        if (scale == null) {
            return false;
        }
        return Math.abs(x - y) <= 1e-9 * Double.parseDouble(scale);
    }

    private static boolean sameValue(String a, String b) {
        if (a == null || b == null) {
            return a == null && b == null;
        }
        // DM compares strings ignoring trailing spaces ('' = ' '), so MIN/MAX may return either of two such values
        if (a.equals(b) || a.replaceAll(" +$", "").equals(b.replaceAll(" +$", ""))) {
            return true;
        }
        try {
            // DECIMAL sums can differ in their scale only (2.5 vs. 2.50)
            if (new BigDecimal(a).compareTo(new BigDecimal(b)) == 0) {
                return true;
            }
        } catch (NumberFormatException e) {
            return false;
        }
        // DOUBLE sums depend on the order of the rows
        return ComparatorHelper.isEqualDouble(a, b);
    }

    private String getAggregateResult(String query) throws SQLException {
        SQLQueryAdapter q = new SQLQueryAdapter(query, errors);
        try (SQLancerResultSet result = q.executeAndGet(state)) {
            if (result == null) {
                throw new IgnoreMeException();
            }
            if (!result.next()) {
                return null;
            }
            return result.getString(1);
        }
    }

}
