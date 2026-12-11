package sqlancer.dameng;

import java.sql.SQLException;

import sqlancer.OracleFactory;
import sqlancer.common.oracle.NoRECOracle;
import sqlancer.common.oracle.TLPWhereOracle;
import sqlancer.common.oracle.TestOracle;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.gen.DamengExpressionGenerator;

public enum DamengOracleFactory implements OracleFactory<DamengGlobalState> {

    TLP_WHERE {
        @Override
        public TestOracle<DamengGlobalState> create(DamengGlobalState globalState) throws SQLException {
            DamengExpressionGenerator gen = new DamengExpressionGenerator(globalState);
            ExpectedErrors errors = ExpectedErrors.newErrors().with(DamengErrors.getExpressionErrors())
                    .withRegex(DamengErrors.getExpressionErrorPatterns()).build();
            return new TLPWhereOracle<>(globalState, gen, errors);
        }
    },
    NOREC {
        @Override
        public TestOracle<DamengGlobalState> create(DamengGlobalState globalState) throws SQLException {
            DamengExpressionGenerator gen = new DamengExpressionGenerator(globalState);
            ExpectedErrors errors = ExpectedErrors.newErrors().with(DamengErrors.getExpressionErrors())
                    .withRegex(DamengErrors.getExpressionErrorPatterns()).build();
            return new NoRECOracle<>(globalState, gen, errors);
        }
    };

}
