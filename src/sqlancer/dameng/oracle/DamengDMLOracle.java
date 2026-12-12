package sqlancer.dameng.oracle;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import sqlancer.IgnoreMeException;
import sqlancer.Randomly;
import sqlancer.common.oracle.TestOracle;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.dameng.DamengConnection;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;
import sqlancer.dameng.gen.DamengExpressionGenerator;
import sqlancer.dameng.gen.DamengMergeGenerator;

/**
 * Checks a DELETE, UPDATE or MERGE on a table against queries that compute what it does: in a transaction that it rolls
 * back, the oracle fills a scratch table {@value #SCRATCH} (made with CREATE TABLE ... AS SELECT, so it has the column
 * types of the table) with the rows that the table should have afterwards, computed by an INSERT ... SELECT on the old
 * rows, runs the statement, and compares the rows of the table with those of the scratch table, and the number of rows
 * the statement affected with a COUNT(*) query.
 *
 * <ul>
 * <li>DELETE FROM t WHERE p: the rows WHERE (CASE WHEN p THEN 0 ELSE 1 END) = 1 remain; COUNT(*) WHERE p are
 * deleted.</li>
 * <li>UPDATE t SET c = e WHERE p: the rows become SELECT CASE WHEN p THEN e ELSE c END; COUNT(*) WHERE p are
 * updated.</li>
 * <li>MERGE INTO t USING s ON (o) WHEN MATCHED THEN UPDATE SET c = e WHERE u WHEN NOT MATCHED THEN INSERT (...) VALUES
 * (v) WHERE w: the rows of t become SELECT CASE WHEN s.MK = 1 AND u THEN e ELSE c END FROM t LEFT JOIN s ON o, and the
 * rows SELECT v FROM s WHERE NOT EXISTS (SELECT 1 FROM t WHERE o) AND w are added. A target row that matches several
 * source rows makes the MERGE fail, so the oracle skips those.</li>
 * </ul>
 */
public class DamengDMLOracle implements TestOracle<DamengGlobalState> {

    static final String SCRATCH = "DMLX";
    private static final Pattern NEGATIVE_ZERO = Pattern.compile("-0(\\.0*)?([eE][+-]?0+)?");

    private final DamengGlobalState state;
    private final ExpectedErrors errors = new ExpectedErrors();

    public DamengDMLOracle(DamengGlobalState state) {
        this.state = state;
        DamengErrors.addMergeErrors(errors);
    }

    private final class Check {
        private String statement;
        private final List<String> countQueries = new ArrayList<>();
        // a query that counts the target rows that match several source rows, which must be 0
        private String duplicateQuery;
        private final List<String> expectedInserts = new ArrayList<>();
    }

    @Override
    public void check() throws SQLException {
        DamengTable table = state.getSchema().getRandomTableNoViewOrBailout();
        Check check;
        switch (Randomly.fromOptions(0, 1, 2)) {
        case 0:
            check = delete(table);
            break;
        case 1:
            check = update(table);
            break;
        default:
            check = merge(table);
            break;
        }
        String name = table.getName();
        String create = "CREATE TABLE " + SCRATCH + " AS SELECT * FROM " + name + " WHERE 1 = 0";
        StringBuilder log = new StringBuilder();
        log.append(create).append(";\n");
        for (String q : check.countQueries) {
            log.append("-- ").append(q).append(";\n");
        }
        if (check.duplicateQuery != null) {
            log.append("-- ").append(check.duplicateQuery).append(";\n");
        }
        for (String q : check.expectedInserts) {
            log.append(q).append(";\n");
        }
        log.append(check.statement).append(";\n");
        log.append("-- the rows of ").append(name).append(" and ").append(SCRATCH).append(" should be the same");
        state.getState().getLocalState().log(log.toString());

        Connection con = ((DamengConnection) state.getConnection()).getJdbcConnection();
        try (Statement s = con.createStatement()) {
            s.execute("DROP TABLE " + SCRATCH);
        } catch (SQLException e) {
            // there is none
        }
        execute(con, create);
        con.setAutoCommit(false);
        try {
            long expectedCount = 0;
            for (String q : check.countQueries) {
                expectedCount += count(con, q);
            }
            if (check.duplicateQuery != null && count(con, check.duplicateQuery) != 0) {
                throw new IgnoreMeException();
            }
            for (String q : check.expectedInserts) {
                execute(con, q);
            }
            long actualCount = execute(con, check.statement);
            if (actualCount != expectedCount) {
                throw new AssertionError(
                        check.statement + " affected " + actualCount + " rows, but the queries count " + expectedCount);
            }
            List<String> actual = rows(con, "SELECT * FROM " + name);
            List<String> expected = rows(con, "SELECT * FROM " + SCRATCH);
            if (!actual.equals(expected)) {
                List<String> missing = new ArrayList<>(expected);
                actual.forEach(missing::remove);
                List<String> extra = new ArrayList<>(actual);
                expected.forEach(extra::remove);
                throw new AssertionError(check.statement + ": the table has " + actual.size() + " rows, expected "
                        + expected.size() + "; missing " + limit(missing) + ", extra " + limit(extra));
            }
        } finally {
            con.rollback();
            con.setAutoCommit(true);
            try (Statement s = con.createStatement()) {
                s.execute("DROP TABLE " + SCRATCH);
            } catch (SQLException e) {
                // the next check drops it
            }
        }
    }

    private static String limit(List<String> rows) {
        return rows.stream().limit(5).collect(Collectors.toList()) + (rows.size() > 5 ? " ..." : "");
    }

    private Check delete(DamengTable table) {
        Check check = new Check();
        String name = table.getName();
        String p = DamengToStringVisitor
                .asString(new DamengExpressionGenerator(state).setColumns(table.getColumns()).generatePredicate());
        check.statement = "DELETE FROM " + name + " WHERE " + p;
        check.countQueries.add("SELECT COUNT(*) FROM " + name + " WHERE " + p);
        check.expectedInserts.add("INSERT INTO " + SCRATCH + " SELECT * FROM " + name + " WHERE (CASE WHEN " + p
                + " THEN 0 ELSE 1 END) = 1");
        return check;
    }

    private Check update(DamengTable table) {
        Check check = new Check();
        String name = table.getName();
        DamengExpressionGenerator gen = new DamengExpressionGenerator(state).setColumns(table.getColumns());
        List<DamengColumn> columns = Randomly.nonEmptySubset(table.getColumns());
        String p = Randomly.getBoolean() ? DamengToStringVisitor.asString(gen.generatePredicate()) : null;
        List<String> sets = new ArrayList<>();
        List<String> select = new ArrayList<>();
        for (DamengColumn c : table.getColumns()) {
            String ref = name + "." + c.getName();
            if (!columns.contains(c)) {
                select.add(ref);
                continue;
            }
            String value = DamengToStringVisitor.asString(
                    Randomly.getBoolean() ? gen.generateExpression(c.getType()) : gen.generateConstant(c.getType()));
            sets.add(c.getName() + " = " + value);
            select.add(p == null ? value : "CASE WHEN " + p + " THEN " + cast(value, c) + " ELSE " + ref + " END");
        }
        String where = p == null ? "" : " WHERE " + p;
        check.statement = "UPDATE " + name + " SET " + String.join(", ", sets) + where;
        check.countQueries.add("SELECT COUNT(*) FROM " + name + where);
        check.expectedInserts.add("INSERT INTO " + SCRATCH + " SELECT " + String.join(", ", select) + " FROM " + name);
        return check;
    }

    private Check merge(DamengTable table) {
        Check check = new Check();
        String name = table.getName();
        DamengMergeGenerator merge = DamengMergeGenerator.generate(state, table, true);
        check.statement = merge.asString();
        String source = merge.getSourceItem();
        String on = merge.getOn();
        if (merge.hasUpdate()) {
            String updateWhere = merge.getUpdateWhere();
            check.countQueries.add("SELECT COUNT(*) FROM " + name + " JOIN " + source + " ON (" + on + ")"
                    + (updateWhere == null ? "" : " WHERE " + updateWhere));
            check.duplicateQuery = "SELECT COUNT(*) FROM (SELECT " + name + ".ROWID FROM " + name + " JOIN " + source
                    + " ON (" + on + ") GROUP BY " + name + ".ROWID HAVING COUNT(*) > 1)";
            String matched = DamengMergeGenerator.SOURCE_ALIAS + "." + DamengMergeGenerator.MARKER + " = 1"
                    + (updateWhere == null ? "" : " AND (" + updateWhere + ")");
            List<String> select = new ArrayList<>();
            for (DamengColumn c : table.getColumns()) {
                String ref = name + "." + c.getName();
                int i = merge.getSetColumns().indexOf(c);
                select.add(i == -1 ? ref : "CASE WHEN " + matched + " THEN " + cast(merge.getSetValues().get(i), c)
                        + " ELSE " + ref + " END");
            }
            check.expectedInserts.add("INSERT INTO " + SCRATCH + " SELECT " + String.join(", ", select) + " FROM "
                    + name + " LEFT JOIN " + source + " ON (" + on + ")");
        } else {
            check.expectedInserts.add("INSERT INTO " + SCRATCH + " SELECT * FROM " + name);
        }
        if (merge.hasInsert()) {
            String insertWhere = merge.getInsertWhere();
            String where = " WHERE NOT EXISTS (SELECT 1 FROM " + name + " WHERE " + on + ")"
                    + (insertWhere == null ? "" : " AND (" + insertWhere + ")");
            check.countQueries.add("SELECT COUNT(*) FROM " + source + where);
            check.expectedInserts.add("INSERT INTO " + SCRATCH + " ("
                    + merge.getInsertColumns().stream().map(DamengColumn::getName).collect(Collectors.joining(", "))
                    + ") SELECT " + String.join(", ", merge.getInsertValues()) + " FROM " + source + where);
        }
        return check;
    }

    // CASE WHEN p THEN e ELSE c END has the type that e and c have in common, which can lose digits (a DOUBLE e and a
    // DECIMAL c make a DOUBLE), so e is cast to the column's type first, as storing it would convert it
    private static String cast(String value, DamengColumn c) {
        return "CAST(" + value + " AS " + c.getType().toDDL() + ")";
    }

    private long execute(Connection con, String sql) {
        try (Statement s = con.createStatement()) {
            return s.executeLargeUpdate(sql);
        } catch (SQLException e) {
            throw handle(sql, e);
        }
    }

    private long count(Connection con, String sql) {
        try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            rs.next();
            return rs.getLong(1);
        } catch (SQLException e) {
            throw handle(sql, e);
        }
    }

    private List<String> rows(Connection con, String sql) {
        List<String> rows = new ArrayList<>();
        try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            int n = rs.getMetaData().getColumnCount();
            while (rs.next()) {
                StringBuilder sb = new StringBuilder();
                for (int i = 1; i <= n; i++) {
                    if (i != 1) {
                        sb.append(" | ");
                    }
                    String value = rs.getString(i);
                    // a computed -0.0 can be stored as -0.0 or as 0.0, which are equal
                    if (value != null && NEGATIVE_ZERO.matcher(value).matches()) {
                        value = value.substring(1);
                    }
                    sb.append(value);
                }
                rows.add(sb.toString());
            }
        } catch (SQLException e) {
            throw handle(sql, e);
        }
        Collections.sort(rows);
        return rows;
    }

    private RuntimeException handle(String sql, SQLException e) {
        if (errors.errorIsExpected(e.getMessage())) {
            throw new IgnoreMeException();
        }
        throw new AssertionError(sql, e);
    }

}
