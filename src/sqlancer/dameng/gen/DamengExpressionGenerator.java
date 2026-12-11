package sqlancer.dameng.gen;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import sqlancer.Randomly;
import sqlancer.common.gen.NoRECGenerator;
import sqlancer.common.gen.TLPWhereGenerator;
import sqlancer.common.gen.TypedExpressionGenerator;
import sqlancer.common.schema.AbstractTables;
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
import sqlancer.dameng.ast.DamengFunction;
import sqlancer.dameng.ast.DamengInOperation;
import sqlancer.dameng.ast.DamengJoin;
import sqlancer.dameng.ast.DamengSelect;
import sqlancer.dameng.ast.DamengTableReference;
import sqlancer.dameng.ast.DamengUnaryPostfixOperation;
import sqlancer.dameng.ast.DamengUnaryPostfixOperation.DamengUnaryPostfixOperator;
import sqlancer.dameng.ast.DamengUnaryPrefixOperation;
import sqlancer.dameng.ast.DamengUnaryPrefixOperation.DamengUnaryPrefixOperator;

/**
 * A typed expression generator. Every operand has the type its operator expects, so that a query should never fail on
 * an implicit conversion; BOOLEAN is only produced by predicates, since DM's SQL (like Oracle's) has no boolean columns
 * or literals.
 */
public final class DamengExpressionGenerator
        extends TypedExpressionGenerator<DamengExpression, DamengColumn, DamengCompositeDataType>
        implements NoRECGenerator<DamengSelect, DamengJoin, DamengExpression, DamengTable, DamengColumn>,
        TLPWhereGenerator<DamengSelect, DamengJoin, DamengExpression, DamengTable, DamengColumn> {

    private final DamengGlobalState globalState;
    private List<DamengTable> tables;

    private enum BooleanExpression {
        LOGICAL, NOT, COMPARISON, IS_NULL, BETWEEN, IN, LIKE
    }

    private enum NumericExpression {
        ARITHMETIC, UNARY, FUNCTION, CASE
    }

    private enum StringExpression {
        CONCAT, FUNCTION, CASE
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
        case BOOLEAN:
            return generateBooleanExpression(depth);
        case INT:
        case DECIMAL:
        case DOUBLE:
            return generateNumericExpression(type.getType(), depth);
        case VARCHAR:
            return generateStringExpression(depth);
        default:
            throw new AssertionError(type.getType());
        }
    }

    private DamengExpression generateBooleanExpression(int depth) {
        DamengCompositeDataType operandType = getRandomType();
        switch (Randomly.fromOptions(BooleanExpression.values())) {
        case LOGICAL:
            return new DamengBinaryOperation(generateExpression(type(DamengDataType.BOOLEAN), depth + 1),
                    generateExpression(type(DamengDataType.BOOLEAN), depth + 1),
                    DamengBinaryLogicalOperator.getRandom());
        case NOT:
            return new DamengUnaryPrefixOperation(generateExpression(type(DamengDataType.BOOLEAN), depth + 1),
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
        default:
            throw new AssertionError();
        }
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
        default:
            throw new AssertionError();
        }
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

    private DamengExpression generateCase(DamengCompositeDataType type, int depth) {
        int n = Randomly.smallNumber() + 1;
        List<DamengExpression> conditions = generateExpressions(type(DamengDataType.BOOLEAN), n, depth + 1);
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
        if (type.getType() == DamengDataType.BOOLEAN) {
            DamengCompositeDataType operandType = getRandomType();
            return new DamengBinaryOperation(super.generateLeafNode(operandType), super.generateLeafNode(operandType),
                    DamengBinaryComparisonOperator.getRandom());
        }
        return super.generateLeafNode(type);
    }

    @Override
    public DamengExpression generateConstant(DamengCompositeDataType type) {
        if (Randomly.getBooleanWithSmallProbability()) {
            return DamengConstant.createNull();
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
            return generateLeafNode(type);
        default:
            throw new AssertionError(type.getType());
        }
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
        return generateExpression(type(DamengDataType.BOOLEAN));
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
