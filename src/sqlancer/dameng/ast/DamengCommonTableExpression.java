package sqlancer.dameng.ast;

import sqlancer.dameng.DamengSchema.DamengTable;

/**
 * One entry "Q0 AS (SELECT ...)" of a WITH clause, and the table it defines for the query that follows (its columns are
 * named C0, C1, ... like those of a view).
 */
public class DamengCommonTableExpression {

    private final DamengTable table;
    private final DamengSelect body;

    public DamengCommonTableExpression(DamengTable table, DamengSelect body) {
        this.table = table;
        this.body = body;
    }

    public DamengTable getTable() {
        return table;
    }

    public DamengSelect getBody() {
        return body;
    }

}
