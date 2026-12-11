package sqlancer.dameng.ast;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

import sqlancer.common.ast.SelectBase;
import sqlancer.common.ast.newast.Select;
import sqlancer.dameng.DamengSchema.DamengColumn;
import sqlancer.dameng.DamengSchema.DamengTable;
import sqlancer.dameng.DamengToStringVisitor;

public class DamengSelect extends SelectBase<DamengExpression>
        implements DamengExpression, Select<DamengJoin, DamengExpression, DamengTable, DamengColumn> {

    private boolean isDistinct;
    private List<DamengCommonTableExpression> withClause = new ArrayList<>();

    public void setDistinct(boolean isDistinct) {
        this.isDistinct = isDistinct;
    }

    public boolean isDistinct() {
        return isDistinct;
    }

    public List<DamengCommonTableExpression> getWithClause() {
        return withClause;
    }

    public void setWithClause(List<DamengCommonTableExpression> withClause) {
        this.withClause = withClause;
    }

    @Override
    public void setJoinClauses(List<DamengJoin> joinStatements) {
        setJoinList(joinStatements.stream().map(j -> (DamengExpression) j).collect(Collectors.toList()));
    }

    @Override
    public List<DamengJoin> getJoinClauses() {
        return getJoinList().stream().map(j -> (DamengJoin) j).collect(Collectors.toList());
    }

    @Override
    public String asString() {
        return DamengToStringVisitor.asString(this);
    }

}
