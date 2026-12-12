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
        // [-6115], instead of "Datetime overflow", for TIMESTAMP + (CASE ... ELSE LEAST(NULL, 1) END) out of range
        errors.add("Invalid interval data");
        errors.add("year must be between"); // [-6132] year must be between -4713 and +9999, and not be 0
        errors.add("Invalid datetime value"); // [-6118]
        // [-6860] a function argument out of its domain: SQRT(-1), LN(0), POWER(-1, 0.5), CHR(256), REPEAT('a', -1),
        // INSTR(s, t, 1, 0)
        errors.add("Invalid parameter value");
        errors.add("String truncated"); // [-6108] a string longer than 32767 bytes: LPAD('a', 100000)
        // a broken multi-byte character, e.g. from CHR(129) in GB18030, in LIKE
        errors.add("String not integrated");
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
        errors.add("Invalid parameter value");
        errors.add("String truncated");
        errors.add("Sequence overflow"); // [-7069] NEXTVAL of a NOCYCLE sequence past its bound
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

    // Errors of CREATE SEQUENCE and ALTER SEQUENCE with options that do not fit together.
    public static void addSequenceErrors(ExpectedErrors errors) {
        errors.add("Sequence minvalue more than cur val"); // [-3605] ...maxvalue less than cur val
        errors.add("The increment of sequence is invalid"); // [-3601] INCREMENT BY 0
        errors.add("Invalid sequence property"); // [-3602] MINVALUE >= MAXVALUE, CACHE larger than a cycle
        errors.add("Sequence increment must be not more than maxvalue minus minvalue"); // [-3606]
        // ALTER SEQUENCE ... INCREMENT BY before the first NEXTVAL moves the start value by the difference of the
        // increments, which can leave BIGINT
        errors.add("Data overflow");
        errors.add("already exists");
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
