# SQLancer for DM (Dameng / 达梦)

Status: **early.** TLP_WHERE and NoREC run cleanly against DM V9 (9.1.0.55, build 20261203): 171k queries in two
minutes with no unexpected errors. The DM-specific assumptions not yet verified are listed under TODO below.

Target server settings: `COMPATIBLE_MODE=0` (so `''` is not NULL), case sensitive (unquoted names are upper-cased),
`UNICODE_FLAG=0` (GB18030), `CALC_AS_DECIMAL=0` (`7/2` = 3 on integers). Error messages are English with a code,
e.g. `[-6103]:Divide zero.`; `DamengErrors` lists the ones seen so far.

## Running

The DM JDBC driver is not a Maven dependency: put the jar that matches the server on the classpath.

```bash
java -cp target/sqlancer-2.0.0.jar:/path/to/DmJdbcDriver.jar sqlancer.Main \
    --host HOST --port 5236 --username USER --password PASS --num-threads 4 dameng --oracle NOREC
```

On a slow link, run on the remote side with [scripts/dameng](../../../scripts/dameng/README.md).

Options of `dameng`: `--oracle TLP_WHERE|NOREC` (several allowed), `--connection-url=jdbc:dm://...` (overrides
`--host`/`--port`, e.g. to add `socketTimeout`).

## Design

- **Isolation**: each SQLancer database (`database0`, `database1`, ... one per thread) is a DM *schema*.
  `createDatabase` runs `DROP SCHEMA <db> CASCADE`, `CREATE SCHEMA <db>`, `SET SCHEMA <db>`. The user needs the
  privilege to create schemas.
- **Schema reading**: one query each on `ALL_TAB_COLUMNS`, `ALL_VIEWS` and `ALL_INDEXES` filtered by `OWNER` = schema
  name (few round trips).
- **Types**: generator categories INT (INT/INTEGER/BIGINT/SMALLINT), DECIMAL (DECIMAL/NUMBER/NUMERIC(p,s)), DOUBLE
  (DOUBLE/REAL/FLOAT), VARCHAR (VARCHAR/VARCHAR2/CHAR(n)). BOOLEAN exists only as the type of predicates, as in
  Oracle.
- **Expressions** (typed, every operand gets the type its operator expects): AND/OR/NOT, comparisons, IS [NOT] NULL,
  [NOT] BETWEEN, [NOT] IN, [NOT] LIKE, `+ - * /` (no `/` on INT), unary `+ -`, `||`, searched CASE, ABS, MOD, CEIL,
  FLOOR, ROUND, TRUNC, SIGN, UPPER, LOWER, TRIM, LTRIM, RTRIM.
- **Statements**: CREATE TABLE (NOT NULL, UNIQUE, table-level PRIMARY KEY/UNIQUE), INSERT (single and multi-row
  VALUES), UPDATE, DELETE, CREATE [UNIQUE] INDEX, COMMIT.
- **Queries**: joins INNER/LEFT/RIGHT/FULL OUTER/CROSS; Oracle-style `OFFSET n ROWS FETCH FIRST n ROWS ONLY` in the
  visitor (no generator uses it yet).
- **Oracles**: TLP_WHERE, NOREC (the generic ones from `sqlancer.common.oracle`).

## To verify on a real server (TODO)

Verified on DM9: schema per database (`DROP SCHEMA ... CASCADE`/`CREATE SCHEMA`/`SET SCHEMA`, user with the DBA
role); the dictionary views filtered by schema name; multi-row `INSERT ... VALUES`; integer division; `''` is not
NULL under `COMPATIBLE_MODE=0`; `IS NULL` is rejected on a predicate, so TLP's NULL partition wraps the predicate in
a CASE.

1. Literals: whether `1.5E0` is typed DOUBLE and `1.5` DECIMAL in every context.
2. `MOD`, `ROUND`, `TRUNC` semantics on each type (for a future expression evaluator, PQS).

## Next steps

- More types: BOOLEAN columns (DM9 has a real BOOLEAN type), DATE/TIME/TIMESTAMP, CHAR padding semantics, BINARY/VARBINARY, CLOB in limited places.
- Views, CAST, more functions (string, numeric, date), subqueries (EXISTS, IN (SELECT ...), scalar), GROUP BY.
- Oracles: TLP_DISTINCT/GROUP_BY/HAVING/AGGREGATE, PQS once there is an expression evaluator, CERT/EET.
- DM-specific features: HUGE tables, clustered primary keys (`CLUSTER PRIMARY KEY`), `COMPATIBLE_MODE` variations,
  hints, statistics (`DBMS_STATS`/`SP_` procedures), partitions.
