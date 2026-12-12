package sqlancer.dameng.gen;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import sqlancer.Randomly;
import sqlancer.common.gen.NoRECGenerator;
import sqlancer.common.gen.TLPWhereGenerator;
import sqlancer.common.gen.TypedExpressionGenerator;
import sqlancer.common.schema.AbstractTables;
import sqlancer.dameng.DamengBugs;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengCompositeDataType;
import sqlancer.dameng.DamengSchema.DamengDataType;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;
import sqlancer.dameng.ast.DamengBetweenOperation;
import sqlancer.dameng.ast.DamengBinaryOperation;
import sqlancer.dameng.ast.DamengBinaryOperation.DamengBinaryArithmeticOperator;
import sqlancer.dameng.ast.DamengBinaryOperation.DamengBinaryComparisonOperator;
import sqlancer.dameng.ast.DamengBinaryOperation.DamengBinaryLogicalOperator;
import sqlancer.dameng.ast.DamengBinaryOperation.DamengLikeOperator;
import sqlancer.dameng.ast.DamengBinaryOperation.DamengStringOperator;
import sqlancer.dameng.ast.DamengCaseOperation;
import sqlancer.dameng.ast.DamengColumnReference;
import sqlancer.dameng.ast.DamengCommonTableExpression;
import sqlancer.dameng.ast.DamengConstant;
import sqlancer.dameng.ast.DamengExpression;
import sqlancer.dameng.ast.DamengExtract;
import sqlancer.dameng.ast.DamengFunction;
import sqlancer.dameng.ast.DamengInOperation;
import sqlancer.dameng.ast.DamengJoin;
import sqlancer.dameng.ast.DamengKeyword;
import sqlancer.dameng.ast.DamengSelect;
import sqlancer.dameng.ast.DamengSubquery;
import sqlancer.dameng.ast.DamengTableReference;
import sqlancer.dameng.ast.DamengUnaryPostfixOperation;
import sqlancer.dameng.ast.DamengUnaryPostfixOperation.DamengUnaryPostfixOperator;
import sqlancer.dameng.ast.DamengUnaryPrefixOperation;
import sqlancer.dameng.ast.DamengUnaryPrefixOperation.DamengUnaryPrefixOperator;
import sqlancer.dameng.ast.DamengWindowFunction;

/**
 * A typed expression generator. Every operand has the type its operator expects, so that a query should never fail on
 * an implicit conversion. PREDICATE and BOOLEAN are kept apart because DM keeps them apart (see
 * {@link DamengDataType}): a predicate is never used as a value, and a BOOLEAN value can stand where a condition is
 * expected.
 */
public final class DamengExpressionGenerator
        extends TypedExpressionGenerator<DamengExpression, DamengColumn, DamengCompositeDataType>
        implements NoRECGenerator<DamengSelect, DamengJoin, DamengExpression, DamengTable, DamengColumn>,
        TLPWhereGenerator<DamengSelect, DamengJoin, DamengExpression, DamengTable, DamengColumn> {

    // subqueries nest at most this deep (a subquery's own WHERE can hold one more level)
    private static final int MAX_SUBQUERY_DEPTH = 2;
    private static final Pattern COLUMN_REFERENCE = Pattern.compile("\\b[A-Z]+[0-9]+\\.C[0-9]+\\b");
    private static final int COLUMN_FREE_RETRIES = 5;

    private final DamengGlobalState globalState;
    private List<DamengTable> tables;
    // 0 at the top level, n inside n subqueries; also names the alias of a subquery's table (S1, S2, ...)
    private int subqueryDepth;
    // in aggregate mode (a HAVING clause, or the select list of a grouped query), columns are the grouping columns,
    // and these are the columns that aggregates may range over
    private List<DamengColumn> aggregateColumns;
    // set by getRandomJoinClauses when the query has an outer join and robotslacker/sqlancer#11 / #12 are open
    private boolean noSubqueriesForOuterJoin;
    // the WITH clause of the queries generated after setTablesAndColumns, whose tables are among the query's tables
    private List<DamengCommonTableExpression> commonTableExpressions = new ArrayList<>();

    private enum PredicateExpression {
        LOGICAL, NOT, COMPARISON, IS_NULL, BETWEEN, IN, LIKE, BOOLEAN_VALUE
    }

    private enum NumericExpression {
        ARITHMETIC, UNARY, FUNCTION, CASE, FROM_DATETIME, GENERIC_FUNCTION
    }

    private enum StringExpression {
        CONCAT, FUNCTION, CASE, GENERIC_FUNCTION
    }

    private enum DatetimeExpression {
        ADD_DAYS_OPERATOR, FUNCTION, CASE, GENERIC_FUNCTION
    }

    // functions that take and return values of one type, whatever the type
    private enum GenericFunction {
        COALESCE, NVL, IFNULL, NULLIF, GREATEST, LEAST, NVL2, DECODE
    }

    // the format elements that TRUNC and ROUND take for a datetime; the time ones leave a DATE as it is
    private static final String[] DATE_FORMATS = { "CC", "YYYY", "YEAR", "Q", "MM", "MONTH", "DD", "DDD", "IW", "WW",
            "W", "D", "DAY", "HH", "HH24", "MI" };
    private static final String[] DAY_NAMES = { "MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY",
            "SUNDAY", "MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN" };
    private static final String[] DATEADD_UNITS = { "YEAR", "QUARTER", "MONTH", "WEEK", "DAY", "HOUR", "MINUTE",
            "SECOND", "MS" };
    private static final String[] TO_CHAR_DATE_FORMATS = { "YYYY-MM-DD", "YYYY", "MM", "DD", "DDD", "Q", "WW", "D",
            "DY", "MONTH", "HH24:MI:SS", "YYYY-MM-DD HH24:MI:SS.FF" };
    private static final String[] TO_CHAR_TIME_FORMATS = { "HH24:MI:SS", "HH24", "MI", "SS", "HH24:MI:SS.FF" };
    private static final String[] TO_CHAR_NUMBER_FORMATS = { "99999.99", "0000", "S9999", "9999999999D999" };

    public DamengExpressionGenerator(DamengGlobalState globalState) {
        this.globalState = globalState;
    }

    private static DamengCompositeDataType type(DamengDataType t) {
        return DamengCompositeDataType.fromType(t);
    }

    @Override
    protected DamengExpression generateExpression(DamengCompositeDataType type, int depth) {
        if (depth >= globalState.getOptions().getMaxExpressionDepth() || Randomly.getBooleanWithSmallProbability()) {
            return generateLeafNode(type);
        }
        if (type.getType() == DamengDataType.PREDICATE) {
            if (canUseSubquery() && Randomly.getBooleanWithRatherLowProbability() && Randomly.getBoolean()) {
                return generateSubqueryPredicate(depth);
            }
        } else if (canUseSubquery() && Randomly.getBooleanWithRatherLowProbability()
                && Randomly.getBooleanWithRatherLowProbability()) {
            return generateScalarSubquery(type, depth);
        }
        switch (type.getType()) {
        case PREDICATE:
            return generatePredicate(depth);
        case BOOLEAN:
            return Randomly.getBoolean() ? generateCase(type, depth) : generateGenericFunction(type, depth);
        case INT:
        case DECIMAL:
        case DOUBLE:
            return generateNumericExpression(type.getType(), depth);
        case VARCHAR:
            return generateStringExpression(depth);
        case DATE:
        case TIMESTAMP:
            return generateDateExpression(type.getType(), depth);
        case TIME:
            // DM has no TIME arithmetic ("TIME '12:00:00' + 1" is a type mismatch)
            return Randomly.getBoolean() ? generateCase(type, depth) : generateGenericFunction(type, depth);
        default:
            throw new AssertionError(type.getType());
        }
    }

    // --- subqueries ---

    private boolean canUseSubquery() {
        return aggregateColumns == null && !noSubqueriesForOuterJoin && subqueryDepth < MAX_SUBQUERY_DEPTH
                && !globalState.getSchema().getDatabaseTables().isEmpty();
    }

    /**
     * A generator for the inside of a subquery over a random table or view, which gets the alias S1, S2, ... (one per
     * nesting level), so that it never clashes with a table of the enclosing query. A correlated subquery can also
     * refer to the columns of the enclosing query.
     *
     * @param aliased
     *            the subquery's table, under its alias
     * @param correlated
     *            whether the subquery may also refer to the columns of the enclosing query
     *
     * @return the generator
     */
    private DamengExpressionGenerator subqueryGenerator(DamengTable aliased, boolean correlated) {
        DamengExpressionGenerator inner = new DamengExpressionGenerator(globalState);
        inner.subqueryDepth = subqueryDepth + 1;
        List<DamengColumn> innerColumns = new ArrayList<>(aliased.getColumns());
        if (correlated) {
            innerColumns.addAll(columns);
        }
        inner.setColumns(innerColumns);
        return inner;
    }

    private DamengTable randomAliasedTable() {
        DamengTable source = Randomly.fromList(globalState.getSchema().getDatabaseTables());
        return aliasedTable(source, "S" + (subqueryDepth + 1));
    }

    /**
     * A copy of a table or view under an alias, whose columns refer to it by the alias; its FROM item is "T0 alias".
     *
     * @param source
     *            the table or view
     * @param alias
     *            the alias
     *
     * @return the aliased copy
     */
    public static DamengTable aliasedTable(DamengTable source, String alias) {
        List<DamengColumn> aliasedColumns = source.getColumns().stream()
                .map(c -> new DamengColumn(c.getName(), null, c.getType())).collect(Collectors.toList());
        DamengTable aliased = new DamengTable(alias, aliasedColumns, new ArrayList<>(), source.isView());
        for (DamengColumn c : aliasedColumns) {
            c.setTable(aliased);
        }
        // the FROM item "T0 S1"
        aliased.setFromItem(source.getName() + " " + alias);
        return aliased;
    }

    private DamengSelect subquerySelect(DamengTable aliased, DamengExpressionGenerator inner, DamengExpression fetch,
            int depth) {
        DamengSelect select = new DamengSelect();
        select.setFetchColumns(List.of(fetch));
        select.setFromList(List.of(new DamengKeyword(aliased.getFromItem())));
        if (Randomly.getBoolean()) {
            select.setWhereClause(inner.generateExpression(type(DamengDataType.PREDICATE), depth + 1));
        }
        return select;
    }

    private enum SubqueryPredicate {
        EXISTS, IN, QUANTIFIED
    }

    private DamengExpression generateSubqueryPredicate(int depth) {
        DamengTable aliased = randomAliasedTable();
        DamengExpressionGenerator inner = subqueryGenerator(aliased, Randomly.getBoolean());
        // the selected value of an IN, ANY or ALL subquery refers to the enclosing query's columns only if that
        // cannot meet robotslacker/sqlancer#5 (NOT IN and ALL, and so the negations of IN and ANY that TLP makes,
        // go wrong when it is a NULL from an outer join)
        DamengExpressionGenerator selected = DamengBugs.bug5 ? subqueryGenerator(aliased, false) : inner;
        switch (Randomly.fromOptions(SubqueryPredicate.values())) {
        case EXISTS:
            return new DamengSubquery(Randomly.fromOptions(DamengSubquery.Kind.EXISTS, DamengSubquery.Kind.NOT_EXISTS),
                    null, null, subquerySelect(aliased, inner, DamengConstant.createInt(1), depth));
        case IN:
            DamengCompositeDataType inType = getRandomType();
            return new DamengSubquery(Randomly.fromOptions(DamengSubquery.Kind.IN, DamengSubquery.Kind.NOT_IN),
                    generateExpression(inType, depth + 1), null,
                    subquerySelect(aliased, inner, selected.generateExpression(inType, depth + 1), depth));
        case QUANTIFIED:
            DamengCompositeDataType qType = getRandomType();
            String comparison = DamengBinaryComparisonOperator.getRandom().getTextRepresentation().trim();
            return new DamengSubquery(Randomly.fromOptions(DamengSubquery.Kind.ANY, DamengSubquery.Kind.ALL),
                    generateExpression(qType, depth + 1), comparison,
                    subquerySelect(aliased, inner, selected.generateExpression(qType, depth + 1), depth));
        default:
            throw new AssertionError();
        }
    }

    // a scalar subquery must return at most one row ("[-4097] The query that must return one row return too many
    // rows"), so it always selects an aggregate
    private DamengExpression generateScalarSubquery(DamengCompositeDataType type, int depth) {
        DamengTable aliased = randomAliasedTable();
        // robotslacker/sqlancer#15: MIN/MAX read from an index under a correlated "outer.c < inner.c" whose outer value
        // is NULL return a value; correlated scalar subqueries use COUNT or SUM only
        boolean correlated = Randomly.getBoolean() && !(DamengBugs.bug15 && !type.getType().isNumeric());
        DamengExpressionGenerator inner = subqueryGenerator(aliased, correlated);
        // the aggregate's argument refers to the enclosing query's columns only if that cannot crash the server
        // (robotslacker/sqlancer#8)
        DamengExpressionGenerator aggregated = DamengBugs.bug8 ? subqueryGenerator(aliased, false) : inner;
        DamengExpression fetch;
        if (type.getType() == DamengDataType.INT && Randomly.getBoolean()) {
            fetch = Randomly.getBoolean() ? new DamengKeyword("COUNT(*)")
                    : function("COUNT", aggregated.generateExpression(getRandomType(), depth + 1));
        } else {
            List<String> names = new ArrayList<>();
            if (!(DamengBugs.bug15 && correlated)) {
                names.addAll(List.of("MAX", "MIN"));
            }
            if (type.getType().isNumeric()) {
                names.add("SUM");
            }
            fetch = function(Randomly.fromList(names), aggregated.generateExpression(type, depth + 1));
        }
        return DamengSubquery.scalar(subquerySelect(aliased, inner, fetch, depth));
    }

    // --- aggregates ---

    /**
     * Switches to aggregate mode, for a HAVING clause or the select list of a grouped query: the columns set with
     * setColumns are the grouping columns, which can be used as they are, and every other column is only used inside an
     * aggregate. No subqueries are generated in this mode.
     *
     * @param aggregateColumns
     *            the columns that aggregates may range over
     *
     * @return this generator
     */
    public DamengExpressionGenerator setAggregateColumns(List<DamengColumn> aggregateColumns) {
        this.aggregateColumns = aggregateColumns;
        return this;
    }

    /**
     * An aggregate over the aggregate columns (see setAggregateColumns), or over constants, of the given type.
     *
     * @param type
     *            the type of the aggregate's result
     * @param allowSum
     *            whether SUM may be used (its result over DOUBLE depends on the order in which rows are added)
     *
     * @return the aggregate
     */
    public DamengExpression generateAggregate(DamengCompositeDataType type, boolean allowSum) {
        DamengExpressionGenerator argGen = new DamengExpressionGenerator(globalState).setColumns(aggregateColumns);
        argGen.subqueryDepth = MAX_SUBQUERY_DEPTH;
        int argDepth = globalState.getOptions().getMaxExpressionDepth() - 1;
        if (type.getType() == DamengDataType.INT && Randomly.getBoolean()) {
            if (Randomly.getBoolean()) {
                return new DamengKeyword("COUNT(*)");
            }
            return function("COUNT", aggregateArgument(argGen, getRandomType(), argDepth));
        }
        List<String> names = new ArrayList<>(List.of("MAX", "MIN"));
        if (allowSum && type.getType().isNumeric()) {
            names.add("SUM");
        }
        return function(Randomly.fromList(names), aggregateArgument(argGen, type, argDepth));
    }

    // robotslacker/sqlancer#13: aggregates of constants in HAVING over a grouped view can fail with an internal error
    private static DamengExpression aggregateArgument(DamengExpressionGenerator argGen, DamengCompositeDataType type,
            int depth) {
        DamengExpression argument = argGen.generateExpression(type, depth);
        for (int i = 0; DamengBugs.bug13 && i < COLUMN_FREE_RETRIES && !referencesColumn(argument); i++) {
            argument = argGen.generateExpression(type, depth);
        }
        return argument;
    }

    private DamengExpression generatePredicate(int depth) {
        DamengCompositeDataType operandType = getRandomType();
        DamengCompositeDataType predicate = type(DamengDataType.PREDICATE);
        PredicateExpression kind = Randomly.fromOptions(PredicateExpression.values());
        switch (kind) {
        case LOGICAL:
            return new DamengBinaryOperation(generateExpression(predicate, depth + 1),
                    generateExpression(predicate, depth + 1), DamengBinaryLogicalOperator.getRandom());
        case NOT:
            return new DamengUnaryPrefixOperation(generateExpression(predicate, depth + 1),
                    DamengUnaryPrefixOperator.NOT);
        case COMPARISON:
            DamengExpression right = generateExpression(operandType, depth + 1);
            return new DamengBinaryOperation(generateComparand(operandType, depth + 1, right), right,
                    DamengBinaryComparisonOperator.getRandom());
        case IS_NULL:
            return new DamengUnaryPostfixOperation(generateExpression(operandType, depth + 1),
                    DamengUnaryPostfixOperator.getRandom());
        case BETWEEN:
            return new DamengBetweenOperation(generateExpression(operandType, depth + 1),
                    generateExpression(operandType, depth + 1), generateExpression(operandType, depth + 1),
                    Randomly.getBoolean());
        case IN:
            List<DamengExpression> list = generateExpressions(operandType, Randomly.smallNumber() + 1, depth + 1);
            return new DamengInOperation(generateComparand(operandType, depth + 1, list.get(0)), list,
                    Randomly.getBoolean());
        case LIKE:
            return new DamengBinaryOperation(generateExpression(type(DamengDataType.VARCHAR), depth + 1),
                    generateExpression(type(DamengDataType.VARCHAR), depth + 1), DamengLikeOperator.getRandom());
        case BOOLEAN_VALUE:
            return booleanValueAsPredicate(generateExpression(type(DamengDataType.BOOLEAN), depth + 1));
        default:
            throw new AssertionError();
        }
    }

    // robotslacker/sqlancer#6: two column-free operands (that may be NULL) are not compared in a multi-table query
    private DamengExpression generateComparand(DamengCompositeDataType type, int depth, DamengExpression other) {
        DamengExpression left = generateExpression(type, depth);
        if (DamengBugs.bug6 && !referencesColumn(other)) {
            for (int i = 0; i < COLUMN_FREE_RETRIES && !referencesColumn(left); i++) {
                left = generateExpression(type, depth);
            }
        }
        return left;
    }

    /**
     * Whether an expression refers to a column (T0.C1, V0.C0, S1.C2, ...).
     *
     * @param expression
     *            the expression
     *
     * @return true if it refers to a column
     */
    public static boolean referencesColumn(DamengExpression expression) {
        return COLUMN_REFERENCE.matcher(DamengToStringVisitor.asString(expression)).find();
    }

    // a bare NULL is rejected as a condition ("WHERE NULL": [-4104] Expression used as query condition)
    private static DamengExpression booleanValueAsPredicate(DamengExpression value) {
        if (value instanceof DamengConstant && ((DamengConstant) value).isNull()) {
            return DamengConstant.createBoolean(Randomly.getBoolean());
        }
        return value;
    }

    private DamengExpression generateNumericExpression(DamengDataType t, int depth) {
        DamengCompositeDataType type = type(t);
        switch (Randomly.fromOptions(NumericExpression.values())) {
        case ARITHMETIC:
            DamengBinaryArithmeticOperator op = DamengBinaryArithmeticOperator.getRandom();
            if (t == DamengDataType.INT && op == DamengBinaryArithmeticOperator.DIV) {
                op = DamengBinaryArithmeticOperator.ADD; // INT / INT may not stay an integer
            }
            return new DamengBinaryOperation(generateExpression(type, depth + 1), generateExpression(type, depth + 1),
                    op);
        case UNARY:
            return new DamengUnaryPrefixOperation(generateExpression(type, depth + 1),
                    Randomly.fromOptions(DamengUnaryPrefixOperator.PLUS, DamengUnaryPrefixOperator.MINUS));
        case FUNCTION:
            return t == DamengDataType.INT ? generateIntegerFunction(depth) : generateNumericFunction(t, depth);
        case CASE:
            return generateCase(type, depth);
        case FROM_DATETIME:
            return generateNumberFromDatetime(t, depth);
        case GENERIC_FUNCTION:
            return generateGenericFunction(type, depth);
        default:
            throw new AssertionError();
        }
    }

    // EXTRACT returns an integer for every field but SECOND, which is a DOUBLE; DATEDIFF returns an integer
    private DamengExpression generateNumberFromDatetime(DamengDataType t, int depth) {
        if (t == DamengDataType.DECIMAL) {
            return generateCase(type(t), depth);
        }
        if (t == DamengDataType.DOUBLE) {
            return new DamengExtract(DamengExtract.Field.SECOND, generateExpression(
                    type(Randomly.fromOptions(DamengDataType.TIME, DamengDataType.TIMESTAMP)), depth + 1));
        }
        if (Randomly.getBoolean()) {
            DamengExtract.Field field = Randomly.fromOptions(DamengExtract.Field.YEAR, DamengExtract.Field.MONTH,
                    DamengExtract.Field.DAY, DamengExtract.Field.HOUR, DamengExtract.Field.MINUTE);
            DamengDataType source;
            if (field == DamengExtract.Field.HOUR || field == DamengExtract.Field.MINUTE) {
                source = Randomly.fromOptions(DamengDataType.TIME, DamengDataType.TIMESTAMP);
            } else {
                source = Randomly.fromOptions(DamengDataType.DATE, DamengDataType.TIMESTAMP);
            }
            return new DamengExtract(field, generateExpression(type(source), depth + 1));
        }
        if (Randomly.getBoolean()) {
            // YEAR(d), HOUR(t), ...: integers
            if (Randomly.getBoolean()) {
                return function(
                        Randomly.fromOptions("YEAR", "MONTH", "DAY", "QUARTER", "DAYOFYEAR", "DAYOFWEEK", "WEEK"),
                        generateDateOrTimestamp(depth + 1));
            }
            return function(Randomly.fromOptions("HOUR", "MINUTE", "SECOND"), generateExpression(
                    type(Randomly.fromOptions(DamengDataType.TIME, DamengDataType.TIMESTAMP)), depth + 1));
        }
        String unit = Randomly.fromOptions("YEAR", "MONTH", "DAY", "HOUR", "MINUTE");
        return function("DATEDIFF", new DamengKeyword(unit), generateDateOrTimestamp(depth + 1),
                generateDateOrTimestamp(depth + 1));
    }

    // functions that return an integer (INTEGER or BIGINT)
    private DamengExpression generateIntegerFunction(int depth) {
        DamengCompositeDataType intType = type(DamengDataType.INT);
        switch (Randomly.fromOptions("ABS", "MOD", "SIGN", "LENGTH", "INSTR", "LOCATE", "ASCII", "BITAND")) {
        case "ABS":
            return function("ABS", generateExpression(intType, depth + 1));
        case "MOD":
            return function("MOD", generateExpression(intType, depth + 1), generateExpression(intType, depth + 1));
        case "SIGN":
            return function("SIGN", generateExpression(randomNumericType(), depth + 1));
        case "LENGTH":
            return function("LENGTH", generateString(depth + 1));
        case "INSTR":
            // INSTR(s, t[, position[, occurrence]]); an occurrence below 1 is an error
            List<DamengExpression> args = new ArrayList<>(
                    List.of(generateString(depth + 1), generateString(depth + 1)));
            if (Randomly.getBoolean()) {
                args.add(smallInteger(-3, 6, depth));
                if (Randomly.getBoolean()) {
                    args.add(smallInteger(1, 4, depth));
                }
            }
            return new DamengFunction(args, "INSTR");
        case "LOCATE":
            if (Randomly.getBoolean()) {
                return function("LOCATE", generateString(depth + 1), generateString(depth + 1));
            }
            return function("LOCATE", generateString(depth + 1), generateString(depth + 1), smallInteger(-1, 6, depth));
        case "ASCII":
            return function("ASCII", generateString(depth + 1));
        default:
            return function("BITAND", generateExpression(intType, depth + 1), generateExpression(intType, depth + 1));
        }
    }

    // functions for DECIMAL and DOUBLE; DM returns a DEC or a DOUBLE, depending on the function and its arguments
    private DamengExpression generateNumericFunction(DamengDataType t, int depth) {
        DamengCompositeDataType type = type(t);
        switch (Randomly.fromOptions("ONE_ARGUMENT", "ROUND", "TRUNC", "POWER", "MATH", "LOG", "MONTHS_BETWEEN")) {
        case "ONE_ARGUMENT":
            return function(Randomly.fromOptions("ABS", "CEIL", "CEILING", "FLOOR", "ROUND", "TRUNC", "SIGN"),
                    generateExpression(type, depth + 1));
        case "ROUND":
        case "TRUNC":
            // ROUND(x, digits), TRUNC(x, digits)
            return function(Randomly.fromOptions("ROUND", "TRUNC"), generateExpression(type, depth + 1),
                    smallInteger(-3, 7, depth));
        case "POWER":
            return function("POWER", generateExpression(type, depth + 1), smallInteger(-3, 5, depth));
        case "MATH":
            // domain errors (SQRT(-1), LN(0)) are expected errors
            return function(Randomly.fromOptions("SQRT", "EXP", "LN", "LOG10"), generateExpression(type, depth + 1));
        case "LOG":
            return function("LOG", generateExpression(type, depth + 1), generateExpression(type, depth + 1));
        default:
            return function("MONTHS_BETWEEN", generateDateOrTimestamp(depth + 1), generateDateOrTimestamp(depth + 1));
        }
    }

    private static DamengCompositeDataType randomNumericType() {
        return type(Randomly.fromOptions(DamengDataType.INT, DamengDataType.DECIMAL, DamengDataType.DOUBLE));
    }

    // a length, position, count or number of digits: mostly a small constant, sometimes any integer expression
    private DamengExpression smallInteger(int min, int maxExclusive, int depth) {
        if (Randomly.getBooleanWithRatherLowProbability()) {
            return generateExpression(type(DamengDataType.INT), depth + 1);
        }
        return DamengConstant.createInt(Randomly.getNotCachedInteger(min, maxExclusive));
    }

    private DamengExpression generateString(int depth) {
        return generateExpression(type(DamengDataType.VARCHAR), depth);
    }

    // COALESCE, NVL, NULLIF, GREATEST, DECODE, ...: functions whose result has the type of (some of) their arguments,
    // which are all of the given type. DM converts the arguments to the type of the first one, so they are of one type
    // category (not, say, a DATE and a TIMESTAMP).
    private DamengExpression generateGenericFunction(DamengCompositeDataType type, int depth) {
        GenericFunction f = Randomly.fromOptions(GenericFunction.values());
        switch (f) {
        case COALESCE:
        case GREATEST:
        case LEAST:
            return new DamengFunction(generateExpressions(type, Randomly.smallNumber() + 2, depth + 1), f.name());
        case NVL:
        case IFNULL:
        case NULLIF:
            return function(f.name(), generateExpression(type, depth + 1), generateExpression(type, depth + 1));
        case NVL2:
            return function("NVL2", generateExpression(getRandomType(), depth + 1), generateExpression(type, depth + 1),
                    generateExpression(type, depth + 1));
        case DECODE:
            // DECODE(x, search1, result1[, search2, result2][, default]); NULL matches NULL
            DamengCompositeDataType searchType = getRandomType();
            List<DamengExpression> args = new ArrayList<>();
            args.add(generateExpression(searchType, depth + 1));
            for (int i = 0; i < Randomly.smallNumber() + 1; i++) {
                args.add(generateExpression(searchType, depth + 1));
                args.add(generateExpression(type, depth + 1));
            }
            if (Randomly.getBoolean()) {
                args.add(generateExpression(type, depth + 1));
            }
            return new DamengFunction(args, "DECODE");
        default:
            throw new AssertionError(f);
        }
    }

    private DamengExpression generateDateOrTimestamp(int depth) {
        return generateExpression(type(Randomly.fromOptions(DamengDataType.DATE, DamengDataType.TIMESTAMP)), depth);
    }

    private DamengExpression generateStringExpression(int depth) {
        DamengCompositeDataType type = type(DamengDataType.VARCHAR);
        switch (Randomly.fromOptions(StringExpression.values())) {
        case CONCAT:
            return new DamengBinaryOperation(generateExpression(type, depth + 1), generateExpression(type, depth + 1),
                    DamengStringOperator.CONCAT);
        case FUNCTION:
            return generateStringFunction(depth);
        case CASE:
            return generateCase(type, depth);
        case GENERIC_FUNCTION:
            return generateGenericFunction(type, depth);
        default:
            throw new AssertionError();
        }
    }

    private DamengExpression generateStringFunction(int depth) {
        String name = Randomly.fromOptions("UPPER", "LOWER", "TRIM", "LTRIM", "RTRIM", "REVERSE", "INITCAP", "CONCAT",
                "SUBSTR", "LPAD", "RPAD", "REPLACE", "TRANSLATE", "LEFT", "RIGHT", "REPEAT", "INSERT", "CHR",
                "TO_CHAR");
        DamengExpression call;
        switch (name) {
        case "CONCAT":
            return function(name, generateString(depth + 1), generateString(depth + 1));
        case "SUBSTR":
            // SUBSTR(s, position[, length])
            if (Randomly.getBoolean()) {
                call = function(name, generateString(depth + 1), smallInteger(-4, 6, depth));
            } else {
                call = function(name, generateString(depth + 1), smallInteger(-4, 6, depth),
                        smallInteger(-1, 6, depth));
            }
            break;
        case "LPAD":
        case "RPAD":
            // LPAD(s, n[, pad]); with bug7, RPAD gets a pad, as blanks at the end can make pairs of strings that
            // compare equal
            if (Randomly.getBoolean() && !(DamengBugs.bug7 && "RPAD".equals(name))) {
                call = function(name, generateString(depth + 1), smallInteger(0, 12, depth));
            } else {
                call = function(name, generateString(depth + 1), smallInteger(0, 12, depth), generateString(depth + 1));
            }
            break;
        case "REPLACE":
            if (Randomly.getBoolean()) {
                call = function(name, generateString(depth + 1), generateString(depth + 1));
            } else {
                call = function(name, generateString(depth + 1), generateString(depth + 1), generateString(depth + 1));
            }
            break;
        case "TRANSLATE":
            call = function(name, generateString(depth + 1), generateString(depth + 1), generateString(depth + 1));
            break;
        case "LEFT":
        case "RIGHT":
            call = function(name, generateString(depth + 1), smallInteger(-2, 6, depth));
            break;
        case "REPEAT":
            call = function(name, generateString(depth + 1), smallInteger(0, 4, depth));
            break;
        case "INSERT":
            // INSERT(s, position, length, t)
            call = function(name, generateString(depth + 1), smallInteger(0, 6, depth), smallInteger(-1, 5, depth),
                    generateString(depth + 1));
            break;
        case "CHR":
            call = function(name, smallInteger(32, 127, depth));
            break;
        case "TO_CHAR":
            return generateToChar(depth);
        default:
            return function(name, generateString(depth + 1));
        }
        // with bug7 or bug10, a function that can return '' or blanks returns NULL instead, so that neither gets
        // stored
        if (DamengBugs.bug7 || DamengBugs.bug10) {
            return function("NULLIF", call, DamengConstant.createString(""));
        }
        return call;
    }

    private DamengExpression generateToChar(int depth) {
        switch (Randomly.fromOptions(DamengDataType.INT, DamengDataType.DECIMAL, DamengDataType.DOUBLE,
                DamengDataType.DATE, DamengDataType.TIME, DamengDataType.TIMESTAMP)) {
        case INT:
            if (Randomly.getBoolean()) {
                return function("TO_CHAR", generateExpression(type(DamengDataType.INT), depth + 1),
                        DamengConstant.createString(Randomly.fromOptions(TO_CHAR_NUMBER_FORMATS)));
            }
            return function("TO_CHAR", generateExpression(type(DamengDataType.INT), depth + 1));
        case DECIMAL:
        case DOUBLE:
            return function("TO_CHAR", generateExpression(randomNumericType(), depth + 1));
        case TIME:
            if (Randomly.getBoolean()) {
                return function("TO_CHAR", generateExpression(type(DamengDataType.TIME), depth + 1),
                        DamengConstant.createString(Randomly.fromOptions(TO_CHAR_TIME_FORMATS)));
            }
            return function("TO_CHAR", generateExpression(type(DamengDataType.TIME), depth + 1));
        default:
            if (Randomly.getBoolean()) {
                return function("TO_CHAR", generateDateOrTimestamp(depth + 1),
                        DamengConstant.createString(Randomly.fromOptions(TO_CHAR_DATE_FORMATS)));
            }
            return function("TO_CHAR", generateDateOrTimestamp(depth + 1));
        }
    }

    // DATE and TIMESTAMP: "+ n" / "- n" add days and keep the type; ADD_DAYS, ADD_MONTHS and LAST_DAY return a DATE
    private DamengExpression generateDateExpression(DamengDataType t, int depth) {
        DamengCompositeDataType type = type(t);
        switch (Randomly.fromOptions(DatetimeExpression.values())) {
        case ADD_DAYS_OPERATOR:
            return new DamengBinaryOperation(generateExpression(type, depth + 1),
                    generateExpression(type(DamengDataType.INT), depth + 1),
                    Randomly.fromOptions(DamengBinaryArithmeticOperator.ADD, DamengBinaryArithmeticOperator.SUB));
        case FUNCTION:
            if (t == DamengDataType.TIMESTAMP) {
                if (Randomly.getBoolean()) {
                    // DATEADD returns a TIMESTAMP, also for a DATE
                    return function("DATEADD", new DamengKeyword(Randomly.fromOptions(DATEADD_UNITS)),
                            generateExpression(type(DamengDataType.INT), depth + 1),
                            generateDateOrTimestamp(depth + 1));
                }
                return generateTruncOrRoundDatetime(type, depth);
            }
            switch (Randomly.fromOptions("ADD_DAYS", "ADD_MONTHS", "LAST_DAY", "NEXT_DAY", "TRUNC_ROUND")) {
            case "ADD_DAYS":
                return function("ADD_DAYS", generateDateOrTimestamp(depth + 1),
                        generateExpression(type(DamengDataType.INT), depth + 1));
            case "ADD_MONTHS":
                return function("ADD_MONTHS", generateDateOrTimestamp(depth + 1),
                        generateExpression(type(DamengDataType.INT), depth + 1));
            case "NEXT_DAY":
                return function("NEXT_DAY", generateDateOrTimestamp(depth + 1),
                        DamengConstant.createString(Randomly.fromOptions(DAY_NAMES)));
            case "TRUNC_ROUND":
                return generateTruncOrRoundDatetime(type, depth);
            default:
                return function("LAST_DAY", generateDateOrTimestamp(depth + 1));
            }
        case CASE:
            return generateCase(type, depth);
        case GENERIC_FUNCTION:
            return generateGenericFunction(type, depth);
        default:
            throw new AssertionError();
        }
    }

    // TRUNC(d[, format]) and ROUND(d[, format]) keep the type of d: a DATE stays a DATE, a TIMESTAMP a TIMESTAMP
    private DamengExpression generateTruncOrRoundDatetime(DamengCompositeDataType type, int depth) {
        String name = Randomly.fromOptions("TRUNC", "ROUND");
        if (Randomly.getBooleanWithRatherLowProbability()) {
            return function(name, generateExpression(type, depth + 1));
        }
        return function(name, generateExpression(type, depth + 1),
                DamengConstant.createString(Randomly.fromOptions(DATE_FORMATS)));
    }

    private DamengExpression generateCase(DamengCompositeDataType type, int depth) {
        int n = Randomly.smallNumber() + 1;
        List<DamengExpression> conditions = generateExpressions(type(DamengDataType.PREDICATE), n, depth + 1);
        List<DamengExpression> results = generateExpressions(type, n, depth + 1);
        DamengExpression elseExpr = Randomly.getBoolean() ? generateExpression(type, depth + 1) : null;
        return new DamengCaseOperation(conditions, results, elseExpr);
    }

    private static DamengExpression function(String name, DamengExpression... args) {
        List<DamengExpression> list = new ArrayList<>();
        for (DamengExpression a : args) {
            list.add(a);
        }
        return new DamengFunction(list, name);
    }

    @Override
    public DamengExpression generateLeafNode(DamengCompositeDataType type) {
        if (type.getType() == DamengDataType.PREDICATE) {
            if (canGenerateColumnOfType(type(DamengDataType.BOOLEAN))
                    && Randomly.getBooleanWithRatherLowProbability()) {
                return generateColumn(type(DamengDataType.BOOLEAN));
            }
            DamengCompositeDataType operandType = getRandomType();
            return new DamengBinaryOperation(super.generateLeafNode(operandType), super.generateLeafNode(operandType),
                    DamengBinaryComparisonOperator.getRandom());
        }
        return super.generateLeafNode(type);
    }

    @Override
    public DamengExpression generateConstant(DamengCompositeDataType type) {
        if (type.getType() == DamengDataType.PREDICATE) {
            return generateLeafNode(type);
        }
        if (Randomly.getBooleanWithSmallProbability()) {
            switch (type.getType()) {
            case BOOLEAN:
            case DATE:
            case TIME:
            case TIMESTAMP:
                return DamengConstant.createTypedNull(type.getType().name());
            case VARCHAR:
                // a bare NULL is a number in "MIN(NULL)", which cannot be compared with a string ("Invalid number");
                // with bug23, CAST(NULL AS VARCHAR(10)) is one too, in an aggregate in some places
                if (DamengBugs.bug23) {
                    return function("NULLIF", DamengConstant.createString("a"), DamengConstant.createString("a"));
                }
                return DamengConstant.createTypedNull("VARCHAR(10)");
            default:
                return DamengConstant.createNull();
            }
        }
        Randomly r = globalState.getRandomly();
        switch (type.getType()) {
        case INT:
            return DamengConstant.createInt(r.getInteger());
        case DECIMAL:
            return DamengConstant.createDecimal(BigDecimal.valueOf(r.getInteger(), r.getInteger(0, 6)));
        case DOUBLE:
            double d = r.getDouble();
            if (Double.isNaN(d) || Double.isInfinite(d)) {
                d = 0.0;
            }
            return DamengConstant.createDouble(d);
        case VARCHAR:
            String str = r.getString();
            if (DamengBugs.bug7) {
                str = str.replaceAll(" +$", "");
            }
            if (DamengBugs.bug10 && str.isEmpty()) {
                str = "a";
            }
            return DamengConstant.createString(str);
        case BOOLEAN:
            return DamengConstant.createBoolean(Randomly.getBoolean());
        case DATE:
            return DamengConstant.createDate(randomDate());
        case TIME:
            return DamengConstant.createTime(randomTime());
        case TIMESTAMP:
            return DamengConstant.createTimestamp(randomDate(), randomTime());
        default:
            throw new AssertionError(type.getType());
        }
    }

    /**
     * A date that is valid in DM's calendar. Mostly recent years, sometimes any year from 1 to 9999, and sometimes an
     * edge. DM uses the Julian calendar before 1582-10-15 (like Oracle) and silently moves the ten dropped days
     * 1582-10-05..14 to 1582-10-15, so these are avoided; every other proleptic Gregorian date is also a valid Julian
     * one. Year 0 is invalid, and arithmetic around year 1 can produce it (robotslacker/sqlancer#1).
     *
     * @return a random valid date
     */
    private static LocalDate randomDate() {
        int year;
        if (Randomly.getBooleanWithRatherLowProbability()) {
            year = Randomly.fromOptions(1, 1582, 1583, 1900, 1970, 2000, 2038, 9999);
        } else if (Randomly.getBooleanWithRatherLowProbability()) {
            year = (int) Randomly.getNotCachedInteger(1, 10000);
        } else {
            year = (int) Randomly.getNotCachedInteger(1900, 2101);
        }
        int month = (int) Randomly.getNotCachedInteger(1, 13);
        int maxDay = YearMonth.of(year, month).lengthOfMonth();
        int day = Randomly.getBooleanWithRatherLowProbability() ? maxDay
                : (int) Randomly.getNotCachedInteger(1, maxDay + 1);
        if (year == 1582 && month == 10 && day >= 5 && day <= 14) {
            day = 15;
        }
        return LocalDate.of(year, month, day);
    }

    private static LocalTime randomTime() {
        if (Randomly.getBooleanWithRatherLowProbability()) {
            return Randomly.fromOptions(LocalTime.MIDNIGHT, LocalTime.NOON, LocalTime.of(23, 59, 59, 999_999_000));
        }
        int micros = Randomly.getBoolean() ? 0 : (int) Randomly.getNotCachedInteger(0, 1_000_000);
        return LocalTime.of((int) Randomly.getNotCachedInteger(0, 24), (int) Randomly.getNotCachedInteger(0, 60),
                (int) Randomly.getNotCachedInteger(0, 60), micros * 1000);
    }

    @Override
    protected DamengExpression generateColumn(DamengCompositeDataType type) {
        List<DamengColumn> matching = columns.stream().filter(c -> c.getType().getType() == type.getType())
                .collect(Collectors.toList());
        if (aggregateColumns != null && (matching.isEmpty() || Randomly.getBoolean())) {
            return generateAggregate(type, true);
        }
        return new DamengColumnReference(Randomly.fromList(matching));
    }

    @Override
    protected DamengCompositeDataType getRandomType() {
        return type(DamengDataType.getRandomStorable());
    }

    @Override
    protected boolean canGenerateColumnOfType(DamengCompositeDataType type) {
        // in aggregate mode an aggregate stands in for a column, and an aggregate of any type can be made (over a
        // constant if need be)
        return aggregateColumns != null || columns.stream().anyMatch(c -> c.getType().getType() == type.getType());
    }

    // --- TLP and NoREC ---

    @Override
    public DamengExpression generatePredicate() {
        return generateExpression(type(DamengDataType.PREDICATE));
    }

    @Override
    public DamengExpression negatePredicate(DamengExpression predicate) {
        return new DamengUnaryPrefixOperation(predicate, DamengUnaryPrefixOperator.NOT);
    }

    @Override
    public DamengExpression isNull(DamengExpression expr) {
        // DM, like Oracle, rejects IS NULL on a predicate ("(a = b) IS NULL" is a syntax error), so the predicate is
        // mapped to a value first: the CASE yields NULL exactly when the predicate is unknown
        DamengExpression asValue = new DamengCaseOperation(
                List.of(expr, new DamengUnaryPrefixOperation(expr, DamengUnaryPrefixOperator.NOT)),
                List.of(DamengConstant.createInt(1), DamengConstant.createInt(0)), null);
        return new DamengUnaryPostfixOperation(asValue, DamengUnaryPostfixOperator.IS_NULL);
    }

    /**
     * Sets the tables of the next query, to which it adds, now and then, one or two common table expressions (see
     * generateSelect).
     */
    @Override
    public DamengExpressionGenerator setTablesAndColumns(AbstractTables<DamengTable, DamengColumn> tables) {
        this.columns = new ArrayList<>(tables.getColumns());
        this.tables = new ArrayList<>(tables.getTables());
        commonTableExpressions = new ArrayList<>();
        if (Randomly.getNotCachedInteger(0, 4) == 0) {
            // the common table expressions join at most two of the tables, so that the cross join stays small
            while (this.tables.size() > 2 || this.tables.size() > 1 && Randomly.getBoolean()) {
                this.tables.remove((int) Randomly.getNotCachedInteger(0, this.tables.size()));
            }
            this.columns = this.tables.stream().flatMap(t -> t.getColumns().stream())
                    .collect(Collectors.toCollection(ArrayList::new));
            int nr = Randomly.getBooleanWithRatherLowProbability() ? 2 : 1;
            for (int i = 0; i < nr; i++) {
                DamengCommonTableExpression cte = generateCommonTableExpression(i);
                commonTableExpressions.add(cte);
                this.tables.add(cte.getTable());
                this.columns.addAll(cte.getTable().getColumns());
            }
        }
        return this;
    }

    public List<DamengColumn> getColumns() {
        return columns;
    }

    /**
     * Makes this generator generate no subqueries.
     *
     * @return this generator
     */
    public DamengExpressionGenerator withoutSubqueries() {
        subqueryDepth = MAX_SUBQUERY_DEPTH;
        return this;
    }

    // --- common table expressions and window functions ---

    /**
     * Q{index} AS (SELECT ... FROM some tables and views [WHERE ...]): its columns are columns of those tables,
     * expressions over them, and window functions. A common table expression is a view for the workarounds that apply
     * to views.
     *
     * @param index
     *            the number in its name
     *
     * @return the common table expression
     */
    private DamengCommonTableExpression generateCommonTableExpression(int index) {
        // one table or view, now and then two: the query that uses it joins it with other tables, and the result of a
        // cross join of many tables does not fit in memory
        List<DamengTable> from = new ArrayList<>(
                List.of(Randomly.fromList(globalState.getSchema().getDatabaseTables())));
        if (Randomly.getBooleanWithRatherLowProbability()) {
            DamengTable second = Randomly.fromList(globalState.getSchema().getDatabaseTables());
            if (!from.contains(second)) {
                from.add(second);
            }
        }
        List<DamengColumn> fromColumns = from.stream().flatMap(t -> t.getColumns().stream())
                .collect(Collectors.toList());
        DamengExpressionGenerator body = new DamengExpressionGenerator(globalState).setColumns(fromColumns);
        List<DamengColumn> cteColumns = new ArrayList<>();
        List<DamengExpression> fetch = new ArrayList<>();
        int nrColumns = Randomly.smallNumber() + 1;
        for (int i = 0; i < nrColumns; i++) {
            DamengExpression expr;
            DamengCompositeDataType type;
            switch (Randomly.fromOptions(0, 1, 2)) {
            case 0:
                DamengColumn c = Randomly.fromList(fromColumns);
                expr = new DamengColumnReference(c);
                type = c.getType();
                break;
            case 1:
                DamengWindowFunction w = body.generateWindowFunction();
                expr = w;
                type = w.getType();
                break;
            default:
                type = DamengCompositeDataType.getRandomStorable();
                expr = body.generateExpression(type);
                // robotslacker/sqlancer#6: a column-free NULL column compares wrongly with itself
                for (int j = 0; DamengBugs.bug6 && j < 10 && !referencesColumn(expr); j++) {
                    expr = body.generateExpression(type);
                }
                break;
            }
            fetch.add(new DamengKeyword(DamengToStringVisitor.asString(expr) + " AS C" + i));
            cteColumns.add(new DamengColumn("C" + i, null, type));
        }
        // the table keeps an unmodifiable copy of the columns
        DamengTable table = new DamengTable("Q" + index, cteColumns, new ArrayList<>(), true);
        for (DamengColumn c : cteColumns) {
            c.setTable(table);
        }
        DamengSelect select = new DamengSelect();
        select.setFetchColumns(fetch);
        select.setFromList(from.stream().map(DamengTableReference::new).collect(Collectors.toList()));
        if (Randomly.getBoolean()) {
            select.setWhereClause(body.generatePredicate());
        }
        return new DamengCommonTableExpression(table, select);
    }

    private enum WindowFunction {
        COUNT_STAR, COUNT, SUM, AVG, MIN, MAX, RANK, DENSE_RANK, CUME_DIST, PERCENT_RANK
    }

    /**
     * A window function over the columns (see setColumns) whose results do not depend on the order in which DM reads
     * the rows, so that the TLP and NoREC oracles can compare queries over it: aggregates over the whole partition or
     * over a RANGE frame, which takes in all the peers of a row, and the ranking functions that give peers the same
     * value (RANK, DENSE_RANK, CUME_DIST, PERCENT_RANK). There is no ROW_NUMBER, LAG, LEAD, FIRST_VALUE or NTILE, and
     * no ROWS frame ending at the current row; SUM and AVG are over integers only (a DOUBLE sum depends on the order of
     * the additions), MIN and MAX not over strings ('a' and 'a ' are equal, but print differently).
     *
     * @return the window function, with the type of its result
     */
    public DamengWindowFunction generateWindowFunction() {
        DamengExpressionGenerator argGen = new DamengExpressionGenerator(globalState).setColumns(columns);
        argGen.subqueryDepth = MAX_SUBQUERY_DEPTH;
        int argDepth = globalState.getOptions().getMaxExpressionDepth() - 1;
        WindowFunction f = Randomly.fromOptions(WindowFunction.values());
        // null stands for the * of COUNT(*)
        List<DamengExpression> args = f == WindowFunction.COUNT_STAR ? null : List.of();
        DamengCompositeDataType type;
        switch (f) {
        case COUNT_STAR:
        case RANK:
        case DENSE_RANK:
            type = type(DamengDataType.INT);
            break;
        case COUNT:
            args = List.of(argGen.generateExpression(getRandomType(), argDepth));
            type = type(DamengDataType.INT);
            break;
        case SUM:
            args = List.of(argGen.generateExpression(type(DamengDataType.INT), argDepth));
            type = type(DamengDataType.INT);
            break;
        case AVG:
            args = List.of(argGen.generateExpression(type(DamengDataType.INT), argDepth));
            type = type(DamengDataType.DECIMAL);
            break;
        case MIN:
        case MAX:
            DamengDataType argType = Randomly.fromOptions(DamengDataType.INT, DamengDataType.DECIMAL,
                    DamengDataType.DOUBLE, DamengDataType.BOOLEAN, DamengDataType.DATE, DamengDataType.TIME,
                    DamengDataType.TIMESTAMP);
            args = List.of(argGen.generateExpression(type(argType), argDepth));
            type = type(argType);
            break;
        case CUME_DIST:
        case PERCENT_RANK:
            type = type(DamengDataType.DOUBLE);
            break;
        default:
            throw new AssertionError(f);
        }
        boolean ranking = f == WindowFunction.RANK || f == WindowFunction.DENSE_RANK || f == WindowFunction.CUME_DIST
                || f == WindowFunction.PERCENT_RANK;
        List<DamengExpression> partitionBy = new ArrayList<>();
        int nrPartitionBy = Randomly.smallNumber();
        for (int i = 0; i < nrPartitionBy; i++) {
            partitionBy.add(new DamengColumnReference(Randomly.fromList(columns)));
        }
        List<DamengExpression> orderBy = new ArrayList<>();
        String frame = null;
        if (ranking || Randomly.getBoolean()) {
            int nrOrderBy = Randomly.smallNumber() + 1;
            for (int i = 0; i < nrOrderBy; i++) {
                String item = DamengToStringVisitor.asString(new DamengColumnReference(Randomly.fromList(columns)));
                item += Randomly.fromOptions("", " ASC", " DESC");
                item += Randomly.fromOptions("", " NULLS FIRST", " NULLS LAST");
                orderBy.add(new DamengKeyword(item));
            }
            if (!ranking && Randomly.getBoolean()) {
                frame = Randomly.fromOptions("RANGE BETWEEN UNBOUNDED PRECEDING AND CURRENT ROW",
                        "RANGE BETWEEN CURRENT ROW AND UNBOUNDED FOLLOWING",
                        "RANGE BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING",
                        "ROWS BETWEEN UNBOUNDED PRECEDING AND UNBOUNDED FOLLOWING");
                // an explicit RANGE frame over ORDER BY keys of different types fails with "[-2004] Unsupported SQL
                // type"
                if (frame.startsWith("RANGE")) {
                    orderBy = new ArrayList<>(orderBy.subList(0, 1));
                }
            }
        }
        String name = f == WindowFunction.COUNT_STAR ? "COUNT" : f.name();
        return new DamengWindowFunction(name, args, partitionBy, orderBy, frame, type);
    }

    @Override
    public DamengExpression generateBooleanExpression() {
        return generatePredicate();
    }

    @Override
    public DamengSelect generateSelect() {
        DamengSelect select = new DamengSelect();
        select.setWithClause(commonTableExpressions);
        return select;
    }

    @Override
    public List<DamengJoin> getRandomJoinClauses() {
        List<DamengJoin> joins = new ArrayList<>();
        noSubqueriesForOuterJoin = false;
        while (tables.size() >= 2 && Randomly.getBooleanWithRatherLowProbability()) {
            DamengTable left = tables.remove(0);
            DamengTable right = tables.remove(0);
            List<DamengColumn> joinColumns = new ArrayList<>(left.getColumns());
            joinColumns.addAll(right.getColumns());
            DamengExpressionGenerator joinGen = new DamengExpressionGenerator(globalState).setColumns(joinColumns);
            if (DamengBugs.bug4) {
                joinGen.subqueryDepth = MAX_SUBQUERY_DEPTH;
            }
            DamengJoin.JoinType joinType = DamengJoin.JoinType.getRandom();
            if (DamengBugs.bug2 && joinType == DamengJoin.JoinType.FULL) {
                joinType = Randomly.fromOptions(DamengJoin.JoinType.LEFT, DamengJoin.JoinType.RIGHT);
            }
            if (DamengBugs.bug16 && joinType != DamengJoin.JoinType.CROSS && joinType != DamengJoin.JoinType.INNER
                    && (left.isView() || right.isView())) {
                joinType = DamengJoin.JoinType.INNER;
            }
            if (DamengBugs.bug11 && joinType != DamengJoin.JoinType.CROSS && joinType != DamengJoin.JoinType.INNER) {
                noSubqueriesForOuterJoin = true;
            }
            DamengExpression on = joinType == DamengJoin.JoinType.CROSS ? null : joinGen.generatePredicate();
            joins.add(new DamengJoin(new DamengTableReference(left), new DamengTableReference(right), joinType, on));
        }
        return joins;
    }

    @Override
    public List<DamengExpression> getTableRefs() {
        return tables.stream().map(DamengTableReference::new).collect(Collectors.toList());
    }

    @Override
    public List<DamengExpression> generateFetchColumns(boolean shouldCreateDummy) {
        if (shouldCreateDummy) {
            return List.of(new DamengColumnReference(new DamengColumn("*", null, null)));
        }
        return Randomly.nonEmptySubset(columns.stream().map(DamengColumnReference::new).collect(Collectors.toList()));
    }

    @Override
    public List<DamengExpression> generateOrderBys() {
        List<DamengColumn> candidates = new ArrayList<>(columns);
        List<DamengExpression> orderBys = new ArrayList<>();
        for (int i = 0; i < Randomly.smallNumber() + 1 && !candidates.isEmpty(); i++) {
            DamengColumn c = Randomly.fromList(candidates);
            candidates.remove(c);
            orderBys.add(new DamengColumnReference(c));
        }
        return orderBys;
    }

    @Override
    public String generateOptimizedQueryString(DamengSelect select, DamengExpression whereCondition,
            boolean shouldUseAggregate) {
        if (shouldUseAggregate) {
            select.setFetchColumns(List.of(new DamengColumnReference(new DamengColumn("COUNT(*)", null, null))));
        } else {
            select.setFetchColumns(columns.stream().map(DamengColumnReference::new).collect(Collectors.toList()));
        }
        select.setWhereClause(whereCondition);
        return select.asString();
    }

    @Override
    public String generateUnoptimizedQueryString(DamengSelect select, DamengExpression whereCondition) {
        // The predicate is evaluated per row in the projection; NULL (unknown) falls into ELSE, as it is filtered out
        // by the WHERE clause of the optimized query.
        String flag = "CASE WHEN " + DamengToStringVisitor.asString(whereCondition) + " THEN 1 ELSE 0 END AS REF0";
        select.setFetchColumns(List.of(new DamengColumnReference(new DamengColumn(flag, null, null))));
        select.setWhereClause(null);
        return "SELECT SUM(REF0) FROM (" + select.asString() + ") RES";
    }

}
