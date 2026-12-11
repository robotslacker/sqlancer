package sqlancer.dameng.ast;

import java.util.List;

import sqlancer.dameng.DamengSchema.DamengCompositeDataType;

/**
 * A window function call: NAME(args) OVER (PARTITION BY ... ORDER BY ... frame). The ORDER BY items are expressions
 * with their direction and NULLS order already appended (see DamengExpressionGenerator.generateWindowFunction).
 */
public class DamengWindowFunction implements DamengExpression {

    private final String name;
    private final List<DamengExpression> args;
    private final List<DamengExpression> partitionBy;
    private final List<DamengExpression> orderBy;
    private final String frame;
    private final DamengCompositeDataType type;

    public DamengWindowFunction(String name, List<DamengExpression> args, List<DamengExpression> partitionBy,
            List<DamengExpression> orderBy, String frame, DamengCompositeDataType type) {
        this.name = name;
        this.args = args;
        this.partitionBy = partitionBy;
        this.orderBy = orderBy;
        this.frame = frame;
        this.type = type;
    }

    public String getName() {
        return name;
    }

    // null for COUNT(*)
    public List<DamengExpression> getArgs() {
        return args;
    }

    public List<DamengExpression> getPartitionBy() {
        return partitionBy;
    }

    public List<DamengExpression> getOrderBy() {
        return orderBy;
    }

    // null for the default frame
    public String getFrame() {
        return frame;
    }

    public DamengCompositeDataType getType() {
        return type;
    }

}
