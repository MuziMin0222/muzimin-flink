package com.muzimin.flink.job;

import com.muzimin.flink.configuration.Configuration;
import com.muzimin.flink.utils.DurationUtils;
import com.muzimin.flink.utils.FileUtils;
import org.apache.flink.api.common.restartstrategy.RestartStrategies;
import org.apache.flink.api.common.time.Time;
import org.apache.flink.streaming.api.CheckpointingMode;
import org.apache.flink.streaming.api.environment.CheckpointConfig;
import org.apache.flink.streaming.api.environment.StreamExecutionEnvironment;
import org.apache.flink.table.api.EnvironmentSettings;
import org.apache.flink.table.api.StatementSet;
import org.apache.flink.table.api.TableEnvironment;
import org.apache.flink.table.api.bridge.java.StreamTableEnvironment;
import org.apache.flink.table.functions.UserDefinedFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 把 yaml 配置翻译成 Flink Table API 的建表、建视图、INSERT 语句，最后一次性提交。
 */
public class Job {

    private static final Logger LOG = LoggerFactory.getLogger(Job.class);

    public static void submit(Configuration configuration) throws Exception {
        if (configuration.steps == null || configuration.steps.isEmpty()) {
            throw new IllegalArgumentException("配置文件中没有 steps，没有可提交的任务");
        }

        TableEnvironment tEnv = createTableEnvironment(configuration);
        applyFlinkConfig(tEnv, configuration);
        createCatalog(tEnv, configuration.catalog);
        registerUdfs(tEnv, configuration.udfs);
        createTables(tEnv, configuration.tables);

        // Flink 1.14 的 executeSql(INSERT) 会立即提交，多个 INSERT 会拆成多个作业，
        // 所以统一收集到 StatementSet 里一次提交
        List<String> inserts = new ArrayList<>();
        Map<String, String> variables = configuration.variables == null
                ? Collections.emptyMap() : configuration.variables;
        runSteps(tEnv, configuration.steps, variables, inserts);
        runOutputs(tEnv, configuration.outputs, inserts);

        if (inserts.isEmpty()) {
            LOG.warn("MUZIMIN FLINK LOG | 没有任何 INSERT 语句，没有可提交的作业");
            return;
        }
        StatementSet statementSet = tEnv.createStatementSet();
        for (String insert : inserts) {
            statementSet.addInsertSql(insert);
        }
        LOG.info("MUZIMIN FLINK LOG | 提交任务：{}，共 {} 条 INSERT", configuration.appName, inserts.size());
        statementSet.execute();
    }

    private static TableEnvironment createTableEnvironment(Configuration configuration) {
        Configuration.Env env = configuration.env;
        if ("batch".equalsIgnoreCase(env.mode)) {
            LOG.info("MUZIMIN FLINK LOG | batch 模式执行");
            return TableEnvironment.create(EnvironmentSettings.newInstance().inBatchMode().build());
        }

        LOG.info("MUZIMIN FLINK LOG | streaming 模式执行");
        StreamExecutionEnvironment streamEnv = StreamExecutionEnvironment.getExecutionEnvironment();
        if (env.parallelism != null) {
            streamEnv.setParallelism(env.parallelism);
        }
        enableCheckpoint(streamEnv, env);
        setRestartStrategy(streamEnv, env.restart);
        return StreamTableEnvironment.create(
                streamEnv, EnvironmentSettings.newInstance().inStreamingMode().build());
    }

    private static void enableCheckpoint(StreamExecutionEnvironment streamEnv, Configuration.Env env) {
        long interval = DurationUtils.toMillis(env.checkpointInterval);
        if (interval <= 0) {
            LOG.info("MUZIMIN FLINK LOG | 未开启 checkpoint");
            return;
        }
        CheckpointingMode mode = "at_least_once".equalsIgnoreCase(env.checkpointMode)
                ? CheckpointingMode.AT_LEAST_ONCE
                : CheckpointingMode.EXACTLY_ONCE;
        streamEnv.enableCheckpointing(interval, mode);
        CheckpointConfig checkpointConfig = streamEnv.getCheckpointConfig();
        if (env.checkpointStorage != null) {
            checkpointConfig.setCheckpointStorage(env.checkpointStorage);
        }
        long minPause = DurationUtils.toMillis(env.minPauseBetweenCheckpoints);
        if (minPause > 0) {
            checkpointConfig.setMinPauseBetweenCheckpoints(minPause);
        }
        LOG.info("MUZIMIN FLINK LOG | checkpoint 间隔 {}ms，模式 {}，存储 {}",
                interval, mode, env.checkpointStorage == null ? "集群默认" : env.checkpointStorage);
    }

    private static void setRestartStrategy(StreamExecutionEnvironment streamEnv, Configuration.Restart restart) {
        if (restart == null) {
            return;
        }
        String type = restart.type == null ? "fixed-delay" : restart.type.toLowerCase(Locale.ROOT);
        Time delay = Time.milliseconds(DurationUtils.toMillis(restart.delay));
        switch (type) {
            case "none":
                streamEnv.setRestartStrategy(RestartStrategies.noRestart());
                break;
            case "failure-rate":
                Time interval = Time.milliseconds(DurationUtils.toMillis(restart.failureRateInterval));
                streamEnv.setRestartStrategy(
                        RestartStrategies.failureRateRestart(restart.failures, interval, delay));
                break;
            case "fixed-delay":
                streamEnv.setRestartStrategy(
                        RestartStrategies.fixedDelayRestart(restart.attempts, delay));
                break;
            default:
                throw new IllegalArgumentException(
                        "不支持的重启策略：" + restart.type + "，可选 fixed-delay / failure-rate / none");
        }
        LOG.info("MUZIMIN FLINK LOG | 重启策略 {}", type);
    }

    /**
     * Flink 1.14 的 executeSql 不接受 SET 语句，配置只能写进 TableConfig；
     * batch 模式的并行度也从这里设置。
     */
    private static void applyFlinkConfig(TableEnvironment tEnv, Configuration configuration) {
        Configuration.Env env = configuration.env;
        org.apache.flink.configuration.Configuration tableConfig = tEnv.getConfig().getConfiguration();
        // StatementSet 没有带作业名的 execute，用 pipeline.name 给作业起名
        tableConfig.setString("pipeline.name", configuration.appName);
        if (env.parallelism != null) {
            tableConfig.setInteger("parallelism.default", env.parallelism);
        }
        if (env.config == null) {
            return;
        }
        env.config.forEach((key, value) -> {
            if (value != null) {
                LOG.info("MUZIMIN FLINK LOG | 设置配置 {} = {}", key, value);
                tableConfig.setString(key, String.valueOf(value));
            }
        });
    }

    private static void createCatalog(TableEnvironment tEnv, Configuration.Catalog catalog) {
        if (catalog == null) {
            return;
        }
        if (catalog.name == null) {
            throw new IllegalArgumentException("catalog 需要配置 name");
        }
        String ddl = String.format("CREATE CATALOG %s WITH (%s)", catalog.name, renderOptions(catalog.options));
        LOG.info("创建 catalog：{}", ddl);
        tEnv.executeSql(ddl);
        tEnv.useCatalog(catalog.name);
        if (catalog.defaultDatabase != null) {
            tEnv.useDatabase(catalog.defaultDatabase);
        }
    }

    private static void registerUdfs(TableEnvironment tEnv, Map<String, String> udfs) {
        if (udfs == null) {
            return;
        }
        udfs.forEach((name, className) -> {
            try {
                Class<?> clazz = Class.forName(className);
                tEnv.createTemporarySystemFunction(name, clazz.asSubclass(UserDefinedFunction.class));
                LOG.info("注册 UDF：{} -> {}", name, className);
            } catch (ClassNotFoundException e) {
                throw new IllegalArgumentException("找不到 UDF 类：" + className, e);
            }
        });
    }

    private static void createTables(TableEnvironment tEnv, Map<String, Configuration.Table> tables) {
        if (tables == null) {
            return;
        }
        tables.forEach((name, table) -> {
            String ddl;
            if (table.ddl != null) {
                ddl = table.ddl;
            } else if (table.schema != null && table.options != null) {
                ddl = String.format("CREATE TEMPORARY TABLE %s (%s%s%s) WITH (%s)",
                        name, System.lineSeparator(), table.schema.trim(), System.lineSeparator(),
                        renderOptions(table.options));
            } else {
                throw new IllegalArgumentException("表 " + name + " 需要配置 schema + options，或者直接配置完整 ddl");
            }
            LOG.info("创建表 {}", name);
            tEnv.executeSql(ddl);
        });
    }

    private static void runSteps(TableEnvironment tEnv, List<Configuration.Step> steps,
                                 Map<String, String> variables, List<String> inserts) {
        for (Configuration.Step step : steps) {
            if (step.classpath != null) {
                runCode(tEnv, step);
                continue;
            }
            String sql = step.sql;
            if (sql == null) {
                if (step.file == null) {
                    throw new IllegalArgumentException(
                            "step 需要配置 sql、file、classpath 中的至少一个：" + step.dataFrameName);
                }
                sql = FileUtils.readFile(step.file, variables);
            }
            runSql(tEnv, step, sql, inserts);
        }
    }

    /**
     * INSERT 收集起来统一提交；其它语句在配了 dataFrameName 时建成临时视图。
     */
    public static void runSql(TableEnvironment tEnv, Configuration.Step step, String sql, List<String> inserts) {
        String head = stripLeadingComments(sql);
        if (head.isEmpty()) {
            return;
        }
        if (head.toLowerCase(Locale.ROOT).startsWith("insert")) {
            LOG.info("收集 INSERT：{}{}", System.lineSeparator(), sql);
            inserts.add(sql);
            return;
        }
        if (step.dataFrameName != null) {
            LOG.info("创建视图 {}：{}{}", step.dataFrameName, System.lineSeparator(), sql);
            tEnv.executeSql(String.format("CREATE TEMPORARY VIEW %s AS %s", step.dataFrameName, sql));
            return;
        }
        LOG.info("执行 SQL：{}{}", System.lineSeparator(), sql);
        tEnv.executeSql(sql);
    }

    private static void runCode(TableEnvironment tEnv, Configuration.Step step) {
        LOG.info("执行自定义代码：{}", step.classpath);
        try {
            Object instance = Class.forName(step.classpath).getDeclaredConstructor().newInstance();
            if (!(instance instanceof RichProcessJob)) {
                throw new IllegalArgumentException(step.classpath + " 需要实现 com.muzimin.flink.job.RichProcessJob");
            }
            ((RichProcessJob) instance).run(tEnv, step.params == null
                    ? Collections.emptyMap() : step.params);
        } catch (ReflectiveOperationException e) {
            throw new IllegalArgumentException("自定义代码执行失败：" + step.classpath, e);
        }
    }

    private static void runOutputs(TableEnvironment tEnv, List<Configuration.Output> outputs, List<String> inserts) {
        if (outputs == null) {
            return;
        }
        for (Configuration.Output output : outputs) {
            if (output.dataFrameName == null || output.table == null) {
                throw new IllegalArgumentException("outputs 需要配置 dataFrameName 和 table");
            }
            inserts.add(String.format("INSERT INTO %s SELECT * FROM %s", output.table, output.dataFrameName));
        }
    }

    /**
     * 去掉 SQL 前面的空白和注释，用来判断语句类型
     */
    public static String stripLeadingComments(String sql) {
        if (sql == null) {
            return "";
        }
        int index = 0;
        while (index < sql.length()) {
            char current = sql.charAt(index);
            if (Character.isWhitespace(current)) {
                index++;
                continue;
            }
            if (sql.startsWith("--", index)) {
                int end = sql.indexOf('\n', index);
                if (end < 0) {
                    return "";
                }
                index = end + 1;
                continue;
            }
            if (sql.startsWith("/*", index)) {
                int end = sql.indexOf("*/", index + 2);
                if (end < 0) {
                    return "";
                }
                index = end + 2;
                continue;
            }
            break;
        }
        return sql.substring(index).trim();
    }

    public static String renderOptions(Map<String, Object> options) {
        if (options == null || options.isEmpty()) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        options.forEach((key, value) -> {
            if (value == null) {
                return;
            }
            if (builder.length() > 0) {
                builder.append(", ");
            }
            builder.append('\'').append(escape(key)).append("' = '").append(escape(String.valueOf(value))).append('\'');
        });
        return builder.toString();
    }

    private static String escape(String value) {
        return value.replace("\\", "\\\\").replace("'", "\\'");
    }
}
