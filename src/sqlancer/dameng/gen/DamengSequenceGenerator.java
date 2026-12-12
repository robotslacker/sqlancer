package sqlancer.dameng.gen;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import sqlancer.IgnoreMeException;
import sqlancer.Randomly;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.common.query.SQLQueryAdapter;
import sqlancer.dameng.DamengErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;

/**
 * CREATE SEQUENCE and ALTER SEQUENCE. Values stay within BIGINT: a bound beyond it would make an "extended" sequence
 * (DEC(30) values), which ALTER SEQUENCE cannot turn an ordinary sequence into.
 */
public final class DamengSequenceGenerator {

    public static final BigInteger LONG_MAX = BigInteger.valueOf(Long.MAX_VALUE);
    public static final BigInteger LONG_MIN = BigInteger.valueOf(Long.MIN_VALUE);

    private DamengSequenceGenerator() {
    }

    /** The options of a CREATE SEQUENCE; a null field is an option that is left out. */
    public static final class Spec {
        private BigInteger increment;
        private BigInteger start;
        private BigInteger minValue;
        private boolean noMinValue;
        private BigInteger maxValue;
        private boolean noMaxValue;
        private Boolean cycle;
        // 0 for NOCACHE
        private Integer cache;
        private Boolean order;

        public BigInteger getIncrement() {
            return increment;
        }

        public BigInteger getStart() {
            return start;
        }

        public BigInteger getMinValue() {
            return minValue;
        }

        public BigInteger getMaxValue() {
            return maxValue;
        }

        public void setNoCache() {
            cache = 0;
        }

        // without a CACHE option, a sequence is cached
        public boolean isCached() {
            return cache == null || cache != 0;
        }

        public boolean isCycle() {
            return cycle != null && cycle;
        }

        /**
         * A random set of options: mostly a small range, so that sequences reach their bounds and cycle, and sometimes
         * bounds and increments near the limits of BIGINT.
         *
         * @return the options
         */
        public static Spec random() {
            Spec s = new Spec();
            if (Randomly.getBoolean()) {
                long increment = Randomly.fromOptions(1L, 1L, -1L, 2L, 3L, -2L, -3L, 5L, -7L);
                s.increment = Randomly.getBoolean() && increment == 1 ? null : BigInteger.valueOf(increment);
                long min = Randomly.getNotCachedInteger(-20, 10);
                long max = min + Randomly.getNotCachedInteger(1, 40);
                if (!Randomly.getBooleanWithRatherLowProbability()) {
                    s.minValue = BigInteger.valueOf(min);
                }
                if (!Randomly.getBooleanWithRatherLowProbability()) {
                    s.maxValue = BigInteger.valueOf(max);
                }
                if (Randomly.getBoolean()) {
                    s.start = BigInteger.valueOf(Randomly.getNotCachedInteger((int) min, (int) max + 1));
                }
            } else {
                s.increment = randomIncrement(Randomly.getBoolean());
                boolean ascending = s.increment.signum() > 0;
                if (Randomly.getBoolean()) {
                    s.maxValue = nearLimit(Randomly.getBoolean() || ascending);
                } else if (Randomly.getBooleanWithRatherLowProbability()) {
                    s.noMaxValue = true;
                }
                if (Randomly.getBoolean()) {
                    s.minValue = nearLimit(!Randomly.getBoolean() && !ascending);
                } else if (Randomly.getBooleanWithRatherLowProbability()) {
                    s.noMinValue = true;
                }
                if (Randomly.getBoolean()) {
                    s.start = nearLimit(ascending == Randomly.getBooleanWithRatherLowProbability());
                }
            }
            if (Randomly.getBoolean()) {
                s.cycle = Randomly.getBoolean();
            }
            switch (Randomly.fromOptions(0, 1, 2)) {
            case 0:
                break;
            case 1:
                s.cache = 0;
                break;
            default:
                s.cache = (int) Randomly.getNotCachedInteger(2, 11);
                break;
            }
            if (Randomly.getBooleanWithRatherLowProbability()) {
                s.order = Randomly.getBoolean();
            }
            return s;
        }

        // the options, in a random order
        public String toSql() {
            List<String> options = new ArrayList<>();
            if (increment != null) {
                options.add("INCREMENT BY " + increment);
            }
            if (start != null) {
                options.add("START WITH " + start);
            }
            if (minValue != null) {
                options.add("MINVALUE " + minValue);
            } else if (noMinValue) {
                options.add("NOMINVALUE");
            }
            if (maxValue != null) {
                options.add("MAXVALUE " + maxValue);
            } else if (noMaxValue) {
                options.add("NOMAXVALUE");
            }
            if (cycle != null) {
                options.add(cycle ? "CYCLE" : "NOCYCLE");
            }
            if (cache != null) {
                options.add(cache == 0 ? "NOCACHE" : "CACHE " + cache);
            }
            if (order != null) {
                options.add(order ? "ORDER" : "NOORDER");
            }
            Collections.shuffle(options);
            return options.isEmpty() ? "" : " " + String.join(" ", options);
        }
    }

    // a non-zero increment: mostly small, sometimes huge
    public static BigInteger randomIncrement(boolean ascending) {
        BigInteger magnitude;
        switch (Randomly.fromOptions(0, 0, 1, 2)) {
        case 0:
            magnitude = BigInteger.valueOf(Randomly.getNotCachedInteger(1, 11));
            break;
        case 1:
            magnitude = LONG_MAX.divide(BigInteger.valueOf(Randomly.getNotCachedInteger(1, 5)));
            break;
        default:
            magnitude = BigInteger.valueOf(Math.floorMod(Randomly.getNonCachedInteger(), Long.MAX_VALUE) + 1);
            break;
        }
        return ascending ? magnitude : magnitude.negate();
    }

    // a value at most 20 away from the largest (or the smallest) BIGINT
    public static BigInteger nearLimit(boolean top) {
        BigInteger offset = BigInteger.valueOf(Randomly.getNotCachedInteger(0, 21));
        return top ? LONG_MAX.subtract(offset) : LONG_MIN.add(offset);
    }

    public static SQLQueryAdapter create(DamengGlobalState globalState) {
        String sql = "CREATE SEQUENCE " + globalState.getSchema().getFreeSequenceName() + Spec.random().toSql();
        ExpectedErrors errors = new ExpectedErrors();
        DamengErrors.addSequenceErrors(errors);
        return new SQLQueryAdapter(sql, errors, true);
    }

    public static SQLQueryAdapter alter(DamengGlobalState globalState) {
        List<String> sequences = globalState.getSchema().getSequences();
        if (sequences.isEmpty()) {
            throw new IgnoreMeException();
        }
        String option;
        switch (Randomly.fromOptions("INCREMENT", "MAXVALUE", "MINVALUE", "CYCLE", "CACHE", "CURRENT", "RESTART")) {
        case "INCREMENT":
            option = "INCREMENT BY " + randomIncrement(Randomly.getBoolean());
            break;
        case "MAXVALUE":
            option = Randomly.getBooleanWithRatherLowProbability() ? "NOMAXVALUE"
                    : "MAXVALUE " + Randomly.getNotCachedInteger(-10, 100);
            break;
        case "MINVALUE":
            option = Randomly.getBooleanWithRatherLowProbability() ? "NOMINVALUE"
                    : "MINVALUE " + Randomly.getNotCachedInteger(-100, 10);
            break;
        case "CYCLE":
            option = Randomly.fromOptions("CYCLE", "NOCYCLE");
            break;
        case "CACHE":
            option = Randomly.fromOptions("NOCACHE", "CACHE " + Randomly.getNotCachedInteger(2, 11));
            break;
        case "CURRENT":
            option = "CURRENT VALUE " + Randomly.getNotCachedInteger(-10, 100);
            break;
        default:
            option = "RESTART";
            break;
        }
        ExpectedErrors errors = new ExpectedErrors();
        DamengErrors.addSequenceErrors(errors);
        return new SQLQueryAdapter("ALTER SEQUENCE " + Randomly.fromList(sequences) + " " + option, errors);
    }

}
