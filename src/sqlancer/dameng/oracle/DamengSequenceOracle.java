package sqlancer.dameng.oracle;

import java.math.BigInteger;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import sqlancer.IgnoreMeException;
import sqlancer.Randomly;
import sqlancer.common.oracle.TestOracle;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.dameng.DamengBugs;
import sqlancer.dameng.DamengConnection;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;
import sqlancer.dameng.gen.DamengExpressionGenerator;
import sqlancer.dameng.gen.DamengSequenceGenerator;
import sqlancer.dameng.gen.DamengSequenceGenerator.Spec;

/**
 * Checks the values of a sequence against a model of it, as the DM SQL manual describes sequences (3.10, CREATE
 * SEQUENCE and ALTER SEQUENCE). The oracle creates a sequence {@value #SEQUENCE} with random options and takes values
 * from it in several ways: SELECT NEXTVAL FROM DUAL, SELECT NEXTVAL FROM t WHERE p (one value per row of the result),
 * INSERT ... SELECT and INSERT ... VALUES into a scratch table {@value #SCRATCH}, and UPDATE of that table; it also
 * reads CURRVAL and alters the sequence in between. Values that come in a set (one per row) are compared as a multiset.
 *
 * <p>
 * The model: the first NEXTVAL returns the start value, which defaults to MINVALUE for an ascending sequence and to
 * MAXVALUE for a descending one (MINVALUE defaults to 1 and MAXVALUE to the largest BIGINT for an ascending sequence;
 * MAXVALUE to -1 and MINVALUE to the smallest BIGINT for a descending one). Every next one returns the last value plus
 * the increment; past MAXVALUE (MINVALUE) a CYCLE sequence starts again at MINVALUE (MAXVALUE), and a NOCYCLE sequence
 * fails with "Sequence overflow" and keeps its value. ALTER ... CURRENT VALUE v makes the next NEXTVAL return v, and
 * RESTART makes it return MINVALUE (MAXVALUE). ALTER ... INCREMENT BY i before the first NEXTVAL (or after a CURRENT
 * VALUE or a RESTART) moves the pending value by i minus the old increment, and widens the bounds to it if need be.
 * When the last ALTER failed, the sequence is as it was.
 */
public class DamengSequenceOracle implements TestOracle<DamengGlobalState> {

    static final String SEQUENCE = "SEQX";
    static final String SCRATCH = "SEQXT";
    private static final String OVERFLOW = "Sequence overflow";
    private static final String CURRVAL_UNDEFINED = "currval is undefined";

    private final DamengGlobalState state;
    private final ExpectedErrors expressionErrors = new ExpectedErrors();
    private final ExpectedErrors sequenceErrors = new ExpectedErrors();
    private final StringBuilder log = new StringBuilder();
    private Connection con;

    public DamengSequenceOracle(DamengGlobalState state) {
        this.state = state;
        DamengErrors.addExpressionErrors(expressionErrors);
        DamengErrors.addSequenceErrors(sequenceErrors);
    }

    /** The state of the sequence. */
    static final class Model {
        private BigInteger increment;
        private BigInteger min;
        private BigInteger max;
        private boolean cycle;
        private boolean cached;
        // the value the next NEXTVAL returns, if pending, and the value of CURRVAL (null: undefined in the session)
        private BigInteger next;
        private boolean pending = true;
        private BigInteger last;
        private boolean boundsAltered;

        Model(Spec spec) {
            increment = spec.getIncrement() == null ? BigInteger.ONE : spec.getIncrement();
            boolean ascending = isAscending();
            min = spec.getMinValue() != null ? spec.getMinValue()
                    : ascending ? BigInteger.ONE : DamengSequenceGenerator.LONG_MIN;
            max = spec.getMaxValue() != null ? spec.getMaxValue()
                    : ascending ? DamengSequenceGenerator.LONG_MAX : BigInteger.ONE.negate();
            cycle = spec.isCycle();
            cached = spec.isCached();
            next = spec.getStart() != null ? spec.getStart() : ascending ? min : max;
        }

        Model copy() {
            Model m = new Model(new Spec());
            m.increment = increment;
            m.min = min;
            m.max = max;
            m.cycle = cycle;
            m.cached = cached;
            m.next = next;
            m.pending = pending;
            m.last = last;
            m.boundsAltered = boundsAltered;
            return m;
        }

        boolean isAscending() {
            return increment.signum() > 0;
        }

        // the value of the next NEXTVAL, or null if it overflows
        BigInteger peek() {
            if (pending) {
                return next;
            }
            BigInteger v = last.add(increment);
            if (isAscending() ? v.compareTo(max) > 0 : v.compareTo(min) < 0) {
                if (!cycle) {
                    return null;
                }
                return isAscending() ? min : max;
            }
            return v;
        }

        BigInteger nextValue() {
            BigInteger v = peek();
            if (v != null) {
                last = v;
                pending = false;
            }
            return v;
        }

        @Override
        public String toString() {
            return String.format("increment %s, min %s, max %s, %s, %s, %s %s, CURRVAL %s", increment, min, max,
                    cycle ? "CYCLE" : "NOCYCLE", cached ? "CACHE" : "NOCACHE", pending ? "pending" : "last",
                    pending ? next : last, last);
        }
    }

    @Override
    public void check() throws SQLException {
        con = ((DamengConnection) state.getConnection()).getJdbcConnection();
        log.setLength(0);
        dropQuietly("DROP SEQUENCE " + SEQUENCE);
        dropQuietly("DROP TABLE " + SCRATCH);
        Spec spec = Spec.random();
        if (DamengBugs.bug21 && spec.isCycle()) {
            spec.setNoCache();
        }
        try {
            if (!ddl("CREATE SEQUENCE " + SEQUENCE + spec.toSql())) {
                throw new IgnoreMeException();
            }
            Model model = new Model(spec);
            note(model);
            ddl("CREATE TABLE " + SCRATCH + " (V BIGINT)");
            int steps = (int) Randomly.getNotCachedInteger(3, 16);
            for (int i = 0; i < steps; i++) {
                if (!step(model)) {
                    break;
                }
            }
        } finally {
            state.getState().getLocalState().log(log.toString());
            dropQuietly("DROP SEQUENCE " + SEQUENCE);
            dropQuietly("DROP TABLE " + SCRATCH);
        }
    }

    // one way of taking values (or of altering the sequence); false if the state of the sequence is no longer known
    private boolean step(Model model) throws SQLException {
        String nextval = SEQUENCE + ".NEXTVAL";
        switch (Randomly.fromOptions("DUAL", "DUAL", "CURRVAL", "SELECT", "INSERT_SELECT", "INSERT_VALUES", "UPDATE",
                "ALTER", "ALTER")) {
        case "DUAL":
            return takeValues(model, "SELECT " + nextval + " FROM DUAL", 1, null);
        case "CURRVAL":
            String sql = "SELECT " + SEQUENCE + ".CURRVAL FROM DUAL";
            try {
                BigInteger v = new BigInteger(values(sql).get(0));
                if (model.last == null || !v.equals(model.last)) {
                    throw fail(sql + " returned " + v + ", expected " + (model.last == null ? "an error" : model.last));
                }
            } catch (SQLException e) {
                if (model.last != null || !e.getMessage().contains(CURRVAL_UNDEFINED)) {
                    throw fail(sql + " failed, expected " + model.last, e);
                }
                log.append("-- ").append(e.getMessage()).append('\n');
            }
            return true;
        case "SELECT":
        case "INSERT_SELECT":
            DamengTable table = state.getSchema().getRandomTable();
            String from = " FROM " + table.getName();
            if (Randomly.getBoolean()) {
                DamengExpressionGenerator gen = new DamengExpressionGenerator(state).setColumns(table.getColumns());
                from += " WHERE " + DamengToStringVisitor.asString(gen.generatePredicate());
            }
            long rows;
            try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery("SELECT COUNT(*)" + from)) {
                rs.next();
                rows = rs.getLong(1);
            } catch (SQLException e) {
                if (expressionErrors.errorIsExpected(e.getMessage())) {
                    return true;
                }
                throw fail("SELECT COUNT(*)" + from, e);
            }
            log.append("-- SELECT COUNT(*)").append(from).append(": ").append(rows).append('\n');
            if (rows > 1000) {
                return true;
            }
            if (Randomly.getBoolean()) {
                return takeValues(model, "SELECT " + nextval + from, (int) rows, null);
            }
            execute("DELETE FROM " + SCRATCH);
            return takeValues(model, "INSERT INTO " + SCRATCH + " SELECT " + nextval + from, (int) rows,
                    "SELECT V FROM " + SCRATCH);
        case "INSERT_VALUES":
            execute("DELETE FROM " + SCRATCH);
            int n = (int) Randomly.getNotCachedInteger(1, 5);
            return takeValues(model,
                    "INSERT INTO " + SCRATCH + " VALUES "
                            + String.join(", ", Collections.nCopies(n, "(" + nextval + ")")),
                    n, "SELECT V FROM " + SCRATCH);
        case "UPDATE":
            execute("DELETE FROM " + SCRATCH);
            int k = (int) Randomly.getNotCachedInteger(0, 5);
            if (k != 0) {
                execute("INSERT INTO " + SCRATCH + " VALUES " + String.join(", ", Collections.nCopies(k, "(0)")));
            }
            return takeValues(model, "UPDATE " + SCRATCH + " SET V = " + nextval, k, "SELECT V FROM " + SCRATCH);
        default:
            alter(model);
            return true;
        }
    }

    // Runs a statement that takes the next n values, and checks them: the rows of the query, or, for a statement that
    // changes the scratch table, the rows of the result query.
    private boolean takeValues(Model model, String sql, int n, String resultQuery) throws SQLException {
        Model after = model.copy();
        List<BigInteger> expected = new ArrayList<>();
        boolean overflow = false;
        for (int i = 0; i < n; i++) {
            BigInteger v = after.nextValue();
            if (v == null) {
                overflow = true;
                break;
            }
            expected.add(v);
        }
        List<String> actual;
        try {
            if (resultQuery == null) {
                actual = values(sql);
            } else {
                long count = execute(sql);
                if (count != n) {
                    throw fail(sql + " changed " + count + " rows, expected " + n);
                }
                actual = values(resultQuery);
            }
        } catch (SQLException e) {
            log.append("-- ").append(e.getMessage()).append('\n');
            if (e.getMessage().contains(OVERFLOW)) {
                if (!overflow) {
                    throw fail(sql + " failed, expected " + expected + " (" + model + ")", e);
                }
                // a single value that overflows is not taken; of several, those before it may be
                return n == 1;
            }
            if (expressionErrors.errorIsExpected(e.getMessage())) {
                return false;
            }
            throw fail(sql, e);
        }
        if (overflow) {
            throw fail(sql + " returned " + actual + ", expected Sequence overflow after " + expected + " (" + model
                    + ")");
        }
        List<BigInteger> got = new ArrayList<>();
        for (String v : actual) {
            got.add(new BigInteger(v));
        }
        Collections.sort(got);
        Collections.sort(expected);
        if (!got.equals(expected)) {
            throw fail(sql + " gave " + got + ", expected " + expected + " (" + model + ")");
        }
        model.increment = after.increment;
        model.last = after.last;
        model.pending = after.pending;
        model.next = after.next;
        note(model);
        return true;
    }

    private void alter(Model model) throws SQLException {
        BigInteger reference = model.pending ? model.next : model.last;
        Model after = model.copy();
        String option;
        switch (Randomly.fromOptions("INCREMENT", "MAXVALUE", "MINVALUE", "CYCLE", "CACHE", "CURRENT", "RESTART")) {
        case "INCREMENT":
            BigInteger increment = DamengSequenceGenerator.randomIncrement(model.isAscending());
            option = "INCREMENT BY " + increment;
            if (model.pending) {
                after.next = model.next.add(increment).subtract(model.increment);
                if (DamengBugs.bug22 && (after.next.compareTo(model.max) > 0 || after.next.compareTo(model.min) < 0)) {
                    return;
                }
                after.min = after.min.min(after.next);
                after.max = after.max.max(after.next);
                after.boundsAltered = true;
            }
            after.increment = increment;
            break;
        case "MAXVALUE":
            if (Randomly.getBooleanWithRatherLowProbability()) {
                option = "NOMAXVALUE";
                after.max = model.isAscending() ? DamengSequenceGenerator.LONG_MAX : BigInteger.ONE.negate();
            } else {
                after.max = clamp(reference.add(BigInteger.valueOf(Randomly.getNotCachedInteger(-3, 30))));
                option = "MAXVALUE " + after.max;
            }
            after.boundsAltered = true;
            break;
        case "MINVALUE":
            if (Randomly.getBooleanWithRatherLowProbability()) {
                option = "NOMINVALUE";
                after.min = model.isAscending() ? BigInteger.ONE : DamengSequenceGenerator.LONG_MIN;
            } else {
                after.min = clamp(reference.subtract(BigInteger.valueOf(Randomly.getNotCachedInteger(-3, 30))));
                option = "MINVALUE " + after.min;
            }
            after.boundsAltered = true;
            break;
        case "CYCLE":
            after.cycle = Randomly.getBoolean() && !(DamengBugs.bug21 && model.cached);
            option = after.cycle ? "CYCLE" : "NOCYCLE";
            break;
        case "CACHE":
            if (DamengBugs.bug21 && model.cycle) {
                option = Randomly.fromOptions("NOCACHE", "ORDER", "NOORDER");
            } else {
                option = Randomly.fromOptions("NOCACHE", "CACHE " + Randomly.getNotCachedInteger(2, 11), "ORDER",
                        "NOORDER");
            }
            if (option.startsWith("CACHE")) {
                after.cached = true;
            } else if ("NOCACHE".equals(option)) {
                after.cached = false;
            }
            break;
        case "CURRENT":
            BigInteger v;
            switch (Randomly.fromOptions(0, 1, 2)) {
            case 0:
                v = model.min.add(BigInteger.valueOf(Randomly.getNotCachedInteger(0, 3)));
                break;
            case 1:
                v = model.max.subtract(BigInteger.valueOf(Randomly.getNotCachedInteger(0, 3)));
                break;
            default:
                v = reference.add(BigInteger.valueOf(Randomly.getNotCachedInteger(-5, 6)));
                break;
            }
            v = clamp(v);
            option = Randomly.getBoolean() ? "CURRENT VALUE " + v : "RESTART START WITH " + v;
            after.next = v;
            after.pending = true;
            break;
        default:
            if (model.boundsAltered) {
                // RESTART goes back to the MINVALUE (MAXVALUE) the sequence was created with
                return;
            }
            option = "RESTART";
            after.next = model.isAscending() ? model.min : model.max;
            after.pending = true;
            break;
        }
        if (ddl("ALTER SEQUENCE " + SEQUENCE + " " + option)) {
            model.increment = after.increment;
            model.min = after.min;
            model.max = after.max;
            model.cycle = after.cycle;
            model.cached = after.cached;
            model.next = after.next;
            model.pending = after.pending;
            model.boundsAltered = after.boundsAltered;
            note(model);
        }
    }

    private static BigInteger clamp(BigInteger v) {
        return v.max(DamengSequenceGenerator.LONG_MIN).min(DamengSequenceGenerator.LONG_MAX);
    }

    private void note(Model model) {
        log.append("-- ").append(model).append('\n');
    }

    // a DDL statement; false if it failed with an expected error
    private boolean ddl(String sql) {
        log.append(sql).append(";\n");
        try (Statement s = con.createStatement()) {
            s.execute(sql);
            return true;
        } catch (SQLException e) {
            if (sequenceErrors.errorIsExpected(e.getMessage())) {
                log.append("-- ").append(e.getMessage()).append('\n');
                return false;
            }
            throw fail(sql, e);
        }
    }

    private long execute(String sql) throws SQLException {
        log.append(sql).append(";\n");
        try (Statement s = con.createStatement()) {
            return s.executeLargeUpdate(sql);
        }
    }

    private List<String> values(String sql) throws SQLException {
        log.append(sql).append(";\n");
        List<String> values = new ArrayList<>();
        try (Statement s = con.createStatement(); ResultSet rs = s.executeQuery(sql)) {
            while (rs.next()) {
                values.add(rs.getString(1));
            }
        }
        log.append("-- ").append(values.size() > 20 ? values.subList(0, 20) + " ..." : values).append('\n');
        return values;
    }

    private void dropQuietly(String sql) {
        try (Statement s = con.createStatement()) {
            s.execute(sql);
        } catch (SQLException e) {
            // there is none
        }
    }

    private AssertionError fail(String message) {
        return new AssertionError(message);
    }

    private AssertionError fail(String message, SQLException e) {
        return new AssertionError(message, e);
    }

}
