package sqlancer.dameng;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import sqlancer.common.query.ExpectedErrors;

/**
 * Errors that a generated statement may legitimately raise, as DM V9 (9.1.0.55) reports them: English text, from runs
 * against a real server. The JDBC message is matched as a substring; patterns are for messages with names in them.
 */
public final class DamengErrors {

    private DamengErrors() {
    }

    public static List<String> getExpressionErrors() {
        List<String> errors = new ArrayList<>();
        errors.add("Divide zero"); // [-6103]
        errors.add("Data overflow"); // [-6102]
        // [-6034], instead of "Data overflow", for an overflowing SUM in ADD_DAYS(MIN(<NULL>), SUM(...))
        errors.add("Invalid description item of extent");
        // datetime arithmetic out of range: DATE '9999-12-31' + 1, ADD_MONTHS(DATE '9999-12-01', 1)
        errors.add("Datetime overflow"); // [-6112]
        // [-6166], instead of "Datetime overflow", for some overflows in an uncorrelated subquery over a view
        errors.add("SSS exec abort");
        errors.add("year must be between"); // [-6132] year must be between -4713 and +9999, and not be 0
        errors.add("Invalid datetime value"); // [-6118]
        return errors;
    }

    public static List<Pattern> getExpressionErrorPatterns() {
        return new ArrayList<>();
    }

    public static void addExpressionErrors(ExpectedErrors errors) {
        errors.addAll(getExpressionErrors());
        errors.addAllRegexes(getExpressionErrorPatterns());
    }

    public static List<String> getInsertUpdateErrors() {
        List<String> errors = new ArrayList<>();
        errors.add("is out of range"); // Precision of column [C2] is out of range
        errors.add("out of length"); // Column [C1] out of length
        errors.add("Data lose"); // Data lose,Column[C0]
        errors.add("Data overflow");
        errors.add("Divide zero");
        errors.add("Datetime overflow");
        errors.add("year must be between");
        errors.add("Invalid datetime value");
        errors.add("Violate not null constraint"); // Violate not null constraint on [C1]
        errors.add("Violate unique constraint"); // Violate unique constraint on [T1][C0]
        return errors;
    }

    public static void addInsertUpdateErrors(ExpectedErrors errors) {
        errors.addAll(getInsertUpdateErrors());
    }

    public static void addMergeErrors(ExpectedErrors errors) {
        addExpressionErrors(errors);
        addInsertUpdateErrors(errors);
        // [-5004] a target row matches more than one source row
        errors.add("Unable to get a stable set of rows in the source table");
    }

    public static void addIndexErrors(ExpectedErrors errors) {
        errors.add("such column list already indexed");
        errors.add("Violate unique constraint"); // CREATE UNIQUE INDEX on duplicate values
        errors.add("already exists"); // Index [T0_I0] already exists
    }

    public static void addViewErrors(ExpectedErrors errors) {
        errors.add("already exists"); // a view of that name, made by an earlier statement that the schema missed
    }

    public static void addGroupByErrors(ExpectedErrors errors) {
    }

}
