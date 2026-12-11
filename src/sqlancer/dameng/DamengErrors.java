package sqlancer.dameng;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import sqlancer.common.query.ExpectedErrors;

/**
 * Errors that a generated statement may legitimately raise.
 *
 * TODO(dameng): every entry here is a first guess from DM's documentation and must be checked against a real server. DM
 * reports messages in Chinese or English depending on the server's language setting, so both are listed where the
 * wording is known; the error codes (e.g. "[-6103]") are the most reliable part to match on.
 */
public final class DamengErrors {

    private DamengErrors() {
    }

    public static List<String> getExpressionErrors() {
        List<String> errors = new ArrayList<>();
        // division by zero
        errors.add("除零错误");
        errors.add("Division by zero");
        errors.add("divisor is zero");
        // numeric overflow
        errors.add("数据溢出");
        errors.add("数值溢出");
        errors.add("Numeric overflow");
        errors.add("overflow");
        // implicit conversion
        errors.add("数据类型转换失败");
        errors.add("无效的数字");
        errors.add("Data type conversion failed");
        errors.add("Invalid number");
        // string too long for the result
        errors.add("字符串截断");
        errors.add("String truncated");
        return errors;
    }

    public static List<Pattern> getExpressionErrorPatterns() {
        // TODO(dameng): add patterns for messages that carry object names, once seen on a real server
        return new ArrayList<>();
    }

    public static void addExpressionErrors(ExpectedErrors errors) {
        errors.addAll(getExpressionErrors());
        errors.addAllRegexes(getExpressionErrorPatterns());
    }

    public static List<String> getInsertUpdateErrors() {
        List<String> errors = new ArrayList<>();
        errors.add("违反表"); // 违反表[T0]唯一性约束
        errors.add("唯一性约束");
        errors.add("violate unique constraint");
        errors.add("unique constraint");
        errors.add("不能为空");
        errors.add("cannot be null");
        errors.add("NOT NULL");
        errors.add("违反CHECK约束");
        errors.add("CHECK constraint");
        errors.add("列长度超出定义");
        errors.add("字符串截断");
        errors.add("String truncated");
        errors.add("too large");
        errors.add("数据溢出");
        errors.add("数值溢出");
        errors.add("overflow");
        return errors;
    }

    public static void addInsertUpdateErrors(ExpectedErrors errors) {
        errors.addAll(getInsertUpdateErrors());
    }

    public static void addIndexErrors(ExpectedErrors errors) {
        errors.add("已存在"); // name already used
        errors.add("already exists");
        errors.add("重复");
        errors.add("duplicate");
        errors.add("唯一性约束");
        errors.add("unique constraint");
        errors.add("超过"); // too many key columns / key too long
        errors.add("exceed");
    }

}
