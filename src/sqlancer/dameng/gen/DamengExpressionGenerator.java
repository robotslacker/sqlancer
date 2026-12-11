package sqlancer.dameng.gen;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.List;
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
import sqlancer.dameng.ast.DamengConstant;
import sqlancer.dameng.ast.DamengExpression;
import sqlancer.dameng.ast.DamengExtract;
import sqlancer.dameng.ast.DamengFunction;
import sqlancer.dameng.ast.DamengInOperation;
import sqlancer.dameng.ast.DamengJoin;
import sqlancer.dameng.ast.DamengKeyword;
import sqlancer.dameng.ast.DamengSelect;
import sqlancer.dameng.ast.DamengTableReference;
import sqlancer.dameng.ast.DamengUnaryPostfixOperation;
import sqlancer.dameng.ast.DamengUnaryPostfixOperation.DamengUnaryPostfixOperator;
import sqlancer.dameng.ast.DamengUnaryPrefixOperation;
import sqlancer.dameng.ast.DamengUnaryPrefixOperation.DamengUnaryPrefixOperator;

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

    private final DamengGlobalState globalState;
    private List<DamengTable> tables;

    private enum PredicateExpression {
        LOGICAL, NOT, COMPARISON, IS_NULL, BETWEEN, IN, LIKE, BOOLEAN_VALUE
    }

    private enum NumericExpression {
        ARITHMETIC, UNARY, FUNCTION, CASE, FROM_DATETIME
    }

    private enum StringExpression {
        CONCAT, FUNCTION, CASE
    }

    private enum DatetimeExpression {
        ADD_DAYS_OPERATOR, FUNCTION, CASE
    }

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
        switch (type.getType()) {
        case PREDICATE:
            return generatePredicate(depth);
        case BOOLEAN:
            // TODO(dameng): other functions returning BOOLEAN
            return generateCase(type, depth);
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
            return generateCase(type, depth);
        default:
            throw new AssertionError(type.getType());
        }
    }

    private DamengExpression generatePredicate(int depth) {
        DamengCompositeDataType operandType = getRandomType();
        DamengCompositeDataType predicate = type(DamengDataType.PREDICATE);
        switch (Randomly.fromOptions(PredicateExpression.values())) {
        case LOGICAL:
            return new DamengBinaryOperation(generateExpression(predicate, depth + 1),
                    generateExpression(predicate, depth + 1), DamengBinaryLogicalOperator.getRandom());
        case NOT:
            return new DamengUnaryPrefixOperation(generateExpression(predicate, depth + 1),
                    DamengUnaryPrefixOperator.NOT);
        case COMPARISON:
            return new DamengBinaryOperation(generateExpression(operandType, depth + 1),
                    generateExpression(operandType, depth + 1), DamengBinaryComparisonOperator.getRandom());
        case IS_NULL:
            return new DamengUnaryPostfixOperation(generateExpression(operandType, depth + 1),
                    DamengUnaryPostfixOperator.getRandom());
        case BETWEEN:
            return new DamengBetweenOperation(generateExpression(operandType, depth + 1),
                    generateExpression(operandType, depth + 1), generateExpression(operandType, depth + 1),
                    Randomly.getBoolean());
        case IN:
            return new DamengInOperation(generateExpression(operandType, depth + 1),
                    generateExpressions(operandType, Randomly.smallNumber() + 1, depth + 1), Randomly.getBoolean());
        case LIKE:
            return new DamengBinaryOperation(generateExpression(type(DamengDataType.VARCHAR), depth + 1),
                    generateExpression(type(DamengDataType.VARCHAR), depth + 1), DamengLikeOperator.getRandom());
        case BOOLEAN_VALUE:
            return booleanValueAsPredicate(generateExpression(type(DamengDataType.BOOLEAN), depth + 1));
        default:
            throw new AssertionError();
        }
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
            if (t == DamengDataType.INT) {
                if (Randomly.getBoolean()) {
                    return function("ABS", generateExpression(type, depth + 1));
                }
                return function("MOD", generateExpression(type, depth + 1), generateExpression(type, depth + 1));
            }
            String name = Randomly.fromOptions("ABS", "CEIL", "FLOOR", "ROUND", "TRUNC", "SIGN");
            return function(name, generateExpression(type, depth + 1));
        case CASE:
            return generateCase(type, depth);
        case FROM_DATETIME:
            return generateNumberFromDatetime(t, depth);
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
        String unit = Randomly.fromOptions("YEAR", "MONTH", "DAY", "HOUR", "MINUTE");
        return function("DATEDIFF", new DamengKeyword(unit), generateDateOrTimestamp(depth + 1),
                generateDateOrTimestamp(depth + 1));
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
            String name = Randomly.fromOptions("UPPER", "LOWER", "TRIM", "LTRIM", "RTRIM");
            return function(name, generateExpression(type, depth + 1));
        case CASE:
            return generateCase(type, depth);
        default:
            throw new AssertionError();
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
                return generateCase(type, depth);
            }
            switch (Randomly.fromOptions("ADD_DAYS", "ADD_MONTHS", "LAST_DAY")) {
            case "ADD_DAYS":
                return function("ADD_DAYS", generateDateOrTimestamp(depth + 1),
                        generateExpression(type(DamengDataType.INT), depth + 1));
            case "ADD_MONTHS":
                return function("ADD_MONTHS", generateDateOrTimestamp(depth + 1),
                        generateExpression(type(DamengDataType.INT), depth + 1));
            default:
                return function("LAST_DAY", generateDateOrTimestamp(depth + 1));
            }
        case CASE:
            return generateCase(type, depth);
        default:
            throw new AssertionError();
        }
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
            return DamengConstant.createString(r.getString());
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
        return new DamengColumnReference(Randomly.fromList(matching));
    }

    @Override
    protected DamengCompositeDataType getRandomType() {
        return type(DamengDataType.getRandomStorable());
    }

    @Override
    protected boolean canGenerateColumnOfType(DamengCompositeDataType type) {
        return columns.stream().anyMatch(c -> c.getType().getType() == type.getType());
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

    @Override
    public DamengExpressionGenerator setTablesAndColumns(AbstractTables<DamengTable, DamengColumn> tables) {
        this.columns = tables.getColumns();
        this.tables = new ArrayList<>(tables.getTables());
        return this;
    }

    @Override
    public DamengExpression generateBooleanExpression() {
        return generatePredicate();
    }

    @Override
    public DamengSelect generateSelect() {
        return new DamengSelect();
    }

    @Override
    public List<DamengJoin> getRandomJoinClauses() {
        List<DamengJoin> joins = new ArrayList<>();
        while (tables.size() >= 2 && Randomly.getBooleanWithRatherLowProbability()) {
            DamengTable left = tables.remove(0);
            DamengTable right = tables.remove(0);
            List<DamengColumn> joinColumns = new ArrayList<>(left.getColumns());
            joinColumns.addAll(right.getColumns());
            DamengExpressionGenerator joinGen = new DamengExpressionGenerator(globalState).setColumns(joinColumns);
            DamengJoin.JoinType joinType = DamengJoin.JoinType.getRandom();
            if (DamengBugs.bug2 && joinType == DamengJoin.JoinType.FULL) {
                joinType = Randomly.fromOptions(DamengJoin.JoinType.LEFT, DamengJoin.JoinType.RIGHT);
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
