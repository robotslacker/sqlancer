package sqlancer.dameng;

import java.sql.SQLException;

import sqlancer.OracleFactory;
import sqlancer.common.oracle.NoRECOracle;
import sqlancer.common.oracle.TLPWhereOracle;
import sqlancer.common.oracle.TestOracle;
import sqlancer.common.query.ExpectedErrors;
import sqlancer.dameng.DamengProvider.DamengGlobalState;
import sqlancer.dameng.gen.DamengExpressionGenerator;
import sqlancer.dameng.oracle.DamengDMLOracle;
import sqlancer.dameng.oracle.DamengSequenceOracle;
import sqlancer.dameng.oracle.DamengTLPAggregateOracle;
import sqlancer.dameng.oracle.DamengTLPDistinctOracle;
import sqlancer.dameng.oracle.DamengTLPGroupByOracle;
import sqlancer.dameng.oracle.DamengTLPHavingOracle;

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
    },
    TLP_GROUP_BY {
        @Override
        public TestOracle<DamengGlobalState> create(DamengGlobalState globalState) throws SQLException {
            return new DamengTLPGroupByOracle(globalState);
        }
    },
    TLP_HAVING {
        @Override
        public TestOracle<DamengGlobalState> create(DamengGlobalState globalState) throws SQLException {
            return new DamengTLPHavingOracle(globalState);
        }
    },
    TLP_DISTINCT {
        @Override
        public TestOracle<DamengGlobalState> create(DamengGlobalState globalState) throws SQLException {
            return new DamengTLPDistinctOracle(globalState);
        }
    },
    TLP_AGGREGATE {
        @Override
        public TestOracle<DamengGlobalState> create(DamengGlobalState globalState) throws SQLException {
            return new DamengTLPAggregateOracle(globalState);
        }
    },
    DML {
        @Override
        public TestOracle<DamengGlobalState> create(DamengGlobalState globalState) throws SQLException {
            return new DamengDMLOracle(globalState);
        }
    },
    SEQUENCE {
        @Override
        public TestOracle<DamengGlobalState> create(DamengGlobalState globalState) throws SQLException {
            return new DamengSequenceOracle(globalState);
        }
    };

}
